package com.sonrisa.clinical.core.application;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.sonrisa.audit.domain.AuditEventType;
import com.sonrisa.clinical.application.ClinicalGateway;
import com.sonrisa.clinical.application.ClinicalGateway.RecordRef;
import com.sonrisa.clinical.core.domain.ClinicalCommands.EncounterEdit;
import com.sonrisa.clinical.core.domain.ClinicalCommands.EncounterOpen;
import com.sonrisa.clinical.core.domain.ClinicalCommands.ExamInput;
import com.sonrisa.clinical.core.domain.ClinicalCommands.ProcedureInput;
import com.sonrisa.clinical.core.domain.ClinicalViews.AppointmentOption;
import com.sonrisa.clinical.core.domain.ClinicalViews.EncounterDetail;
import com.sonrisa.clinical.core.domain.ClinicalViews.EncounterSummary;
import com.sonrisa.clinical.core.domain.ClinicalViews.Exam;
import com.sonrisa.clinical.core.domain.ClinicalViews.Procedure;
import com.sonrisa.clinical.core.persistence.EncounterRepository;
import com.sonrisa.clinical.core.persistence.EncounterRepository.Draft;
import com.sonrisa.clinical.core.persistence.EncounterRepository.ItemRef;
import com.sonrisa.identity.domain.SonrisaUserDetails;
import com.sonrisa.shared.web.ApiException;
import com.sonrisa.shared.web.PageResponse;

/** Encounters (evolution notes), exam, procedures and closing (RF-023, RF-028, RF-041, FL-08, CA-07). */
@Service
public class EncounterService {

	private static final int MAX_PAGE_SIZE = 50;

	private final EncounterRepository encounters;
	private final ClinicalGateway gateway;

	EncounterService(EncounterRepository encounters, ClinicalGateway gateway) {
		this.encounters = encounters;
		this.gateway = gateway;
	}

	@Transactional(readOnly = true)
	public PageResponse<EncounterSummary> list(UUID patientId, int page, int size) {
		RecordRef ref = gateway.requireRecord(patientId);
		int safePage = Math.max(page, 0);
		int safeSize = Math.min(Math.max(size, 1), MAX_PAGE_SIZE);
		return PageResponse.of(encounters.page(ref.id(), safeSize, (long) safePage * safeSize), safePage, safeSize,
				encounters.count(ref.id()));
	}

	@Transactional(readOnly = true)
	public List<AppointmentOption> appointmentOptions(UUID patientId) {
		gateway.requireRecord(patientId);
		return encounters.appointmentOptions(patientId);
	}

	@Transactional
	public EncounterDetail detail(SonrisaUserDetails actor, UUID patientId, UUID id) {
		RecordRef ref = gateway.requireRecord(patientId);
		gateway.requireEncounter(ref.id(), id);
		gateway.audit(AuditEventType.CLINICAL_RECORD_VIEWED, actor, patientId,
				Map.of("kind", "ENCOUNTER", "encounterId", id.toString()));
		return encounters.detail(ref.id(), id);
	}

