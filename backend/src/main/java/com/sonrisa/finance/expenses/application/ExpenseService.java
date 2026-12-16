package com.sonrisa.finance.expenses.application;

import java.io.InputStream;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.sonrisa.audit.domain.AuditEventType;
import com.sonrisa.finance.expenses.domain.ExpenseViews.AttachmentView;
import com.sonrisa.finance.expenses.domain.ExpenseViews.CategoryView;
import com.sonrisa.finance.expenses.domain.ExpenseViews.ExpenseView;
import com.sonrisa.finance.expenses.domain.ExpenseViews.Ref;
import com.sonrisa.finance.expenses.domain.ExpenseViews.VoidView;
import com.sonrisa.finance.expenses.persistence.ExpenseRepository;
import com.sonrisa.finance.expenses.persistence.ExpenseRepository.CategoryRow;
import com.sonrisa.finance.expenses.persistence.ExpenseRepository.ExpenseRow;
import com.sonrisa.finance.shared.CashLedger;
import com.sonrisa.finance.shared.FinanceAudit;
import com.sonrisa.finance.shared.FinanceClock;
import com.sonrisa.finance.shared.FinanceException;
import com.sonrisa.finance.shared.FinanceMoney;
import com.sonrisa.finance.shared.FinanceText;
import com.sonrisa.finance.shared.IdempotencyGuard;
import com.sonrisa.finance.shared.PaymentMethodLookup;
import com.sonrisa.finance.shared.PaymentMethodLookup.Method;
import com.sonrisa.identity.domain.SonrisaUserDetails;
import com.sonrisa.shared.web.ApiException;
import com.sonrisa.storage.application.FileService;
import com.sonrisa.storage.application.VerifiedDownload;
import com.sonrisa.storage.domain.FileCategory;
import com.sonrisa.storage.domain.StoredFile;

/**
 * Operating expenses (RF-108..RF-111, 13.5, CA-47). An expense is immutable; a mistake is voided with reason, author and date (S6) and the
 * original stays visible. Every expense and every void writes exactly ONE cash movement in the same transaction (S11). A laboratory payment
 * is never an expense (RF-109). Audit details carry identifiers, amounts and types only (S13); a rejected attempt is audited as FAILURE.
 */
@Service
public class ExpenseService {

	private static final Pattern CODE = Pattern.compile("^[A-Z0-9_]{2,40}$");
	private static final String DUPLICATE_CATEGORY = "Ya existe una categoría de gasto con ese código o nombre.";
	private static final int LIST_LIMIT = 500;
	private static final String WRITE = "finance:expense:write";
	private static final String READ = "finance:expense:read";

	public record CreateCommand(LocalDate expenseDate, String concept, UUID categoryId, String amount, UUID methodId, String responsibleName,
			String supplierName, String note, String idempotencyKey) {
	}

	public record Created(ExpenseView expense, boolean created) {
	}

	private final ExpenseRepository repository;
	private final PaymentMethodLookup methods;
	private final CashLedger ledger;
	private final FileService files;
	private final FinanceMoney money;
	private final FinanceClock clock;
	private final FinanceAudit audit;
	private final IdempotencyGuard idempotency;

	ExpenseService(ExpenseRepository repository, PaymentMethodLookup methods, CashLedger ledger, FileService files, FinanceMoney money,
			FinanceClock clock, FinanceAudit audit, IdempotencyGuard idempotency) {
		this.idempotency = idempotency;
		this.repository = repository;
		this.methods = methods;
		this.ledger = ledger;
		this.files = files;
		this.money = money;
		this.clock = clock;
		this.audit = audit;
	}

	// ---- categories ------------------------------------------------------------------------------------------------

	@Transactional(readOnly = true)
	public List<CategoryView> categories() {
		return repository.categories().stream().map(ExpenseService::view).toList();
	}

