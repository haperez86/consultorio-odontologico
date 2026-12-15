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
import com.sonrisa.clinical.core.domain.ClinicalCommands.AllergyInput;
import com.sonrisa.clinical.core.domain.ClinicalCommands.AnamnesisInput;
import com.sonrisa.clinical.core.domain.ClinicalCommands.MedicationInput;
import com.sonrisa.clinical.core.domain.ClinicalViews.Alerts;
import com.sonrisa.clinical.core.domain.ClinicalViews.Allergy;
import com.sonrisa.clinical.core.domain.ClinicalViews.Anamnesis;
import com.sonrisa.clinical.core.domain.ClinicalViews.AnamnesisHistory;
import com.sonrisa.clinical.core.domain.ClinicalViews.ClinicalSummary;
import com.sonrisa.clinical.core.domain.ClinicalViews.Medication;
import com.sonrisa.clinical.core.persistence.ClinicalRecordRepository;
import com.sonrisa.clinical.core.persistence.ClinicalRecordRepository.RecordRow;
import com.sonrisa.clinical.core.persistence.EncounterRepository;
import com.sonrisa.identity.domain.SonrisaUserDetails;
import com.sonrisa.shared.web.ApiException;

/** Clinical record, anamnesis, allergies and medications (RF-019..RF-022). Audits ids and kinds only. */
@Service
public class ClinicalRecordService {

	private final ClinicalRecordRepository records;
	private final EncounterRepository encounters;
	private final ClinicalGateway gateway;

	ClinicalRecordService(ClinicalRecordRepository records, EncounterRepository encounters, ClinicalGateway gateway) {
		this.records = records;
		this.encounters = encounters;
		this.gateway = gateway;
	}

	public record OpenResult(ClinicalSummary summary, boolean created) {
	}

