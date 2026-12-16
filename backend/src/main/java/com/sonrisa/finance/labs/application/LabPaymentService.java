package com.sonrisa.finance.labs.application;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.sonrisa.audit.domain.AuditEventType;
import com.sonrisa.finance.labs.domain.LabViews.LabAllocationView;
import com.sonrisa.finance.labs.domain.LabViews.LabPaymentView;
import com.sonrisa.finance.labs.domain.LabViews.LabVoidView;
import com.sonrisa.finance.labs.domain.LabViews.Ref;
import com.sonrisa.finance.labs.persistence.LabRepository;
import com.sonrisa.finance.labs.persistence.LabRepository.AllocationRow;
import com.sonrisa.finance.labs.persistence.LabRepository.LaboratoryRow;
import com.sonrisa.finance.labs.persistence.LabRepository.PaymentRow;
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

/**
 * Payments to laboratories (RF-114..RF-116, 13.6, CA-44, CA-45). A payment is an immutable record distributed over lab jobs of the SAME
 * laboratory; what is not assigned stays as an unapplied payment. It is never an expense (RF-109) and never a cost (S4). Each payment and
 * each void writes exactly ONE cash movement in the same transaction (S11). The job rows are locked in ascending id order before the
 * payment, so two simultaneous payments cannot over-allocate a job; the database repeats the checks in its guards. Rejected attempts are
 * audited as FAILURE outside the rolled back transaction; audit details carry identifiers, amounts and types only (S13).
 */
@Service
public class LabPaymentService {

	private static final int MAX_ALLOCATIONS = 50;
	private static final int LIST_LIMIT = 200;

	public record AllocationCommand(UUID labOrderId, String amount) {
	}

	public record CreateCommand(UUID laboratoryId, String amount, Instant paidAt, UUID methodId, String reference, String note,
			List<AllocationCommand> allocations, String idempotencyKey) {
	}

	public record Created(LabPaymentView payment, boolean created) {
	}

	private final LabRepository repository;
	private final PaymentMethodLookup methods;
	private final CashLedger ledger;
	private final FinanceMoney money;
	private final FinanceClock clock;
	private final FinanceAudit audit;
	private final IdempotencyGuard idempotency;

	LabPaymentService(LabRepository repository, PaymentMethodLookup methods, CashLedger ledger, FinanceMoney money, FinanceClock clock,
			FinanceAudit audit, IdempotencyGuard idempotency) {
		this.idempotency = idempotency;
		this.repository = repository;
		this.methods = methods;
		this.ledger = ledger;
		this.money = money;
		this.clock = clock;
		this.audit = audit;
	}

	@Transactional(readOnly = true)
	public LabPaymentView get(SonrisaUserDetails actor, UUID id) {
		require(actor, "finance:lab:read");
		return views(List.of(find(id))).get(0);
	}

	@Transactional(readOnly = true)
	public List<LabPaymentView> list(SonrisaUserDetails actor, UUID laboratoryId, boolean includeVoided) {
		require(actor, "finance:lab:read");
		return views(repository.payments(laboratoryId, includeVoided, LIST_LIMIT));
	}