	@Transactional
	public CategoryView createCategory(SonrisaUserDetails actor, String code, String label) {
		require(actor, "finance:config:manage");
		String cleanCode = code == null ? "" : code.strip().toUpperCase();
		if (!CODE.matcher(cleanCode).matches()) {
			throw FinanceException.invalid("El código debe tener de 2 a 40 caracteres: letras mayúsculas, dígitos o guion bajo.");
		}
		String cleanLabel = FinanceText.required(label, 80, "El nombre de la categoría");
		if (repository.categoryCodeExists(cleanCode) || repository.categoryLabelExists(cleanLabel, null)) {
			throw new ApiException(HttpStatus.CONFLICT, DUPLICATE_CATEGORY);
		}
		UUID id = UUID.randomUUID();
		try {
			repository.insertCategory(id, cleanCode, cleanLabel, actor.id());
		}
		catch (DuplicateKeyException ex) {
			throw new ApiException(HttpStatus.CONFLICT, DUPLICATE_CATEGORY);
		}
		auditCategory(actor, id, "created", cleanCode);
		return view(findCategory(id));
	}

	@Transactional
	public CategoryView updateCategory(SonrisaUserDetails actor, UUID id, String label, Boolean active) {
		require(actor, "finance:config:manage");
		CategoryRow before = findCategory(id);
		String cleanLabel = FinanceText.required(label, 80, "El nombre de la categoría");
		if (repository.categoryLabelExists(cleanLabel, id)) {
			throw new ApiException(HttpStatus.CONFLICT, DUPLICATE_CATEGORY);
		}
		try {
			repository.updateCategory(id, cleanLabel, active == null ? before.active() : active);
		}
		catch (DuplicateKeyException ex) {
			throw new ApiException(HttpStatus.CONFLICT, DUPLICATE_CATEGORY);
		}
		auditCategory(actor, id, "updated", before.code());
		return view(findCategory(id));
	}

	// ---- reads -----------------------------------------------------------------------------------------------------

	@Transactional(readOnly = true)
	public ExpenseView get(SonrisaUserDetails actor, UUID id) {
		require(actor, READ);
		return view(find(id));
	}

	@Transactional(readOnly = true)
	public List<ExpenseView> list(SonrisaUserDetails actor, LocalDate from, LocalDate to, UUID categoryId, boolean includeVoided) {
		require(actor, READ);
		if (from != null && to != null && from.isAfter(to)) {
			throw FinanceException.invalid("La fecha inicial no puede ser posterior a la final.");
		}
		return repository.expenses(from, to, categoryId, includeVoided, LIST_LIMIT).stream().map(this::view).toList();
	}

	// ---- register an expense (RF-108) ------------------------------------------------------------------------------

	@Transactional
	public Created create(SonrisaUserDetails actor, CreateCommand cmd) {
		require(actor, WRITE);
		String key = FinanceText.required(cmd.idempotencyKey(), 80, "La clave de idempotencia");
		idempotency.lock("expense", null, key);
		Optional<UUID> existing = repository.findIdByKey(key);
		if (existing.isPresent()) {
			return replay(actor, cmd, existing.get());
		}
		if (cmd.expenseDate() == null) {
			throw FinanceException.invalid("La fecha del gasto es obligatoria.");
		}
		if (cmd.expenseDate().isAfter(clock.today())) {
			throw FinanceException.invalid("La fecha del gasto no puede ser futura.");
		}
		String concept = FinanceText.required(cmd.concept(), 200, "El concepto");
		BigDecimal amount = money.parsePositive(cmd.amount(), "El monto del gasto");
		String responsible = FinanceText.required(cmd.responsibleName(), 150, "El responsable");
		String supplier = FinanceText.optional(cmd.supplierName(), 150, "El proveedor");
		String note = FinanceText.optional(cmd.note(), 300, "La nota");
		if (cmd.categoryId() == null) {
			throw FinanceException.invalid("La categoría es obligatoria.");
		}
		CategoryRow category = repository.category(cmd.categoryId()).orElseThrow(() -> FinanceException.invalid("La categoría no existe."));
		if (!category.active()) {
			throw FinanceException.invalid("La categoría está inactiva.");
		}
		Method method = methods.active(cmd.methodId());
		UUID id = UUID.randomUUID();
		boolean inserted = repository.insertExpense(id, cmd.expenseDate(), concept, category.id(), amount, method.id(), responsible, supplier,
				note, key, actor.id());
		if (!inserted) {
			// unreachable while the advisory lock holds; kept as the last line of defence
			return replay(actor, cmd, repository.findIdByKey(key).orElseThrow());
		}
		ledger.insert("OUT", "EXPENSE", id, amount, method.id(), occurredAt(cmd.expenseDate()), actor.id());
		Map<String, Object> details = new LinkedHashMap<>();
		details.put("expenseId", id.toString());
		details.put("categoryId", category.id().toString());
		details.put("methodId", method.id().toString());
		details.put("amount", money.format(amount));
		details.put("expenseDate", cmd.expenseDate().toString());
		audit.success(AuditEventType.FINANCE_EXPENSE_RECORDED, actor, details);
		return new Created(view(find(id)), true);
	}

