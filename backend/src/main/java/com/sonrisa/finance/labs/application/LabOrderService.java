package com.sonrisa.finance.labs.application;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.sonrisa.audit.domain.AuditEventType;
import com.sonrisa.finance.labs.domain.LabViews.CostVersionView;
import com.sonrisa.finance.labs.domain.LabViews.Dates;
import com.sonrisa.finance.labs.domain.LabViews.DateEventView;
import com.sonrisa.finance.labs.domain.LabViews.LabOrderView;
import com.sonrisa.finance.labs.domain.LabViews.Ref;
import com.sonrisa.finance.labs.persistence.LabRepository;
import com.sonrisa.finance.labs.persistence.LabRepository.CostRow;
import com.sonrisa.finance.labs.persistence.LabRepository.DateEventRow;
import com.sonrisa.finance.labs.persistence.LabRepository.LabOrderRow;
import com.sonrisa.finance.labs.persistence.LabRepository.LaboratoryRow;
import com.sonrisa.finance.labs.persistence.LabRepository.WorkOrderRef;
import com.sonrisa.finance.shared.FinanceAudit;
import com.sonrisa.finance.shared.FinanceException;
import com.sonrisa.finance.shared.FinanceMoney;
import com.sonrisa.finance.shared.FinanceText;
import com.sonrisa.identity.domain.SonrisaUserDetails;
import com.sonrisa.shared.web.ApiException;

/**
 * Lab jobs, their explicit separate dates and their versioned costs (RF-112..RF-116, 13.6, CA-44, CA-45). Cost is not payment (S4): the cost
 * of a job is versioned here, what was paid to the laboratory is in {@link LabPaymentService}. A date is fixed once; changing it needs a
 * reason and keeps the previous value as an event. The job row is locked ({@code SELECT ... FOR UPDATE}) before any cost or date change.
 * Audit details carry identifiers, amounts and types only (S13).
 */
@Service
public class LabOrderService {

	private static final int LIST_LIMIT = 500;
	private static final String READ = "finance:lab:read";
	private static final String WRITE = "finance:lab:write";
	private static final String ORDER_NOTE = "Trabajo de laboratorio asociado";

	public record CreateCommand(UUID workOrderId, UUID workOrderItemId, UUID laboratoryId, LocalDate requestedOn, String agreedCost, String note) {
	}

	public record DatesCommand(LocalDate requestedOn, LocalDate receivedOn, LocalDate deliveredOn, String reason) {
	}

	public record CostCommand(String amount, String kind, String reason) {
	}

	private final LabRepository repository;
	private final FinanceMoney money;
	private final FinanceAudit audit;

	LabOrderService(LabRepository repository, FinanceMoney money, FinanceAudit audit) {
		this.repository = repository;
		this.money = money;
		this.audit = audit;
	}

	// ---- reads -----------------------------------------------------------------------------------------------------

	@Transactional(readOnly = true)
	public LabOrderView get(SonrisaUserDetails actor, UUID id) {
		require(actor, READ);
		return views(List.of(find(id))).get(0);
	}

	@Transactional(readOnly = true)
	public List<LabOrderView> list(SonrisaUserDetails actor, UUID laboratoryId, UUID workOrderId, LocalDate from, LocalDate to) {
		require(actor, READ);
		if (from != null && to != null && from.isAfter(to)) {
			throw FinanceException.invalid("La fecha inicial no puede ser posterior a la final.");
		}
		return views(repository.labOrders(laboratoryId, workOrderId, from, to, LIST_LIMIT));
	}

	// ---- create ----------------------------------------------------------------------------------------------------

