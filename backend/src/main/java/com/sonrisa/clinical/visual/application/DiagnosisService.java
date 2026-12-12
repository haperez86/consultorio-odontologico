package com.sonrisa.clinical.visual.application;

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
import com.sonrisa.clinical.visual.domain.DiagnosisEntry;
import com.sonrisa.clinical.visual.persistence.ToothRepository;
import com.sonrisa.identity.domain.SonrisaUserDetails;
import com.sonrisa.shared.web.ApiException;

/** Diagnoses (RF-026): written by the professional, never generated; append-only with supersession. */
@Service
public class DiagnosisService {

	private static final String SUPERSEDED = "El diagnóstico ya fue reemplazado por una versión más reciente.";

	private final ClinicalGateway gateway;
	private final ToothRepository repository;

	DiagnosisService(ClinicalGateway gateway, ToothRepository repository) {
		this.gateway = gateway;
		this.repository = repository;
	}

	/** Current diagnoses; {@code status} is ACTIVE, RESOLVED or null for both. */
	@Transactional(readOnly = true)
	public List<DiagnosisEntry> list(UUID patientId, String status) {
		RecordRef record = gateway.requireRecord(patientId);
		return repository.currentDiagnoses(record.id(), status);
	}

	@Transactional(readOnly = true)
	public List<DiagnosisEntry> history(UUID patientId, UUID diagnosisId) {
		RecordRef record = gateway.requireRecord(patientId);
		requireDiagnosis(record, diagnosisId);
		return repository.diagnosisChain(record.id(), diagnosisId);
	}

	@Transactional
	public DiagnosisEntry create(SonrisaUserDetails actor, UUID patientId, UUID encounterId, String description,
			Integer toothCode) {
		RecordRef record = gateway.requireWritableRecord(patientId);
		gateway.requireOpenEncounter(record.id(), encounterId, actor);
		if (toothCode != null) {
			OdontogramService.requireTooth(toothCode);
		}
		UUID id = UUID.randomUUID();
		repository.insertDiagnosis(id, record.id(), encounterId, toothCode, description, "ACTIVE", null, actor.id());
		audit(actor, patientId, id, encounterId);
		return requireDiagnosis(record, id);
	}

	/** New entry that replaces the current one; the previous entry is kept. */
	@Transactional
	public DiagnosisEntry revise(SonrisaUserDetails actor, UUID patientId, UUID diagnosisId, UUID encounterId,
			String description, String status) {
		RecordRef record = gateway.requireWritableRecord(patientId);
		DiagnosisEntry previous = requireDiagnosis(record, diagnosisId);
		gateway.requireOpenEncounter(record.id(), encounterId, actor);
		if (repository.diagnosisSuperseded(diagnosisId)) {
			throw new ApiException(HttpStatus.CONFLICT, SUPERSEDED);
		}
		UUID id = UUID.randomUUID();
		try {
			repository.insertDiagnosis(id, record.id(), encounterId, previous.toothCode(),
					description == null ? previous.description() : description,
					status == null ? previous.status() : status, diagnosisId, actor.id());
		}
		catch (DuplicateKeyException ex) {
			throw new ApiException(HttpStatus.CONFLICT, SUPERSEDED);
		}
		audit(actor, patientId, id, encounterId);
		return requireDiagnosis(record, id);
	}

	private DiagnosisEntry requireDiagnosis(RecordRef record, UUID id) {
		return repository.diagnosis(record.id(), id)
				.orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "El diagnóstico no existe."));
	}

	private void audit(SonrisaUserDetails actor, UUID patientId, UUID diagnosisId, UUID encounterId) {
		gateway.audit(AuditEventType.CLINICAL_ENTRY_CREATED, actor, patientId, Map.of("kind", "DIAGNOSIS",
				"diagnosisId", diagnosisId.toString(), "encounterId", encounterId.toString()));
	}
}