	@Transactional
	public Created create(SonrisaUserDetails actor, CreateCommand cmd) {
		require(actor, "finance:lab:pay");
		if (cmd.laboratoryId() == null) {
			throw FinanceException.invalid("El laboratorio es obligatorio.");
		}
		LaboratoryRow laboratory = repository.laboratory(cmd.laboratoryId())
				.orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "El laboratorio no existe."));
		String key = FinanceText.required(cmd.idempotencyKey(), 80, "La clave de idempotencia");
		idempotency.lock("lab-payment", laboratory.id(), key);
		Optional<UUID> existing = repository.findPaymentIdByKey(laboratory.id(), key);
		if (existing.isPresent()) {
			return replay(actor, cmd, laboratory.id(), existing.get());
		}
		if (!laboratory.active()) {
			throw FinanceException.invalid("El laboratorio está inactivo.");
		}
		BigDecimal amount = money.parsePositive(cmd.amount(), "El monto del pago");
		Instant now = clock.now();
		Instant paidAt = cmd.paidAt() == null ? now : cmd.paidAt();
		if (paidAt.isAfter(now)) {
			throw FinanceException.invalid("La fecha del pago no puede ser futura.");
		}
		Method method = methods.active(cmd.methodId());
		String reference = PaymentMethodLookup.reference(method, cmd.reference());
		String note = FinanceText.optional(cmd.note(), 300, "La nota");
		Map<UUID, BigDecimal> allocations = allocations(cmd.allocations());
		BigDecimal assigned = allocations.values().stream().reduce(BigDecimal.ZERO, BigDecimal::add);
		if (assigned.compareTo(amount) > 0) {
			throw FinanceException.invalid("La suma de las asignaciones excede el valor del pago.");
		}
		lockJobs(actor, laboratory.id(), allocations, amount);
		UUID id = UUID.randomUUID();
		boolean inserted = repository.insertPayment(id, laboratory.id(), amount, paidAt, method.id(), reference, note, key, actor.id());
		if (!inserted) {
			// unreachable while the advisory lock holds; kept as the last line of defence
			return replay(actor, cmd, laboratory.id(), repository.findPaymentIdByKey(laboratory.id(), key).orElseThrow());
		}
		ledger.insert("OUT", "LAB_PAYMENT", id, amount, method.id(), paidAt, actor.id());
		for (Map.Entry<UUID, BigDecimal> entry : allocations.entrySet()) {
			try {
				repository.insertAllocation(UUID.randomUUID(), id, entry.getKey(), laboratory.id(), entry.getValue(), actor.id());
			}
			catch (DataAccessException ex) {
				// the guards of the database are the last line of defence against an over-allocation
				audit.failure(AuditEventType.FINANCE_LAB_PAYMENT_RECORDED, actor, failureDetails(laboratory.id(), entry.getValue(), entry.getKey(), "OVERPAYMENT"));
				throw new FinanceException(HttpStatus.CONFLICT, "OVERPAYMENT", "La asignación excede el saldo del trabajo de laboratorio o del pago.");
			}
		}
		Map<String, Object> details = new LinkedHashMap<>();
		details.put("labPaymentId", id.toString());
		details.put("laboratoryId", laboratory.id().toString());
		details.put("amount", money.format(amount));
		details.put("methodId", method.id().toString());
		details.put("allocations", allocations.size());
		details.put("assigned", money.format(assigned));
		details.put("unapplied", money.format(amount.subtract(assigned)));
		audit.success(AuditEventType.FINANCE_LAB_PAYMENT_RECORDED, actor, details);
		return new Created(views(List.of(find(id))).get(0), true);
	}

	/** The key already exists: same content returns the original payment; different content is a 409 and changes nothing. */
	private Created replay(SonrisaUserDetails actor, CreateCommand cmd, UUID laboratoryId, UUID existingId) {
		PaymentRow stored = find(existingId);
		boolean same = IdempotencyGuard.same(money.parsePositive(cmd.amount(), "El monto del pago"), stored.amount())
				&& Objects.equals(cmd.methodId(), stored.methodId())
				&& (cmd.paidAt() == null || IdempotencyGuard.same(cmd.paidAt(), stored.paidAt()))
				&& Objects.equals(FinanceText.optional(cmd.reference(), 80, "La referencia"), stored.reference())
				&& Objects.equals(FinanceText.optional(cmd.note(), 300, "La nota"), stored.note());
		if (same) {
			Map<UUID, BigDecimal> requested = allocations(cmd.allocations());
			Map<UUID, BigDecimal> original = new java.util.HashMap<>();
			repository.allocations(List.of(existingId)).forEach(a -> original.put(a.labOrderId(), a.amount()));
			same = requested.size() == original.size() && requested.entrySet().stream()
					.allMatch(e -> original.containsKey(e.getKey()) && IdempotencyGuard.same(e.getValue(), original.get(e.getKey())));
		}
		if (!same) {
			throw idempotency.mismatch(actor, AuditEventType.FINANCE_LAB_PAYMENT_RECORDED, existingId,
					failureDetails(laboratoryId, stored.amount(), null, null));
		}
		return new Created(views(List.of(stored)).get(0), false);
	}

	/** Voids a whole payment: the original stays visible and its allocations stop counting (S6). */
	@Transactional
	public LabPaymentView voidPayment(SonrisaUserDetails actor, UUID id, String reasonRaw) {
		require(actor, "finance:lab:void");
		String reason = FinanceText.required(reasonRaw, 300, "El motivo de la anulación");
		find(id);
		repository.lockPayment(id);
		PaymentRow payment = find(id);
		if (payment.voided()) {
			audit.failure(AuditEventType.FINANCE_LAB_PAYMENT_VOIDED, actor,
					failureDetails(payment.laboratoryId(), payment.amount(), null, "ALREADY_VOIDED", payment.id()));
			throw new FinanceException(HttpStatus.CONFLICT, "ALREADY_VOIDED", "El pago al laboratorio ya fue anulado.");
		}
		UUID voidId = UUID.randomUUID();
		repository.insertVoid(voidId, id, reason, actor.id());
		ledger.insert("IN", "LAB_PAYMENT_VOID", voidId, payment.amount(), payment.methodId(), clock.now(), actor.id());
		Map<String, Object> details = new LinkedHashMap<>();
		details.put("labPaymentId", id.toString());
		details.put("laboratoryId", payment.laboratoryId().toString());
		details.put("amount", money.format(payment.amount()));
		details.put("voidId", voidId.toString());
		details.put("releasedFromJobs", money.format(payment.applied()));
		audit.success(AuditEventType.FINANCE_LAB_PAYMENT_VOIDED, actor, details);
		return views(List.of(find(id))).get(0);
	}

	// ---- internals -------------------------------------------------------------------------------------------------

	/** Parses and validates the allocations; keys in ascending order (the order the rows are locked in). */
	private Map<UUID, BigDecimal> allocations(List<AllocationCommand> commands) {
		Map<UUID, BigDecimal> result = new TreeMap<>();
		if (commands == null || commands.isEmpty()) {
			return result;
		}
		if (commands.size() > MAX_ALLOCATIONS) {
			throw FinanceException.invalid("Un pago admite hasta " + MAX_ALLOCATIONS + " asignaciones.");
		}
		for (AllocationCommand command : commands) {
			if (command == null || command.labOrderId() == null) {
				throw FinanceException.invalid("Cada asignación debe indicar el trabajo de laboratorio.");
			}
			BigDecimal value = money.parsePositive(command.amount(), "El valor asignado");
			if (result.put(command.labOrderId(), value) != null) {
				throw FinanceException.invalid("Un trabajo no puede aparecer dos veces en las asignaciones.");
			}
		}
		return result;
	}

	/** Locks the jobs in ascending id order and checks each allocation against what is left of its cost. A job of another laboratory is 404. */
	private void lockJobs(SonrisaUserDetails actor, UUID laboratoryId, Map<UUID, BigDecimal> allocations, BigDecimal paymentAmount) {
		for (Map.Entry<UUID, BigDecimal> entry : allocations.entrySet()) {
			UUID owner = repository.lockLabOrder(entry.getKey()).filter(l -> l.equals(laboratoryId))
					.orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "El trabajo de laboratorio no existe."));
			BigDecimal outstanding = repository.outstanding(entry.getKey());
			if (entry.getValue().compareTo(outstanding) > 0) {
				Map<String, Object> details = failureDetails(owner, entry.getValue(), entry.getKey(), "OVERPAYMENT");
				details.put("outstanding", money.format(outstanding));
				audit.failure(AuditEventType.FINANCE_LAB_PAYMENT_RECORDED, actor, details);
				throw new FinanceException(HttpStatus.CONFLICT, "OVERPAYMENT",
						"El valor asignado excede el saldo pendiente del trabajo de laboratorio (" + money.format(outstanding) + ").");
			}
		}
	}

	private Map<String, Object> failureDetails(UUID laboratoryId, BigDecimal amount, UUID labOrderId, String code, UUID... paymentId) {
		Map<String, Object> details = new LinkedHashMap<>();
		details.put("laboratoryId", laboratoryId.toString());
		details.put("amount", money.format(amount));
		if (labOrderId != null) {
			details.put("labOrderId", labOrderId.toString());
		}
		if (paymentId.length > 0) {
			details.put("labPaymentId", paymentId[0].toString());
		}
		details.put("code", code);
		return details;
	}

	private PaymentRow find(UUID id) {
		return repository.payment(id).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "El pago al laboratorio no existe."));
	}

	private List<LabPaymentView> views(List<PaymentRow> rows) {
		Collection<UUID> ids = rows.stream().map(PaymentRow::id).toList();
		Map<UUID, List<AllocationRow>> allocations = repository.allocations(ids).stream().collect(Collectors.groupingBy(AllocationRow::paymentId));
		List<LabPaymentView> result = new ArrayList<>();
		for (PaymentRow p : rows) {
			result.add(new LabPaymentView(p.id(), p.number(), p.laboratoryId(), money.format(p.amount()), p.paidAt(), new Ref(p.methodId(), p.methodLabel()),
					p.reference(), p.note(), p.voided() ? "VOIDED" : "ACTIVE", money.format(p.applied()), money.format(p.unapplied()),
					allocations.getOrDefault(p.id(), List.of()).stream().map(a -> new LabAllocationView(a.labOrderId(), money.format(a.amount()))).toList(),
					p.voided() ? new LabVoidView(p.voidReason(), p.voidedByName(), p.voidedAt()) : null, p.createdByName(), p.createdAt()));
		}
		return result;
	}

	private static void require(SonrisaUserDetails actor, String permission) {
		if (!actor.permissions().contains(permission)) {
			throw new AccessDeniedException(permission);
		}
	}
}