	@Transactional
	public EncounterDetail open(SonrisaUserDetails actor, UUID patientId, EncounterOpen requested) {
		RecordRef ref = gateway.requireWritableRecord(patientId);
		if (encounters.findOpen(ref.id()).isPresent()) {
			throw openExists();
		}
		UUID appointmentId = requested.appointmentId();
		if (appointmentId != null) {
			String status = encounters.appointmentStatus(patientId, appointmentId)
					.orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "La cita no existe."));
			if ("CANCELADA".equals(status)) {
				throw new ApiException(HttpStatus.CONFLICT, "La cita está cancelada.");
			}
			if (encounters.appointmentHasEncounter(appointmentId)) {
				throw new ApiException(HttpStatus.CONFLICT, "La cita ya tiene una atención registrada.");
			}
		}
		UUID id = UUID.randomUUID();
		try {
			encounters.insert(id, ref.id(), appointmentId, actor.id(), Texts.clean(requested.reason()));
		}
		catch (DuplicateKeyException e) {
			throw openExists();
		}
		gateway.audit(AuditEventType.CLINICAL_ENTRY_CREATED, actor, patientId, Texts.entry("ENCOUNTER", id));
		return encounters.detail(ref.id(), id);
	}

	@Transactional
	public EncounterDetail update(SonrisaUserDetails actor, UUID patientId, UUID id, EncounterEdit requested) {
		RecordRef ref = gateway.requireWritableRecord(patientId);
		gateway.requireOpenEncounter(ref.id(), id, actor);
		EncounterEdit in = new EncounterEdit(Texts.clean(requested.reason()), Texts.clean(requested.proceduresSummary()),
				Texts.clean(requested.findings()), Texts.clean(requested.indications()),
				Texts.clean(requested.followUpPlan()), requested.version(), Texts.clean(requested.assessment()),
				Texts.clean(requested.prognosis()), Texts.clean(requested.supplies()), Texts.clean(requested.incidents()),
				Texts.clean(requested.patientResponse()));
		if (in.reason() == null) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "El motivo de la atención es obligatorio.");
		}
		if (!encounters.update(ref.id(), id, in)) {
			throw Texts.stale();
		}
		gateway.audit(AuditEventType.CLINICAL_ENTRY_CREATED, actor, patientId,
				Map.of("kind", "ENCOUNTER", "id", id.toString(), "action", "updated"));
		return encounters.detail(ref.id(), id);
	}

	@Transactional
	public Exam saveExam(SonrisaUserDetails actor, UUID patientId, UUID id, ExamInput requested) {
		RecordRef ref = gateway.requireWritableRecord(patientId);
		gateway.requireOpenEncounter(ref.id(), id, actor);
		ExamInput in = new ExamInput(Texts.clean(requested.extraoral()), Texts.clean(requested.intraoral()),
				Texts.clean(requested.tmj()), Texts.clean(requested.softTissue()),
				Texts.clean(requested.periodontium()), Texts.clean(requested.observations()));
		boolean created = encounters.upsertExam(ref.id(), id, in, actor.id());
		gateway.audit(AuditEventType.CLINICAL_ENTRY_CREATED, actor, patientId,
				Map.of("kind", "EXAM", "encounterId", id.toString(), "action", created ? "created" : "updated"));
		return encounters.exam(id).orElseThrow();
	}

	@Transactional
	public Procedure addProcedure(SonrisaUserDetails actor, UUID patientId, UUID id, ProcedureInput requested) {
		RecordRef ref = gateway.requireWritableRecord(patientId);
		gateway.requireOpenEncounter(ref.id(), id, actor);
		if (requested.toothCode() != null && !Texts.validTooth(requested.toothCode())) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "La pieza dental no es válida (nomenclatura FDI).");
		}
		if (requested.completesItem() && requested.treatmentItemId() == null) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "Para completar un ítem indica el ítem del plan.");
		}
		ProcedureInput in = new ProcedureInput(Texts.clean(requested.description()), requested.toothCode(),
				requested.surface(), Texts.clean(requested.notes()), requested.treatmentItemId(),
				requested.completesItem(), Texts.clean(requested.anatomicalArea()));
		ItemRef item = null;
		if (in.treatmentItemId() != null) {
			item = encounters.lockItem(ref.id(), in.treatmentItemId())
					.orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "El ítem del plan no existe."));
			if ("CANCELADO".equals(item.itemStatus()) || "REALIZADO".equals(item.itemStatus())
					|| "CANCELADO".equals(item.planStatus()) || "COMPLETADO".equals(item.planStatus())) {
				throw new ApiException(HttpStatus.CONFLICT, "El ítem del plan ya no admite procedimientos.");
			}
		}
		UUID procedureId = UUID.randomUUID();
		encounters.insertProcedure(procedureId, ref.id(), id, in, actor.id());
		if (item != null) {
			advancePlan(ref.id(), id, actor, item, in.completesItem());
		}
		gateway.audit(AuditEventType.CLINICAL_ENTRY_CREATED, actor, patientId, Texts.entry("PROCEDURE", procedureId));
		return encounters.procedure(procedureId);
	}

	/** Moves the linked item (and its plan) forward and records the follow-up events. */
	private void advancePlan(UUID recordId, UUID encounterId, SonrisaUserDetails actor, ItemRef item, boolean completes) {
		String target = completes ? "REALIZADO" : "EN_CURSO";
		if (!target.equals(item.itemStatus())) {
			encounters.setItemStatus(item.itemId(), target);
			encounters.insertEvent(recordId, item.planId(), item.itemId(), "ITEM_STATUS", item.itemStatus(), target,
					encounterId, actor.id());
		}
		String planStatus = item.planStatus();
		if ("PROPUESTO".equals(planStatus)) {
			encounters.setPlanStatus(item.planId(), "EN_CURSO");
			encounters.insertEvent(recordId, item.planId(), null, "PLAN_STATUS", planStatus, "EN_CURSO", encounterId,
					actor.id());
			planStatus = "EN_CURSO";
		}
		if (encounters.allItemsFinished(item.planId())) {
			encounters.setPlanStatus(item.planId(), "COMPLETADO");
			encounters.insertEvent(recordId, item.planId(), null, "PLAN_STATUS", planStatus, "COMPLETADO", encounterId,
					actor.id());
		}
	}

	@Transactional
	public EncounterDetail close(SonrisaUserDetails actor, UUID patientId, UUID id, int version) {
		RecordRef ref = gateway.requireWritableRecord(patientId);
		gateway.requireOpenEncounter(ref.id(), id, actor);
		Draft draft = encounters.draft(ref.id(), id);
		if (!Texts.has(draft.reason()) || !(Texts.has(draft.proceduresSummary()) || Texts.has(draft.findings()))) {
			throw new ApiException(HttpStatus.CONFLICT,
					"Completa al menos los procedimientos o los hallazgos antes de cerrar.");
		}
		if (!encounters.close(ref.id(), id, actor.id(), version)) {
			throw Texts.stale();
		}
		gateway.audit(AuditEventType.CLINICAL_ENCOUNTER_CLOSED, actor, patientId,
				Map.of("encounterId", id.toString()));
		return encounters.detail(ref.id(), id);
	}

	private static ApiException openExists() {
		return new ApiException(HttpStatus.CONFLICT, "Ya hay una atención abierta para este paciente.");
	}
}
