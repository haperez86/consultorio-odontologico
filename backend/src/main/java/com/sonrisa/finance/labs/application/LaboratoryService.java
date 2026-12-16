package com.sonrisa.finance.labs.application;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.sonrisa.audit.domain.AuditEventType;
import com.sonrisa.finance.labs.domain.LabViews.CostReferenceView;
import com.sonrisa.finance.labs.domain.LabViews.LaboratoryBalanceView;
import com.sonrisa.finance.labs.domain.LabViews.LaboratoryView;
import com.sonrisa.finance.labs.persistence.LabRepository;
import com.sonrisa.finance.labs.persistence.LabRepository.BalanceRow;
import com.sonrisa.finance.labs.persistence.LabRepository.CostReferenceRow;
import com.sonrisa.finance.labs.persistence.LabRepository.LaboratoryRow;
import com.sonrisa.finance.shared.FinanceAudit;
import com.sonrisa.finance.shared.FinanceException;
import com.sonrisa.finance.shared.FinanceMoney;
import com.sonrisa.finance.shared.FinanceText;
import com.sonrisa.identity.domain.SonrisaUserDetails;
import com.sonrisa.shared.web.ApiException;

/**
 * Laboratories, their optional reference cost per service and their balance (RF-112..RF-116). Reading needs {@code finance:lab:read};
 * writing needs {@code finance:lab:write}. The balance separates cost registered, paid, outstanding and unapplied payments (S4, S10).
 */
@Service
public class LaboratoryService {

	private static final String DUPLICATE = "Ya existe un laboratorio con ese nombre.";

	private final LabRepository repository;
	private final LabOrderService orders;
	private final FinanceMoney money;
	private final FinanceAudit audit;

	LaboratoryService(LabRepository repository, LabOrderService orders, FinanceMoney money, FinanceAudit audit) {
		this.repository = repository;
		this.orders = orders;
		this.money = money;
		this.audit = audit;
	}

	@Transactional(readOnly = true)
	public List<LaboratoryView> list(SonrisaUserDetails actor) {
		require(actor, "finance:lab:read");
		return repository.laboratories().stream().map(LaboratoryService::view).toList();
	}

	@Transactional
	public LaboratoryView create(SonrisaUserDetails actor, String name, String contact) {
		require(actor, "finance:lab:write");
		String cleanName = FinanceText.required(name, 120, "El nombre del laboratorio");
		String cleanContact = FinanceText.optional(contact, 200, "El contacto");
		if (repository.laboratoryNameExists(cleanName, null)) {
			throw new ApiException(HttpStatus.CONFLICT, DUPLICATE);
		}
		UUID id = UUID.randomUUID();
		try {
			repository.insertLaboratory(id, cleanName, cleanContact, actor.id());
		}
		catch (DuplicateKeyException ex) {
			throw new ApiException(HttpStatus.CONFLICT, DUPLICATE);
		}
		auditChange(actor, id, "created");
		return view(find(id));
	}

	@Transactional
	public LaboratoryView update(SonrisaUserDetails actor, UUID id, String name, String contact, Boolean active) {
		require(actor, "finance:lab:write");
		LaboratoryRow before = find(id);
		String cleanName = FinanceText.required(name, 120, "El nombre del laboratorio");
		String cleanContact = FinanceText.optional(contact, 200, "El contacto");
		if (repository.laboratoryNameExists(cleanName, id)) {
			throw new ApiException(HttpStatus.CONFLICT, DUPLICATE);
		}
		try {
			repository.updateLaboratory(id, cleanName, cleanContact, active == null ? before.active() : active);
		}
		catch (DuplicateKeyException ex) {
			throw new ApiException(HttpStatus.CONFLICT, DUPLICATE);
		}
		auditChange(actor, id, "updated");
		return view(find(id));
	}

	@Transactional(readOnly = true)
	public List<CostReferenceView> costReferences(SonrisaUserDetails actor, UUID laboratoryId) {
		require(actor, "finance:lab:read");
		find(laboratoryId);
		return repository.costReferences(laboratoryId).stream().map(this::view).toList();
	}

	/** Records a new reference cost (history is immutable; the last row is the current reference). It never creates a cost of a job. */
	@Transactional
	public CostReferenceView recordCostReference(SonrisaUserDetails actor, UUID laboratoryId, UUID serviceId, String amountRaw, String reasonRaw) {
		require(actor, "finance:lab:write");
		find(laboratoryId);
		if (serviceId == null || repository.serviceName(serviceId).isEmpty()) {
			throw FinanceException.invalid("El servicio no existe.");
		}
		BigDecimal amount = money.parsePositive(amountRaw, "El costo de referencia");
		String reason = FinanceText.optional(reasonRaw, 300, "El motivo");
		UUID id = UUID.randomUUID();
		repository.insertCostReference(id, laboratoryId, serviceId, amount, reason, actor.id());
		Map<String, Object> details = new LinkedHashMap<>();
		details.put("referenceId", id.toString());
		details.put("laboratoryId", laboratoryId.toString());
		details.put("serviceId", serviceId.toString());
		details.put("amount", money.format(amount));
		audit.success(AuditEventType.FINANCE_LAB_COST_REFERENCE_RECORDED, actor, details);
		return view(repository.costReferences(laboratoryId).stream().filter(r -> r.id().equals(id)).findFirst().orElseThrow());
	}

	@Transactional(readOnly = true)
	public LaboratoryBalanceView balance(SonrisaUserDetails actor, UUID laboratoryId) {
		require(actor, "finance:lab:read");
		find(laboratoryId);
		BalanceRow b = repository.laboratoryBalance(laboratoryId);
		return new LaboratoryBalanceView(laboratoryId, money.format(b.cost()), money.format(b.paid()), money.format(b.outstanding()),
				money.format(b.unapplied()), orders.views(repository.labOrdersOfLaboratory(laboratoryId)));
	}

	private LaboratoryRow find(UUID id) {
		return repository.laboratory(id).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "El laboratorio no existe."));
	}

	private void auditChange(SonrisaUserDetails actor, UUID id, String action) {
		Map<String, Object> details = new LinkedHashMap<>();
		details.put("action", action);
		details.put("laboratoryId", id.toString());
		audit.success(AuditEventType.FINANCE_LABORATORY_CHANGED, actor, details);
	}

	private CostReferenceView view(CostReferenceRow r) {
		return new CostReferenceView(r.id(), r.laboratoryId(), r.serviceId(), r.serviceName(), money.format(r.amount()), r.reason(),
				r.actorName(), r.at());
	}

	private static LaboratoryView view(LaboratoryRow row) {
		return new LaboratoryView(row.id(), row.name(), row.contact(), row.active(), row.createdAt());
	}

	private static void require(SonrisaUserDetails actor, String permission) {
		if (!actor.permissions().contains(permission)) {
			throw new AccessDeniedException(permission);
		}
	}
}
