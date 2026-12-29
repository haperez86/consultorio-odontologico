package com.sonrisa.clinical.application;

import java.util.Map;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

import com.sonrisa.audit.application.AuditService;
import com.sonrisa.audit.domain.AuditEventType;
import com.sonrisa.audit.domain.AuditOutcome;
import com.sonrisa.identity.domain.SonrisaUserDetails;
import com.sonrisa.shared.web.ApiException;

/**
 * Shared guard rails of the clinical module (RF-019, RF-045, CA-02, CA-07): resolves a patient's clinical record,
 * checks that an encounter belongs to it and is still open, and writes audit events. Audit details carry ids and
 * entry kinds only, never clinical text. Every clinical service goes through here, so a record, encounter or entry
 * can never be reached through a different patient's id (IDOR).
 */
@Service
public class ClinicalGateway {

	public record RecordRef(UUID id, UUID patientId, boolean patientActive) {
	}

	public record EncounterRef(UUID id, UUID recordId, UUID professionalId, String status, int version) {
		public boolean open() {
			return "OPEN".equals(status);
		}
	}

	private final JdbcClient jdbc;
	private final AuditService audit;

	ClinicalGateway(JdbcClient jdbc, AuditService audit) {
		this.jdbc = jdbc;
		this.audit = audit;
	}

	/** The record of {@code patientId}; 404 when the patient does not exist or its record is not open yet. */
	public RecordRef requireRecord(UUID patientId) {
		return jdbc.sql("""
				SELECT r.id, r.patient_id, (p.status = 'ACTIVE') AS patient_active
				FROM clinical_record r JOIN patient p ON p.id = r.patient_id WHERE r.patient_id = :patientId""")
				.param("patientId", patientId)
				.query((rs, n) -> new RecordRef(rs.getObject("id", UUID.class), rs.getObject("patient_id", UUID.class),
						rs.getBoolean("patient_active")))
				.optional()
				.orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "La historia clínica no está abierta."));
	}

	/** Like {@link #requireRecord} but for writing: an inactive patient's record is read-only (409). */
	public RecordRef requireWritableRecord(UUID patientId) {
		RecordRef ref = requireRecord(patientId);
		if (!ref.patientActive()) {
			throw new ApiException(HttpStatus.CONFLICT,
					"El paciente está inactivo: su historia clínica es de solo consulta.");
		}
		return ref;
	}

	/** An encounter of this record (404 otherwise, even if it exists under another record). */
	public EncounterRef requireEncounter(UUID recordId, UUID encounterId) {
		return jdbc.sql("""
				SELECT id, record_id, professional_id, status, version FROM clinical_encounter
				WHERE id = :id AND record_id = :recordId""")
				.param("id", encounterId).param("recordId", recordId)
				.query((rs, n) -> new EncounterRef(rs.getObject("id", UUID.class), rs.getObject("record_id", UUID.class),
						rs.getObject("professional_id", UUID.class), rs.getString("status"), rs.getInt("version")))
				.optional()
				.orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "La atención no existe."));
	}

	/** An OPEN encounter of this record that {@code actor} authored; entries can only be added to it (CA-07). */
	public EncounterRef requireOpenEncounter(UUID recordId, UUID encounterId, SonrisaUserDetails actor) {
		EncounterRef encounter = requireEncounter(recordId, encounterId);
		if (!encounter.open()) {
			throw new ApiException(HttpStatus.CONFLICT,
					"La atención ya está cerrada: usa una adenda para aclarar o corregir.");
		}
		if (!encounter.professionalId().equals(actor.id())) {
			throw new ApiException(HttpStatus.FORBIDDEN, "Solo el profesional de la atención puede registrar en ella.");
		}
		return encounter;
	}

	/** Audits a clinical action. {@code details} must hold ids/kinds only. */
	public void audit(AuditEventType type, SonrisaUserDetails actor, UUID patientId, Map<String, String> details) {
		Map<String, String> all = new java.util.LinkedHashMap<>(details);
		all.put("patientId", patientId.toString());
		audit.record(type, AuditOutcome.SUCCESS, actor.id(), actor.username(), null, all);
	}
}