	/** Summary of the record, or {@code opened=false} when it does not exist yet. Audited, so not read-only. */
	@Transactional
	public ClinicalSummary summary(SonrisaUserDetails actor, UUID patientId) {
		records.patientStatus(patientId).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "El paciente no existe."));
		RecordRow row = records.findRecord(patientId).orElse(null);
		if (row == null) {
			return new ClinicalSummary(false, null, null, null, null, null, null, null, null, null);
		}
		gateway.audit(AuditEventType.CLINICAL_RECORD_VIEWED, actor, patientId,
				Map.of("kind", "RECORD", "recordId", row.id().toString()));
		return buildSummary(row);
	}

	@Transactional
	public OpenResult open(SonrisaUserDetails actor, UUID patientId) {
		String status = records.patientStatus(patientId)
				.orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "El paciente no existe."));
		RecordRow existing = records.findRecord(patientId).orElse(null);
		if (existing != null) {
			return new OpenResult(buildSummary(existing), false);
		}
		if (!"ACTIVE".equals(status)) {
			throw new ApiException(HttpStatus.CONFLICT, "El paciente está inactivo: su historia clínica es de solo consulta.");
		}
		UUID id = UUID.randomUUID();
		boolean created = records.insertRecord(id, patientId, actor.id());
		RecordRow row = records.findRecord(patientId).orElseThrow();
		if (created) {
			gateway.audit(AuditEventType.CLINICAL_RECORD_OPENED, actor, patientId, Map.of("recordId", id.toString()));
		}
		return new OpenResult(buildSummary(row), created);
	}

	private ClinicalSummary buildSummary(RecordRow row) {
		UUID recordId = row.id();
		List<Allergy> allergies = records.allergies(recordId, true);
		List<Medication> medications = records.medications(recordId, true);
		Anamnesis current = records.currentAnamnesis(recordId).orElse(null);
		return new ClinicalSummary(true, recordId, row.openedAt(),
				new Alerts(allergies, medications, current == null ? List.of() : current.conditions()),
				current == null ? null : current.version(), encounters.findOpen(recordId).orElse(null),
				encounters.lastStartedAt(recordId).orElse(null), records.counts(recordId), row.number(), row.numberSource());
	}

	private static final java.util.regex.Pattern PHYSICAL_NUMBER = java.util.regex.Pattern.compile("^[A-Za-z0-9][A-Za-z0-9./_-]{0,29}$");
	private static final java.util.regex.Pattern RESERVED_NUMBER = java.util.regex.Pattern.compile("^HC-[0-9]+$",
			java.util.regex.Pattern.CASE_INSENSITIVE);

	/**
	 * The one-time assignment of the clinical record number: the next automatic one (SEQUENCE) or the existing physical one
	 * (PHYSICAL). It is permanent: nothing in the application changes it afterwards. The database writes its audit event in
	 * the same statement. Existing records are never numbered automatically.
	 */
	@Transactional
	public ClinicalSummary assignNumber(SonrisaUserDetails actor, UUID patientId, String mode, String physicalNumber, boolean confirmed) {
		if (!confirmed) {
			throw new ApiException(HttpStatus.BAD_REQUEST,
					"Confirme la asignación: el número de historia clínica es permanente y no se puede modificar después.");
		}
		String source = "PHYSICAL".equals(mode) ? "PHYSICAL" : "SEQUENCE".equals(mode) ? "SEQUENCE" : null;
		if (source == null) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "Indique si el número es automático o el de la historia física.");
		}
		RecordRef ref = gateway.requireWritableRecord(patientId);
		RecordRow row = records.findRecord(patientId).orElseThrow();
		if (row.number() != null) {
			throw new ApiException(HttpStatus.CONFLICT, "La historia clínica ya tiene su número asignado y no se puede modificar.");
		}
		String number;
		if ("PHYSICAL".equals(source)) {
			number = physicalNumber == null ? "" : physicalNumber;
			if (!PHYSICAL_NUMBER.matcher(number).matches() || RESERVED_NUMBER.matcher(number).matches()) {
				throw new ApiException(HttpStatus.BAD_REQUEST,
						"El número de la historia física debe tener hasta 30 caracteres (letras, números, punto, guion, guion bajo o barra), "
								+ "sin espacios, y no puede tener la forma HC-000000, reservada para la numeración automática.");
			}
		}
		else {
			number = records.nextSequenceNumber();
		}
		try {
			if (!records.assignNumber(ref.id(), number, source, actor.id())) {
				throw new ApiException(HttpStatus.CONFLICT, "La historia clínica ya tiene su número asignado y no se puede modificar.");
			}
		}
		catch (DuplicateKeyException e) {
			throw new ApiException(HttpStatus.CONFLICT, "Ese número ya pertenece a otra historia clínica.");
		}
		return buildSummary(records.findRecord(patientId).orElseThrow());
	}

	// ---- anamnesis ----

	@Transactional
	public AnamnesisHistory anamnesis(SonrisaUserDetails actor, UUID patientId) {
		RecordRef ref = gateway.requireRecord(patientId);
		List<Anamnesis> history = records.anamnesisHistory(ref.id());
		gateway.audit(AuditEventType.CLINICAL_RECORD_VIEWED, actor, patientId,
				Map.of("kind", "ANAMNESIS", "recordId", ref.id().toString()));
		return new AnamnesisHistory(history.isEmpty() ? null : history.get(0), history);
	}

	@Transactional
	public Anamnesis saveAnamnesis(SonrisaUserDetails actor, UUID patientId, AnamnesisInput requested) {
		RecordRef ref = gateway.requireWritableRecord(patientId);
		AnamnesisInput in = new AnamnesisInput(Texts.clean(requested.chiefComplaint()),
				Texts.clean(requested.currentIllness()), Texts.clean(requested.medicalHistory()),
				Texts.clean(requested.surgicalHistory()), Texts.clean(requested.familyHistory()),
				Texts.clean(requested.dentalHistory()), Texts.clean(requested.habits()),
				Texts.clean(requested.occupation()),
				requested.conditions() == null ? List.of()
						: requested.conditions().stream().map(Texts::clean).filter(java.util.Objects::nonNull).toList(),
				requested.pregnancyWeeks(), requested.encounterId());
		boolean empty = in.chiefComplaint() == null && in.currentIllness() == null && in.medicalHistory() == null
				&& in.surgicalHistory() == null && in.familyHistory() == null && in.dentalHistory() == null
				&& in.habits() == null && in.occupation() == null && in.conditions().isEmpty()
				&& in.pregnancyWeeks() == null;
		if (empty) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "Completa al menos un campo de la anamnesis.");
		}
		if (in.encounterId() != null) {
			gateway.requireOpenEncounter(ref.id(), in.encounterId(), actor);
		}
		UUID id = UUID.randomUUID();
		try {
			records.insertAnamnesis(id, ref.id(), in, actor.id());
		}
		catch (DuplicateKeyException e) {
			throw Texts.stale();
		}
		gateway.audit(AuditEventType.CLINICAL_ENTRY_CREATED, actor, patientId, Texts.entry("ANAMNESIS", id));
		return records.anamnesis(ref.id(), id);
	}

	// ---- allergies ----

	@Transactional(readOnly = true)
	public List<Allergy> allergies(UUID patientId, Boolean active) {
		return records.allergies(gateway.requireRecord(patientId).id(), active);
	}

	@Transactional
	public Allergy addAllergy(SonrisaUserDetails actor, UUID patientId, AllergyInput requested) {
		RecordRef ref = gateway.requireWritableRecord(patientId);
		UUID id = UUID.randomUUID();
		records.insertAllergy(id, ref.id(),
				new AllergyInput(Texts.clean(requested.substance()), Texts.clean(requested.reaction()),
						Texts.clean(requested.notes())),
				actor.id());
		gateway.audit(AuditEventType.CLINICAL_ENTRY_CREATED, actor, patientId, Texts.entry("ALLERGY", id));
		return records.allergy(ref.id(), id);
	}

	@Transactional
	public Allergy endAllergy(SonrisaUserDetails actor, UUID patientId, UUID id, String reason) {
		RecordRef ref = gateway.requireWritableRecord(patientId);
		if (records.allergy(ref.id(), id) == null) {
			throw new ApiException(HttpStatus.NOT_FOUND, "La alergia no existe.");
		}
		if (!records.endAllergy(ref.id(), id, actor.id(), Texts.clean(reason))) {
			throw new ApiException(HttpStatus.CONFLICT, "La alergia ya fue finalizada.");
		}
		gateway.audit(AuditEventType.CLINICAL_ENTRY_CREATED, actor, patientId,
				Map.of("kind", "ALLERGY", "id", id.toString(), "action", "ended"));
		return records.allergy(ref.id(), id);
	}

	// ---- medications ----

	@Transactional(readOnly = true)
	public List<Medication> medications(UUID patientId, Boolean active) {
		return records.medications(gateway.requireRecord(patientId).id(), active);
	}

	@Transactional
	public Medication addMedication(SonrisaUserDetails actor, UUID patientId, MedicationInput requested) {
		RecordRef ref = gateway.requireWritableRecord(patientId);
		UUID id = UUID.randomUUID();
		records.insertMedication(id, ref.id(),
				new MedicationInput(Texts.clean(requested.name()), Texts.clean(requested.dose()),
						Texts.clean(requested.notes())),
				actor.id());
		gateway.audit(AuditEventType.CLINICAL_ENTRY_CREATED, actor, patientId, Texts.entry("MEDICATION", id));
		return records.medication(ref.id(), id);
	}

	@Transactional
	public Medication endMedication(SonrisaUserDetails actor, UUID patientId, UUID id, String reason) {
		RecordRef ref = gateway.requireWritableRecord(patientId);
		if (records.medication(ref.id(), id) == null) {
			throw new ApiException(HttpStatus.NOT_FOUND, "El medicamento no existe.");
		}
		if (!records.endMedication(ref.id(), id, actor.id(), Texts.clean(reason))) {
			throw new ApiException(HttpStatus.CONFLICT, "El medicamento ya fue finalizado.");
		}
		gateway.audit(AuditEventType.CLINICAL_ENTRY_CREATED, actor, patientId,
				Map.of("kind", "MEDICATION", "id", id.toString(), "action", "ended"));
		return records.medication(ref.id(), id);
	}
}