	/** The key already exists: same content returns the original expense; different content is a 409 and changes nothing. */
	private Created replay(SonrisaUserDetails actor, CreateCommand cmd, UUID existingId) {
		ExpenseRow stored = find(existingId);
		boolean same = Objects.equals(cmd.expenseDate(), stored.expenseDate())
				&& Objects.equals(FinanceText.optional(cmd.concept(), 200, "El concepto"), stored.concept())
				&& Objects.equals(cmd.categoryId(), stored.categoryId())
				&& IdempotencyGuard.same(money.parsePositive(cmd.amount(), "El monto del gasto"), stored.amount())
				&& Objects.equals(cmd.methodId(), stored.methodId())
				&& Objects.equals(FinanceText.optional(cmd.responsibleName(), 150, "El responsable"), stored.responsibleName())
				&& Objects.equals(FinanceText.optional(cmd.supplierName(), 150, "El proveedor"), stored.supplierName())
				&& Objects.equals(FinanceText.optional(cmd.note(), 300, "La nota"), stored.note());
		if (!same) {
			Map<String, Object> details = new LinkedHashMap<>();
			details.put("amount", money.format(stored.amount()));
			throw idempotency.mismatch(actor, AuditEventType.FINANCE_EXPENSE_RECORDED, existingId, details);
		}
		return new Created(view(stored), false);
	}

	// ---- void (RF-111, S6) -----------------------------------------------------------------------------------------

	@Transactional
	public ExpenseView voidExpense(SonrisaUserDetails actor, UUID id, String reasonRaw) {
		require(actor, "finance:expense:void");
		String reason = FinanceText.required(reasonRaw, 300, "El motivo de la anulación");
		find(id);
		repository.lockExpense(id);
		ExpenseRow expense = find(id);
		if (expense.voided()) {
			throw reject(actor, AuditEventType.FINANCE_EXPENSE_VOIDED, expense, "ALREADY_VOIDED",
					new FinanceException(HttpStatus.CONFLICT, "ALREADY_VOIDED", "El gasto ya fue anulado."));
		}
		UUID voidId = UUID.randomUUID();
		repository.insertVoid(voidId, id, reason, actor.id());
		ledger.insert("IN", "EXPENSE_VOID", voidId, expense.amount(), expense.methodId(), clock.now(), actor.id());
		Map<String, Object> details = base(expense);
		details.put("voidId", voidId.toString());
		audit.success(AuditEventType.FINANCE_EXPENSE_VOIDED, actor, details);
		return view(find(id));
	}

	// ---- supporting file (RF-110) ----------------------------------------------------------------------------------

