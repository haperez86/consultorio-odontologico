package com.sonrisa.patient.application;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.sonrisa.audit.application.AuditService;
import com.sonrisa.audit.domain.AuditEventType;
import com.sonrisa.audit.domain.AuditOutcome;
import com.sonrisa.identity.domain.SonrisaUserDetails;
import com.sonrisa.patient.domain.Representative;
import com.sonrisa.patient.persistence.PatientRepository;
import com.sonrisa.patient.persistence.RepresentativeRepository;
import com.sonrisa.shared.web.ApiException;

/** Representatives and guardians of a patient (RF-008). Audits ids and field names only. */
@Service
public class RepresentativeService {

	private final RepresentativeRepository representatives;
	private final PatientRepository patients;
	private final PatientService patientService;
	private final AuditService audit;

	RepresentativeService(RepresentativeRepository representatives, PatientRepository patients,
			PatientService patientService, AuditService audit) {
		this.representatives = representatives;
		this.patients = patients;
		this.patientService = patientService;
		this.audit = audit;
	}

	@Transactional(readOnly = true)
	public List<Representative> list(UUID patientId) {
		requirePatient(patientId);
		return representatives.findByPatient(patientId);
	}

	@Transactional
	public Representative create(SonrisaUserDetails actor, UUID patientId, Representative requested) {
		requirePatient(patientId);
		LocalDate validFrom = requested.validFrom() == null ? patientService.today() : requested.validFrom();
		Representative created = new Representative(UUID.randomUUID(), patientId, requested.fullName(),
				requested.documentType(), requested.documentNumber(), requested.relationship(), requested.phone(),
				requested.email(), requested.address(), validFrom, requested.validUntil(), true);
		validate(created);
		representatives.insert(created);
		auditChange(actor, patientId, created.id(), "created", null);
		return find(patientId, created.id());
	}

	@Transactional
	public Representative update(SonrisaUserDetails actor, UUID patientId, UUID id, Representative requested) {
		requirePatient(patientId);
		Representative before = find(patientId, id);
		LocalDate validFrom = requested.validFrom() == null ? before.validFrom() : requested.validFrom();
		Representative updated = new Representative(id, patientId, requested.fullName(), requested.documentType(),
				requested.documentNumber(), requested.relationship(), requested.phone(), requested.email(),
				requested.address(), validFrom, requested.validUntil(), before.active());
		validate(updated);
		representatives.update(updated);
		List<String> changed = new ArrayList<>();
		compare(changed, "fullName", before.fullName(), updated.fullName());
		compare(changed, "documentType", before.documentType(), updated.documentType());
		compare(changed, "documentNumber", before.documentNumber(), updated.documentNumber());
		compare(changed, "relationship", before.relationship(), updated.relationship());
		compare(changed, "phone", before.phone(), updated.phone());
		compare(changed, "email", before.email(), updated.email());
		compare(changed, "address", before.address(), updated.address());
		compare(changed, "validFrom", before.validFrom(), updated.validFrom());
		compare(changed, "validUntil", before.validUntil(), updated.validUntil());
		if (!changed.isEmpty()) {
			auditChange(actor, patientId, id, "updated", changed);
		}
		return find(patientId, id);
	}

	@Transactional
	public Representative setActive(SonrisaUserDetails actor, UUID patientId, UUID id, boolean active) {
		requirePatient(patientId);
		Representative before = find(patientId, id);
		if (before.active() != active) {
			representatives.setActive(patientId, id, active);
			auditChange(actor, patientId, id, active ? "activated" : "deactivated", null);
		}
		return find(patientId, id);
	}

	private void requirePatient(UUID patientId) {
		if (patients.find(patientId, patientService.today()).isEmpty()) {
			throw new ApiException(HttpStatus.NOT_FOUND, "El paciente no existe.");
		}
	}

	private Representative find(UUID patientId, UUID id) {
		return representatives.find(patientId, id)
				.orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "El representante no existe."));
	}

	private void validate(Representative r) {
		if (!patients.documentTypeActive(r.documentType())) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "El tipo de documento no es válido.");
		}
		if (r.phone() == null && r.email() == null) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "Indique al menos un teléfono o un correo electrónico.");
		}
		if (r.validUntil() != null && r.validUntil().isBefore(r.validFrom())) {
			throw new ApiException(HttpStatus.BAD_REQUEST,
					"La vigencia final no puede ser anterior a la vigencia inicial.");
		}
	}

	private void auditChange(SonrisaUserDetails actor, UUID patientId, UUID representativeId, String action,
			List<String> changed) {
		Map<String, Object> details = new LinkedHashMap<>();
		details.put("patientId", patientId.toString());
		details.put("representativeId", representativeId.toString());
		details.put("action", action);
		if (changed != null) {
			details.put("changedFields", changed);
		}
		audit.record(AuditEventType.REPRESENTATIVE_CHANGED, AuditOutcome.SUCCESS, actor.id(), actor.username(), null,
				details);
	}

	private static void compare(List<String> changed, String field, Object before, Object after) {
		if (!Objects.equals(before, after)) {
			changed.add(field);
		}
	}
}
