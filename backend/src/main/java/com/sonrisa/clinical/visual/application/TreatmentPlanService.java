package com.sonrisa.clinical.visual.application;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.sonrisa.audit.domain.AuditEventType;
import com.sonrisa.catalog.application.CatalogService;
import com.sonrisa.catalog.application.ServiceSummary;
import com.sonrisa.clinical.application.ClinicalGateway;
import com.sonrisa.clinical.application.ClinicalGateway.RecordRef;
import com.sonrisa.clinical.visual.domain.TreatmentPlan;
import com.sonrisa.clinical.visual.domain.TreatmentPlan.ItemCounts;
import com.sonrisa.clinical.visual.domain.TreatmentPlan.PlanDetail;
import com.sonrisa.clinical.visual.domain.TreatmentPlan.PlanItem;
import com.sonrisa.clinical.visual.domain.TreatmentPlan.PlanRow;
import com.sonrisa.clinical.visual.domain.TreatmentPlan.PlanSummary;
import com.sonrisa.clinical.visual.persistence.PlanRepository;
import com.sonrisa.identity.domain.SonrisaUserDetails;
import com.sonrisa.shared.web.ApiException;

/**
 * Treatment plans (RF-027). The transitions of an item to EN_CURSO/REALIZADO and of the plan to
 * EN_CURSO/COMPLETADO happen when procedures are recorded (encounter block); here only creation, editing and
 * cancellation. Every change is logged in {@code treatment_event}. Services are validated through
 * {@link CatalogService}, never through the catalog tables.
 */
@Service
public class TreatmentPlanService {

	static final String STALE = "El registro cambió mientras lo editabas. Recarga e inténtalo de nuevo.";

	/** Validated input of a plan item. {@code plannedSessions} null means 1 (or keep, when editing). */
	public record ItemCommand(String description, UUID serviceId, Integer toothCode, String surface,
			Integer plannedSessions, String anatomicalArea) {
	}

	public record PlanCommand(String title, String objective, String alternatives, String risks,
			List<ItemCommand> items, String justification) {
	}

	private final ClinicalGateway gateway;
	private final PlanRepository repository;
	private final CatalogService catalog;

	TreatmentPlanService(ClinicalGateway gateway, PlanRepository repository, CatalogService catalog) {
		this.gateway = gateway;
		this.repository = repository;
		this.catalog = catalog;
	}

