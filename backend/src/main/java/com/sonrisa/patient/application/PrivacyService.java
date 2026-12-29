package com.sonrisa.patient.application;

import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.sonrisa.audit.application.AuditService;
import com.sonrisa.audit.domain.AuditEventType;
import com.sonrisa.audit.domain.AuditOutcome;
import com.sonrisa.identity.domain.SonrisaUserDetails;
import com.sonrisa.patient.domain.CommunicationPreference;
import com.sonrisa.patient.domain.PrivacyConsent;
import com.sonrisa.patient.domain.Representative;
import com.sonrisa.patient.persistence.PatientRepository;
import com.sonrisa.patient.persistence.PrivacyRepository;
import com.sonrisa.patient.persistence.RepresentativeRepository;
import com.sonrisa.shared.web.ApiException;

/**
 * Data-protection consents (RF-009) and communication preferences (RF-010). Both are append-only histories: a
 * change is a new record. Only the policy version is stored, never its text. Never reused for procedure consents.
 */
@Service
public class PrivacyService {

	public static final List<String> PREFERENCE_CHANNELS = List.of("WHATSAPP", "PHONE", "EMAIL");

	public record ConsentHistory(Optional<PrivacyConsent> current, List<PrivacyConsent> history) {
	}

	public record PreferenceHistory(Map<String, Optional<CommunicationPreference>> current,
			List<CommunicationPreference> history) {
	}

	/** Validated input of a consent record. */
	public record ConsentCommand(String decision, String policyVersion, String channel, String givenBy,
			UUID representativeId, Instant grantedAt, String evidenceNote) {
	}

	private final PrivacyRepository privacy;
	private final PatientRepository patients;
	private final RepresentativeRepository representatives;
	private final PatientService patientService;
	private final AuditService audit;
	private final Clock clock;

	PrivacyService(PrivacyRepository privacy, PatientRepository patients, RepresentativeRepository representatives,
			PatientService patientService, AuditService audit, Clock clock) {
		this.privacy = privacy;
		this.patients = patients;
		this.representatives = representatives;
		this.patientService = patientService;
		this.audit = audit;
		this.clock = clock;
	}

	@Transactional(readOnly = true)
	public ConsentHistory consents(UUID patientId) {
		requirePatient(patientId);
		List<PrivacyConsent> history = privacy.consents(patientId);
		return new ConsentHistory(history.isEmpty() ? Optional.empty() : Optional.of(history.get(0)), history);
	}

	@Transactional
	public PrivacyConsent recordConsent(SonrisaUserDetails actor, UUID patientId, ConsentCommand command) {
		requirePatient(patientId);
		Instant now = clock.instant();
		Instant grantedAt = command.grantedAt() == null ? now : command.grantedAt();
		if (grantedAt.isAfter(now)) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "La fecha del consentimiento no puede ser futura.");
		}
		if ("REPRESENTATIVE".equals(command.givenBy())) {
			if (command.representativeId() == null) {
				throw new ApiException(HttpStatus.BAD_REQUEST, "Indique el representante que otorga el consentimiento.");
			}
			Optional<Representative> representative = representatives.find(patientId, command.representativeId());
			if (representative.isEmpty() || !representative.get().active()) {
				throw new ApiException(HttpStatus.BAD_REQUEST,
						"El representante no existe para este paciente o está inactivo.");
			}
		}
		else if (command.representativeId() != null) {
			throw new ApiException(HttpStatus.BAD_REQUEST,
					"No indique un representante cuando el consentimiento lo otorga el paciente.");
		}
		UUID id = UUID.randomUUID();
		privacy.insertConsent(new PrivacyConsent(id, patientId, command.decision(), command.policyVersion(),
				command.channel(), command.givenBy(), command.representativeId(), grantedAt,
				command.evidenceNote(), null, null), actor.id());
		Map<String, Object> details = new LinkedHashMap<>();
		details.put("patientId", patientId.toString());
		details.put("consentId", id.toString());
		details.put("decision", command.decision());
		audit.record(AuditEventType.PRIVACY_CONSENT_RECORDED, AuditOutcome.SUCCESS, actor.id(), actor.username(), null,
				details);
		return privacy.findConsent(id).orElseThrow();
	}

	@Transactional(readOnly = true)
	public PreferenceHistory preferences(UUID patientId) {
		requirePatient(patientId);
		List<CommunicationPreference> history = privacy.preferences(patientId);
		Map<String, Optional<CommunicationPreference>> current = new LinkedHashMap<>();
		for (String channel : PREFERENCE_CHANNELS) {
			current.put(channel, history.stream().filter(p -> p.channel().equals(channel)).findFirst());
		}
		return new PreferenceHistory(current, history);
	}

	@Transactional
	public CommunicationPreference recordPreference(SonrisaUserDetails actor, UUID patientId, String channel,
			String status, String source, String note) {
		requirePatient(patientId);
		UUID id = UUID.randomUUID();
		privacy.insertPreference(id, patientId, channel, status, source, note, actor.id());
		Map<String, Object> details = new LinkedHashMap<>();
		details.put("patientId", patientId.toString());
		details.put("preferenceId", id.toString());
		details.put("channel", channel);
		details.put("status", status);
		audit.record(AuditEventType.COMMUNICATION_PREFERENCE_RECORDED, AuditOutcome.SUCCESS, actor.id(),
				actor.username(), null, details);
		return privacy.findPreference(id).orElseThrow();
	}

	/**
	 * Withdrawal requested by the patient themselves through WhatsApp (BAJA/STOP): there is no application user. Idempotent: it
	 * does nothing when the channel is already OPT_OUT. Returns whether a new row was recorded.
	 */
	@Transactional
	public boolean recordOptOutFromPatient(UUID patientId, String channel, String source, String note) {
		requirePatient(patientId);
		if (privacy.latestPreference(patientId, channel).filter(p -> "OPT_OUT".equals(p.status())).isPresent()) {
			return false;
		}
		UUID id = UUID.randomUUID();
		privacy.insertPreference(id, patientId, channel, "OPT_OUT", source, note, null);
		Map<String, Object> details = new LinkedHashMap<>();
		details.put("patientId", patientId.toString());
		details.put("preferenceId", id.toString());
		details.put("channel", channel);
		details.put("status", "OPT_OUT");
		details.put("source", source);
		audit.record(AuditEventType.COMMUNICATION_PREFERENCE_RECORDED, AuditOutcome.SUCCESS, null, null, null, details);
		return true;
	}

	private void requirePatient(UUID patientId) {
		if (patients.find(patientId, patientService.today()).isEmpty()) {
			throw new ApiException(HttpStatus.NOT_FOUND, "El paciente no existe.");
		}
	}
}