	@Transactional
	public LabOrderView create(SonrisaUserDetails actor, CreateCommand cmd) {
		require(actor, WRITE);
		if (cmd.workOrderId() == null || cmd.laboratoryId() == null) {
			throw FinanceException.invalid("La orden de trabajo y el laboratorio son obligatorios.");
		}
		WorkOrderRef order = repository.workOrder(cmd.workOrderId())
				.orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "La orden de trabajo no existe."));
		LaboratoryRow laboratory = repository.laboratory(cmd.laboratoryId())
				.orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "El laboratorio no existe."));
		if (!laboratory.active()) {
			throw FinanceException.invalid("El laboratorio está inactivo.");
		}
		if (cmd.workOrderItemId() != null && !repository.itemBelongsToOrder(cmd.workOrderItemId(), order.id())) {
			throw FinanceException.invalid("El ítem no pertenece a la orden de trabajo.");
		}
		String note = FinanceText.optional(cmd.note(), 300, "La nota");
		BigDecimal cost = cmd.agreedCost() == null || cmd.agreedCost().isBlank() ? null : money.parsePositive(cmd.agreedCost(), "El costo acordado");
		UUID id = UUID.randomUUID();
		repository.insertLabOrder(id, order.id(), cmd.workOrderItemId(), laboratory.id(), note, actor.id());
		// RF-098: the order log (visible to finance:read) only learns that a job exists; never a cost, an amount or the laboratory (CA-44, CA-54).
		repository.insertOrderNote(order.id(), ORDER_NOTE, actor.id());
		if (cmd.requestedOn() != null) {
			repository.insertDateEvent(UUID.randomUUID(), id, "REQUESTED", cmd.requestedOn(), null, null, actor.id());
		}
		if (cost != null) {
			repository.insertCost(UUID.randomUUID(), id, 1, cost, "AGREED", null, actor.id());
		}
		Map<String, Object> details = new LinkedHashMap<>();
		details.put("labOrderId", id.toString());
		details.put("workOrderId", order.id().toString());
		details.put("laboratoryId", laboratory.id().toString());
		if (cost != null) {
			details.put("agreedCost", money.format(cost));
		}
		audit.success(AuditEventType.FINANCE_LAB_ORDER_CREATED, actor, details);
		return views(List.of(find(id))).get(0);
	}

	// ---- dates (explicit and separate; changing one needs a reason) ------------------------------------------------

	@Transactional
	public LabOrderView changeDates(SonrisaUserDetails actor, UUID id, DatesCommand cmd) {
		require(actor, WRITE);
		find(id);
		repository.lockLabOrder(id);
		String reason = FinanceText.optional(cmd.reason(), 300, "El motivo");
		Map<String, LocalDate> requested = new LinkedHashMap<>();
		requested.put("REQUESTED", cmd.requestedOn());
		requested.put("RECEIVED", cmd.receivedOn());
		requested.put("DELIVERED", cmd.deliveredOn());
		requested.values().removeIf(java.util.Objects::isNull);
		if (requested.isEmpty()) {
			throw FinanceException.invalid("Indique al menos una fecha.");
		}
		List<String> changed = new ArrayList<>();
		for (Map.Entry<String, LocalDate> entry : requested.entrySet()) {
			LocalDate current = repository.currentDate(id, entry.getKey()).orElse(null);
			if (entry.getValue().equals(current)) {
				continue;
			}
			if (current != null && reason == null) {
				throw FinanceException.invalid("Cambiar una fecha ya registrada exige un motivo.");
			}
			repository.insertDateEvent(UUID.randomUUID(), id, entry.getKey(), entry.getValue(), current, current == null ? null : reason,
					actor.id());
			changed.add(entry.getKey());
		}
		if (!changed.isEmpty()) {
			Map<String, Object> details = new LinkedHashMap<>();
			details.put("labOrderId", id.toString());
			details.put("changed", String.join(",", changed));
			audit.success(AuditEventType.FINANCE_LAB_ORDER_DATES_CHANGED, actor, details);
		}
		return views(List.of(find(id))).get(0);
	}

	// ---- costs (versioned; cost is not payment) --------------------------------------------------------------------

	@Transactional
	public LabOrderView recordCost(SonrisaUserDetails actor, UUID id, CostCommand cmd) {
		require(actor, WRITE);
		LabOrderRow before = find(id);
		BigDecimal amount = money.parsePositive(cmd.amount(), "El costo");
		String kind = cmd.kind() == null || cmd.kind().isBlank() ? null : cmd.kind().strip().toUpperCase();
		if (kind != null && !kind.equals("AGREED") && !kind.equals("ADJUSTED")) {
			throw FinanceException.invalid("El tipo de costo no es válido (AGREED o ADJUSTED).");
		}
		String reason = FinanceText.optional(cmd.reason(), 300, "El motivo");
		repository.lockLabOrder(id);
		int version = repository.currentVersion(id) + 1;
		if (version == 1) {
			if (kind != null && !kind.equals("AGREED")) {
				throw FinanceException.invalid("El primer costo de un trabajo es el costo acordado (AGREED).");
			}
			kind = "AGREED";
		}
		else {
			if (kind != null && !kind.equals("ADJUSTED")) {
				throw FinanceException.invalid("Un trabajo con costo registrado solo admite ajustes (ADJUSTED).");
			}
			kind = "ADJUSTED";
			if (reason == null) {
				throw FinanceException.invalid("Ajustar el costo exige un motivo.");
			}
		}
		BigDecimal paid = repository.labOrder(id).orElseThrow().paid();
		if (amount.compareTo(paid) < 0) {
			Map<String, Object> details = new LinkedHashMap<>();
			details.put("labOrderId", id.toString());
			details.put("amount", money.format(amount));
			details.put("paid", money.format(paid));
			details.put("code", "COST_BELOW_PAID");
			audit.failure(AuditEventType.FINANCE_LAB_COST_RECORDED, actor, details);
			throw new FinanceException(HttpStatus.CONFLICT, "COST_BELOW_PAID",
					"El costo no puede quedar por debajo de lo ya pagado al laboratorio por este trabajo (" + money.format(paid) + ").");
		}
		repository.insertCost(UUID.randomUUID(), id, version, amount, kind, version == 1 ? null : reason, actor.id());
		Map<String, Object> details = new LinkedHashMap<>();
		details.put("labOrderId", id.toString());
		details.put("version", version);
		details.put("kind", kind);
		details.put("amount", money.format(amount));
		if (before.cost() != null) {
			details.put("previousAmount", money.format(before.cost()));
		}
		audit.success(AuditEventType.FINANCE_LAB_COST_RECORDED, actor, details);
		return views(List.of(find(id))).get(0);
	}

	// ---- views -----------------------------------------------------------------------------------------------------

	/** Builds the views with the full history of costs and dates of every job (two queries, not one per job). */
	public List<LabOrderView> views(List<LabOrderRow> rows) {
		List<UUID> ids = rows.stream().map(LabOrderRow::id).toList();
		Map<UUID, List<CostRow>> costs = repository.costs(ids).stream().collect(Collectors.groupingBy(CostRow::labOrderId));
		Map<UUID, List<DateEventRow>> events = repository.dateEvents(ids).stream().collect(Collectors.groupingBy(DateEventRow::labOrderId));
		List<LabOrderView> result = new ArrayList<>();
		for (LabOrderRow o : rows) {
			BigDecimal cost = o.cost() == null ? BigDecimal.ZERO : o.cost();
			result.add(new LabOrderView(o.id(), o.workOrderId(), o.workOrderNumber(), o.workOrderItemId(), new Ref(o.laboratoryId(), o.laboratoryName()),
					o.note(), new Dates(o.requestedOn(), o.receivedOn(), o.deliveredOn()), o.cost() == null ? null : money.format(o.cost()),
					money.format(o.paid()), money.format(cost.subtract(o.paid())),
					costs.getOrDefault(o.id(), List.of()).stream()
							.map(c -> new CostVersionView(c.version(), money.format(c.amount()), c.kind(), c.reason(), c.actorName(), c.at())).toList(),
					events.getOrDefault(o.id(), List.of()).stream()
							.map(e -> new DateEventView(e.kind(), e.occurredOn(), e.previousOn(), e.reason(), e.actorName(), e.at())).toList(),
					o.createdByName(), o.createdAt()));
		}
		return result;
	}

	private LabOrderRow find(UUID id) {
		return repository.labOrder(id).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "El trabajo de laboratorio no existe."));
	}

	private static void require(SonrisaUserDetails actor, String permission) {
		if (!actor.permissions().contains(permission)) {
			throw new AccessDeniedException(permission);
		}
	}
}