	@Transactional(readOnly = true)
	public List<PlanSummary> list(UUID patientId, String status) {
		if (status != null && !TreatmentPlan.STATUSES.contains(status)) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "El estado del plan no es válido.");
		}
		return repository.summaries(gateway.requireRecord(patientId).id(), status);
	}

	@Transactional(readOnly = true)
	public PlanDetail detail(UUID patientId, UUID planId) {
		RecordRef record = gateway.requireRecord(patientId);
		return detail(requirePlan(record, planId));
	}

	@Transactional
	public PlanDetail create(SonrisaUserDetails actor, UUID patientId, PlanCommand command) {
		RecordRef record = gateway.requireWritableRecord(patientId);
		List<ItemCommand> items = command.items() == null ? List.of() : command.items();
		items.forEach(this::validateItem);
		UUID planId = UUID.randomUUID();
		repository.insertPlan(planId, record.id(), command.title(), command.objective(), command.alternatives(),
				command.risks(), actor.id(), command.justification());
		repository.insertEvent(record.id(), planId, null, "PLAN_CREATED", null, "PROPUESTO", null, actor.id());
		gateway.audit(AuditEventType.CLINICAL_ENTRY_CREATED, actor, patientId,
				Map.of("kind", "PLAN", "planId", planId.toString()));
		int seq = 1;
		for (ItemCommand item : items) {
			insertItem(actor, patientId, record, planId, seq++, item);
		}
		return detail(requirePlan(record, planId));
	}

	@Transactional
	public PlanDetail update(SonrisaUserDetails actor, UUID patientId, UUID planId, String title, String objective,
			String alternatives, String risks, int version, String justification) {
		RecordRef record = gateway.requireWritableRecord(patientId);
		PlanRow plan = requirePlan(record, planId);
		requireOpen(plan);
		if (!repository.updatePlan(record.id(), planId, title, objective, alternatives, risks, version, justification)) {
			throw new ApiException(HttpStatus.CONFLICT, STALE);
		}
		repository.insertEvent(record.id(), planId, null, "PLAN_UPDATED", null, null, null, actor.id());
		return detail(requirePlan(record, planId));
	}

	/** Cancels the plan and every item that is not already final. The reason is kept on the plan event only. */
	@Transactional
	public PlanDetail cancel(SonrisaUserDetails actor, UUID patientId, UUID planId, String reason) {
		RecordRef record = gateway.requireWritableRecord(patientId);
		PlanRow plan = requirePlan(record, planId);
		requireOpen(plan);
		for (PlanItem item : repository.items(planId)) {
			if ("PENDIENTE".equals(item.status()) || "EN_CURSO".equals(item.status())) {
				repository.setItemStatus(item.id(), "CANCELADO");
				repository.insertEvent(record.id(), planId, item.id(), "ITEM_STATUS", item.status(), "CANCELADO", null,
						actor.id());
			}
		}
		repository.setPlanStatus(planId, "CANCELADO");
		repository.insertEvent(record.id(), planId, null, "PLAN_STATUS", plan.status(), "CANCELADO", null, actor.id(),
				reason);
		return detail(requirePlan(record, planId));
	}

	/**
	 * The patient's answer to a proposed plan. Accepting adds no status: it records who took the answer and when.
	 * Rejecting cancels the plan, keeping the reason. It never marks anything as performed.
	 */
	@Transactional
	public PlanDetail decide(SonrisaUserDetails actor, UUID patientId, UUID planId, boolean accepted, String reason) {
		RecordRef record = gateway.requireWritableRecord(patientId);
		PlanRow plan = requirePlan(record, planId);
		requireOpen(plan);
		if (plan.acceptedAt() != null) {
			throw new ApiException(HttpStatus.CONFLICT, "El plan ya fue aceptado.");
		}
		if (accepted) {
			repository.accept(planId, actor.id());
			repository.insertEvent(record.id(), planId, null, "PLAN_ACCEPTED", null, null, null, actor.id());
			gateway.audit(AuditEventType.CLINICAL_ENTRY_CREATED, actor, patientId,
					Map.of("kind", "PLAN_DECISION", "planId", planId.toString()));
			return detail(requirePlan(record, planId));
		}
		if (!"PROPUESTO".equals(plan.status())) {
			throw new ApiException(HttpStatus.CONFLICT, "Solo se puede rechazar un plan propuesto.");
		}
		repository.insertEvent(record.id(), planId, null, "PLAN_REJECTED", null, null, null, actor.id(), reason);
		return cancel(actor, patientId, planId, reason);
	}

	@Transactional
	public PlanItem addItem(SonrisaUserDetails actor, UUID patientId, UUID planId, ItemCommand command) {
		RecordRef record = gateway.requireWritableRecord(patientId);
		PlanRow plan = requirePlan(record, planId);
		requireOpen(plan);
		validateItem(command);
		UUID id = insertItem(actor, patientId, record, planId, repository.nextSeq(planId), command);
		return enrich(List.of(repository.item(planId, id).orElseThrow())).get(0);
	}

	@Transactional
	public PlanItem updateItem(SonrisaUserDetails actor, UUID patientId, UUID planId, UUID itemId,
			ItemCommand command, int version) {
		RecordRef record = gateway.requireWritableRecord(patientId);
		requireOpen(requirePlan(record, planId));
		PlanItem current = requireItem(planId, itemId);
		if (!"PENDIENTE".equals(current.status())) {
			throw new ApiException(HttpStatus.CONFLICT, "Solo se pueden editar ítems pendientes.");
		}
		validateItem(command);
		int sessions = command.plannedSessions() == null ? current.plannedSessions() : command.plannedSessions();
		if (!repository.updateItem(planId, itemId, command.serviceId(), command.description(), command.toothCode(),
				command.surface(), sessions, version, command.anatomicalArea())) {
			throw new ApiException(HttpStatus.CONFLICT, STALE);
		}
		repository.insertEvent(record.id(), planId, itemId, "ITEM_UPDATED", null, null, null, actor.id());
		return enrich(List.of(requireItem(planId, itemId))).get(0);
	}

	/** Cancels one item that is not final; closes the plan when nothing active remains. The reason is kept on the item event only. */
	@Transactional
	public PlanItem cancelItem(SonrisaUserDetails actor, UUID patientId, UUID planId, UUID itemId, String reason) {
		RecordRef record = gateway.requireWritableRecord(patientId);
		PlanRow plan = requirePlan(record, planId);
		requireOpen(plan);
		PlanItem item = requireItem(planId, itemId);
		if (!"PENDIENTE".equals(item.status()) && !"EN_CURSO".equals(item.status())) {
			throw new ApiException(HttpStatus.CONFLICT, "El ítem ya está " + ("REALIZADO".equals(item.status())
					? "realizado" : "cancelado") + " y no se puede cancelar.");
		}
		repository.setItemStatus(itemId, "CANCELADO");
		repository.insertEvent(record.id(), planId, itemId, "ITEM_STATUS", item.status(), "CANCELADO", null,
				actor.id(), reason);
		ItemCounts counts = counts(repository.items(planId));
		if (counts.pending() + counts.inProgress() == 0) {
			String closing = counts.done() > 0 ? "COMPLETADO" : "CANCELADO";
			repository.setPlanStatus(planId, closing);
			repository.insertEvent(record.id(), planId, null, "PLAN_STATUS", plan.status(), closing, null, actor.id());
		}
		return enrich(List.of(requireItem(planId, itemId))).get(0);
	}

	// ---- helpers ----

	private UUID insertItem(SonrisaUserDetails actor, UUID patientId, RecordRef record, UUID planId, int seq,
			ItemCommand item) {
		UUID id = UUID.randomUUID();
		try {
			repository.insertItem(id, planId, record.id(), seq, item.serviceId(), item.description(),
					item.toothCode(), item.surface(), item.plannedSessions() == null ? 1 : item.plannedSessions(),
					item.anatomicalArea());
		}
		catch (DuplicateKeyException ex) {
			throw new ApiException(HttpStatus.CONFLICT, STALE);
		}
		repository.insertEvent(record.id(), planId, id, "ITEM_ADDED", null, "PENDIENTE", null, actor.id());
		gateway.audit(AuditEventType.CLINICAL_ENTRY_CREATED, actor, patientId,
				Map.of("kind", "PLAN_ITEM", "planId", planId.toString(), "itemId", id.toString()));
		return id;
	}

	private void validateItem(ItemCommand item) {
		if (item.toothCode() != null) {
			OdontogramService.requireTooth(item.toothCode());
		}
		if (item.surface() != null && item.toothCode() == null) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "Indica la pieza de la superficie.");
		}
		if (item.serviceId() != null) {
			catalog.requireActive(item.serviceId());
		}
	}

	private PlanRow requirePlan(RecordRef record, UUID planId) {
		return repository.plan(record.id(), planId)
				.orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "El plan de tratamiento no existe."));
	}

	private PlanItem requireItem(UUID planId, UUID itemId) {
		return repository.item(planId, itemId)
				.orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "El ítem del plan no existe."));
	}

	private static void requireOpen(PlanRow plan) {
		if (TreatmentPlan.closed(plan.status())) {
			throw new ApiException(HttpStatus.CONFLICT, "El plan está cerrado y no admite cambios.");
		}
	}

	private PlanDetail detail(PlanRow plan) {
		List<PlanItem> items = enrich(repository.items(plan.id()));
		return new PlanDetail(plan.id(), plan.title(), plan.status(), plan.createdAt(), plan.author(), counts(items),
				plan.objective(), plan.alternatives(), plan.risks(), plan.version(), items,
				repository.events(plan.id()), plan.justification(), plan.acceptedAt(), plan.acceptedBy());
	}

	/** Adds the service names (resolved through the catalog module). */
	private List<PlanItem> enrich(List<PlanItem> items) {
		Set<UUID> ids = new HashSet<>();
		items.forEach(i -> {
			if (i.serviceId() != null) {
				ids.add(i.serviceId());
			}
		});
		if (ids.isEmpty()) {
			return items;
		}
		Map<UUID, ServiceSummary> services = catalog.summaries(ids);
		return items.stream().map(i -> {
			ServiceSummary s = i.serviceId() == null ? null : services.get(i.serviceId());
			return s == null ? i : i.withServiceName(s.name());
		}).toList();
	}

	private static ItemCounts counts(List<PlanItem> items) {
		int pending = 0;
		int inProgress = 0;
		int done = 0;
		int cancelled = 0;
		for (PlanItem i : items) {
			switch (i.status()) {
				case "PENDIENTE" -> pending++;
				case "EN_CURSO" -> inProgress++;
				case "REALIZADO" -> done++;
				default -> cancelled++;
			}
		}
		return new ItemCounts(items.size(), pending, inProgress, done, cancelled);
	}
}
