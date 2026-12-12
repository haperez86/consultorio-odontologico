package com.sonrisa.clinical.visual.application;

import java.util.LinkedHashMap;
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
import com.sonrisa.clinical.visual.domain.Dentition;
import com.sonrisa.clinical.visual.domain.Odontogram;
import com.sonrisa.clinical.visual.domain.ToothCondition;
import com.sonrisa.clinical.visual.domain.ToothFindingEntry;
import com.sonrisa.clinical.visual.persistence.ToothRepository;
import com.sonrisa.identity.domain.SonrisaUserDetails;
import com.sonrisa.shared.web.ApiException;

/**
 * Odontogram (RF-024, RF-025, CA-08). Findings are append-only: a newer finding for the same tooth and surface
 * supersedes the previous one, so the current state is derived and the history of every tooth is preserved.
 */
@Service
public class OdontogramService {

	/** Validated input of a finding. */
	public record FindingCommand(UUID encounterId, int toothCode, String surface, String conditionCode,
			String notes) {
	}

	private final ClinicalGateway gateway;
	private final ToothRepository repository;

	OdontogramService(ClinicalGateway gateway, ToothRepository repository) {
		this.gateway = gateway;
		this.repository = repository;
	}

	@Transactional(readOnly = true)
	public List<ToothCondition> conditions() {
		return repository.activeConditions();
	}

	/** Current state of every tooth of the dentition, including teeth without findings. Audited as a record view. */
	@Transactional
	public Odontogram odontogram(SonrisaUserDetails actor, UUID patientId, Dentition dentition) {
		RecordRef record = gateway.requireRecord(patientId);
		Map<Integer, ToothFindingEntry> whole = new LinkedHashMap<>();
		Map<Integer, Map<String, ToothFindingEntry>> surfaces = new LinkedHashMap<>();
		for (ToothFindingEntry f : repository.currentFindings(record.id(), dentition == Dentition.TEMPORARY)) {
			if (f.surface() == null) {
				whole.put(f.toothCode(), f);
			}
			else {
				surfaces.computeIfAbsent(f.toothCode(), k -> new LinkedHashMap<>()).put(f.surface(), f);
			}
		}
		List<Odontogram.Tooth> teeth = dentition.codes().stream()
				.map(code -> new Odontogram.Tooth(code, whole.get(code), surfaces.getOrDefault(code, Map.of())))
				.toList();
		gateway.audit(AuditEventType.CLINICAL_RECORD_VIEWED, actor, patientId, Map.of("area", "odontogram"));
		return new Odontogram(dentition.name(), teeth);
	}

	/** Every finding of one tooth, oldest first, superseded ones included. */
	@Transactional
	public List<ToothFindingEntry> history(SonrisaUserDetails actor, UUID patientId, int toothCode) {
		RecordRef record = gateway.requireRecord(patientId);
		requireTooth(toothCode);
		List<ToothFindingEntry> history = repository.findingHistory(record.id(), toothCode);
		gateway.audit(AuditEventType.CLINICAL_RECORD_VIEWED, actor, patientId,
				Map.of("area", "odontogram-history", "toothCode", String.valueOf(toothCode)));
		return history;
	}

	@Transactional
	public ToothFindingEntry register(SonrisaUserDetails actor, UUID patientId, FindingCommand command) {
		RecordRef record = gateway.requireWritableRecord(patientId);
		gateway.requireOpenEncounter(record.id(), command.encounterId(), actor);
		requireTooth(command.toothCode());
		ToothCondition condition = repository.activeCondition(command.conditionCode())
				.orElseThrow(() -> new ApiException(HttpStatus.BAD_REQUEST, "La condición no existe o no está activa."));
		if (command.surface() == null && !condition.allowsWholeTooth()) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "La condición «" + condition.name()
					+ "» requiere indicar una superficie.");
		}
		if (command.surface() != null && !condition.allowsSurface()) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "La condición «" + condition.name()
					+ "» aplica a la pieza completa y no admite superficie.");
		}
		repository.lockSlot(record.id(), command.toothCode(), command.surface());
		UUID supersedes = repository.currentFindingId(record.id(), command.toothCode(), command.surface()).orElse(null);
		UUID id = UUID.randomUUID();
		try {
			repository.insertFinding(id, record.id(), command.encounterId(), command.toothCode(), command.surface(),
					condition.code(), command.notes(), supersedes, actor.id());
		}
		catch (DuplicateKeyException ex) {
			throw new ApiException(HttpStatus.CONFLICT,
					"El hallazgo vigente cambió mientras lo editabas. Recarga e inténtalo de nuevo.");
		}
		gateway.audit(AuditEventType.CLINICAL_ENTRY_CREATED, actor, patientId, Map.of("kind", "FINDING",
				"findingId", id.toString(), "encounterId", command.encounterId().toString()));
		return repository.finding(id);
	}

	static void requireTooth(int toothCode) {
		if (!Dentition.isValidTooth(toothCode)) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "La pieza no es válida (numeración FDI).");
		}
	}
}