	@Transactional
	public ExpenseView attach(SonrisaUserDetails actor, UUID id, String originalName, String declaredContentType, InputStream content) {
		require(actor, WRITE);
		find(id);
		repository.lockExpense(id);
		ExpenseRow expense = find(id);
		if (expense.voided()) {
			throw reject(actor, AuditEventType.FINANCE_EXPENSE_ATTACHMENT_ADDED, expense, "EXPENSE_VOIDED",
					new FinanceException(HttpStatus.CONFLICT, "EXPENSE_VOIDED", "El gasto está anulado y no admite soportes."));
		}
		if (expense.attachmentFileId() != null) {
			throw reject(actor, AuditEventType.FINANCE_EXPENSE_ATTACHMENT_ADDED, expense, "ALREADY_ATTACHED",
					new FinanceException(HttpStatus.CONFLICT, "ALREADY_ATTACHED", "El gasto ya tiene un soporte adjunto."));
		}
		// PDF or image only (the storage module recognises the real bytes) and its size ceiling applies; the file is the private storage's.
		StoredFile file = files.store(actor, originalName, declaredContentType, FileCategory.GENERAL, content, WRITE);
		repository.insertAttachment(UUID.randomUUID(), id, file.id(), actor.id());
		Map<String, Object> details = base(expense);
		details.put("fileId", file.id().toString());
		audit.success(AuditEventType.FINANCE_EXPENSE_ATTACHMENT_ADDED, actor, details);
		return view(find(id));
	}

	/** Opens the supporting file after verifying its integrity; the caller closes it. */
	public VerifiedDownload openAttachment(SonrisaUserDetails actor, UUID id) {
		require(actor, READ);
		ExpenseRow expense = repository.expense(id).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "El gasto no existe."));
		if (expense.attachmentFileId() == null) {
			throw new ApiException(HttpStatus.NOT_FOUND, "El gasto no tiene soporte adjunto.");
		}
		return files.open(actor, expense.attachmentFileId(), READ);
	}

	// ---- internals -------------------------------------------------------------------------------------------------

	/** The ledger instant of an expense: noon of its date in the clinic time zone (the date is a calendar fact, the hour is not known). */
	private Instant occurredAt(LocalDate date) {
		return date.atTime(LocalTime.NOON).atZone(clock.zone()).toInstant();
	}

	private ExpenseRow find(UUID id) {
		return repository.expense(id).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "El gasto no existe."));
	}

	private CategoryRow findCategory(UUID id) {
		return repository.category(id).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "La categoría de gasto no existe."));
	}

	private FinanceException reject(SonrisaUserDetails actor, AuditEventType type, ExpenseRow expense, String code, FinanceException error) {
		Map<String, Object> details = base(expense);
		details.put("code", code);
		audit.failure(type, actor, details);
		return error;
	}

	private Map<String, Object> base(ExpenseRow expense) {
		Map<String, Object> details = new LinkedHashMap<>();
		details.put("expenseId", expense.id().toString());
		details.put("amount", money.format(expense.amount()));
		return details;
	}

	private void auditCategory(SonrisaUserDetails actor, UUID id, String action, String code) {
		Map<String, Object> details = new LinkedHashMap<>();
		details.put("action", action);
		details.put("categoryId", id.toString());
		details.put("code", code);
		audit.success(AuditEventType.FINANCE_EXPENSE_CATEGORY_CHANGED, actor, details);
	}

	private ExpenseView view(ExpenseRow e) {
		VoidView voided = e.voided() ? new VoidView(e.voidReason(), e.voidedByName(), e.voidedAt()) : null;
		AttachmentView attachment = e.attachmentFileId() == null ? null
				: new AttachmentView(e.attachmentName(), e.attachmentType(), e.attachmentSize() == null ? 0 : e.attachmentSize(), e.attachmentAt());
		return new ExpenseView(e.id(), e.number(), e.expenseDate(), e.concept(), new Ref(e.categoryId(), e.categoryLabel()),
				money.format(e.amount()), new Ref(e.methodId(), e.methodLabel()), e.responsibleName(), e.supplierName(), e.note(),
				e.voided() ? "VOIDED" : "ACTIVE", voided, attachment, e.createdByName(), e.createdAt());
	}

	private static CategoryView view(CategoryRow row) {
		return new CategoryView(row.id(), row.code(), row.label(), row.active(), row.createdAt());
	}

	private static void require(SonrisaUserDetails actor, String permission) {
		if (!actor.permissions().contains(permission)) {
			throw new AccessDeniedException(permission);
		}
	}
}
