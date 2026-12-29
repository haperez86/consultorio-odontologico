package com.sonrisa.patient.application;

import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.sonrisa.audit.application.AuditService;
import com.sonrisa.audit.domain.AuditEventType;
import com.sonrisa.audit.domain.AuditOutcome;
import com.sonrisa.clinic.application.ClinicService;
import com.sonrisa.identity.domain.SonrisaUserDetails;
import com.sonrisa.patient.domain.Patient;
import com.sonrisa.patient.domain.PatientData;
import com.sonrisa.patient.domain.PrivacyConsent;
import com.sonrisa.patient.domain.TextNormalizer;
import com.sonrisa.patient.persistence.PatientRepository;
import com.sonrisa.patient.persistence.PatientRepository.DocumentType;
import com.sonrisa.patient.persistence.PrivacyRepository;
import com.sonrisa.shared.web.ApiException;

/**
 * Patient administration (RF-006, RF-007) and the public API other modules use: {@link #briefs},
 * {@link #requireActive}, {@link #communicationAllowed} and {@link #countMinorsWithoutRepresentative}.
 * Audit details carry ids and field names only, never personal data.
 */
@Service
public class PatientService {

	public static final String DUPLICATE_DOCUMENT = "Ya existe un paciente con ese documento. "
			+ "Registre una justificación para crear una excepción.";
	private static final int MIN_JUSTIFICATION = 10;
	private static final int MAX_TOKENS = 8;

	public enum StatusFilter { ACTIVE, INACTIVE, ALL }

	public enum MatchReason { DOCUMENT, NAME_BIRTHDATE }

	public record DuplicateMatch(Patient patient, MatchReason reason) {
	}

	public record PageResult(List<Patient> items, long total) {
	}

	private final PatientRepository patients;
	private final PrivacyRepository privacy;
	private final AuditService audit;
	private final ClinicService clinic;
	private final Clock clock;

	PatientService(PatientRepository patients, PrivacyRepository privacy, AuditService audit, ClinicService clinic,
			Clock clock) {
		this.patients = patients;
		this.privacy = privacy;
		this.audit = audit;
		this.clinic = clinic;
		this.clock = clock;
	}

	/** Today's date in the clinic time zone. */
	@Transactional(readOnly = true)
	public LocalDate today() {
		return LocalDate.now(clock.withZone(clinic.zone()));
	}

	@Transactional(readOnly = true)
	public List<DocumentType> documentTypes() {
		return patients.documentTypes();
	}

	@Transactional(readOnly = true)
	public PageResult search(String q, StatusFilter status, int page, int size) {
		List<String> tokens = new ArrayList<>();
		for (String token : TextNormalizer.plain(q).split(" ")) {
			if (!token.isEmpty() && tokens.size() < MAX_TOKENS) {
				tokens.add(token);
			}
		}
		String dbStatus = status == StatusFilter.ALL ? null : status.name();
		LocalDate today = today();
		return new PageResult(patients.search(tokens, dbStatus, size, (long) page * size, today),
				patients.count(tokens, dbStatus));
	}

	@Transactional(readOnly = true)
	public List<DuplicateMatch> duplicates(String documentType, String documentNumber, String firstName,
			String lastName, LocalDate birthDate) {
		LocalDate today = today();
		Map<UUID, DuplicateMatch> matches = new LinkedHashMap<>();
		if (documentType != null && documentNumber != null) {
			String norm = TextNormalizer.documentNumber(documentNumber);
			if (!norm.isEmpty()) {
				patients.findByDocument(documentType.strip(), norm, today)
						.forEach(p -> matches.put(p.id(), new DuplicateMatch(p, MatchReason.DOCUMENT)));
			}
		}
		if (firstName != null && lastName != null && birthDate != null
				&& !TextNormalizer.plain(firstName).isEmpty() && !TextNormalizer.plain(lastName).isEmpty()) {
			patients.findByNameAndBirthDate(TextNormalizer.nameKey(firstName, lastName), birthDate, today)
					.forEach(p -> matches.putIfAbsent(p.id(), new DuplicateMatch(p, MatchReason.NAME_BIRTHDATE)));
		}
		return List.copyOf(matches.values());
	}

	/** Loads a patient and audits the access (PATIENT_VIEWED); therefore not read-only. */
	@Transactional
	public Patient view(SonrisaUserDetails actor, UUID id) {
		Patient patient = find(id);
		audit.record(AuditEventType.PATIENT_VIEWED, AuditOutcome.SUCCESS, actor.id(), actor.username(), null,
				Map.of("patientId", id.toString()));
		return patient;
	}

	@Transactional
	public Patient create(SonrisaUserDetails actor, PatientData data) {
		validate(data);
		String norm = TextNormalizer.documentNumber(data.documentNumber());
		boolean duplicate = patients.documentExists(data.documentType(), norm, null);
		String justification = justification(data.duplicateJustification());
		if (duplicate && justification == null) {
			throw new ApiException(HttpStatus.CONFLICT, DUPLICATE_DOCUMENT);
		}
		UUID id = UUID.randomUUID();
		try {
			// The exception is only stored when a duplicate really exists, so the unique index keeps protecting
			// every patient that is not an acknowledged exception.
			patients.insert(id, data, duplicate ? justification : null, actor.id());
		}
		catch (DuplicateKeyException ex) {
			throw new ApiException(HttpStatus.CONFLICT, DUPLICATE_DOCUMENT);
		}
		Map<String, Object> details = new LinkedHashMap<>();
		details.put("patientId", id.toString());
		details.put("duplicateException", duplicate);
		audit.record(AuditEventType.PATIENT_CREATED, AuditOutcome.SUCCESS, actor.id(), actor.username(), null, details);
		return find(id);
	}

	@Transactional
	public Patient update(SonrisaUserDetails actor, UUID id, PatientData data) {
		Patient before = find(id);
		validate(data);
		String norm = TextNormalizer.documentNumber(data.documentNumber());
		boolean documentChanged = !before.documentType().equals(data.documentType())
				|| !TextNormalizer.documentNumber(before.documentNumber()).equals(norm);
		boolean duplicate = patients.documentExists(data.documentType(), norm, id);
		String justification = null;
		if (duplicate) {
			justification = justification(data.duplicateJustification());
			if (justification == null && !documentChanged) {
				justification = before.duplicateJustification();
			}
			if (justification == null) {
				throw new ApiException(HttpStatus.CONFLICT, DUPLICATE_DOCUMENT);
			}
		}
		try {
			patients.update(id, data, justification);
		}
		catch (DuplicateKeyException ex) {
			throw new ApiException(HttpStatus.CONFLICT, DUPLICATE_DOCUMENT);
		}
		List<String> changed = new ArrayList<>();
		compare(changed, "documentType", before.documentType(), data.documentType());
		compare(changed, "documentNumber", before.documentNumber(), data.documentNumber());
		compare(changed, "firstName", before.firstName(), data.firstName());
		compare(changed, "lastName", before.lastName(), data.lastName());
		compare(changed, "birthDate", before.birthDate(), data.birthDate());
		compare(changed, "sex", before.sex(), data.sex());
		compare(changed, "phone", before.phone(), data.phone());
		compare(changed, "secondaryPhone", before.secondaryPhone(), data.secondaryPhone());
		compare(changed, "email", before.email(), data.email());
		compare(changed, "address", before.address(), data.address());
		compare(changed, "city", before.city(), data.city());
		compare(changed, "duplicateJustification", before.duplicateJustification(), justification);
		if (!changed.isEmpty()) {
			Map<String, Object> details = new LinkedHashMap<>();
			details.put("patientId", id.toString());
			details.put("changedFields", changed);
			audit.record(AuditEventType.PATIENT_UPDATED, AuditOutcome.SUCCESS, actor.id(), actor.username(), null,
					details);
		}
		return find(id);
	}

	@Transactional
	public Patient deactivate(SonrisaUserDetails actor, UUID id, String reason) {
		Patient before = find(id);
		if (!before.active()) {
			throw new ApiException(HttpStatus.CONFLICT, "El paciente ya está inactivo.");
		}
		patients.deactivate(id, reason);
		audit.record(AuditEventType.PATIENT_DEACTIVATED, AuditOutcome.SUCCESS, actor.id(), actor.username(), null,
				Map.of("patientId", id.toString()));
		return find(id);
	}

	@Transactional
	public Patient reactivate(SonrisaUserDetails actor, UUID id) {
		Patient before = find(id);
		if (before.active()) {
			throw new ApiException(HttpStatus.CONFLICT, "El paciente ya está activo.");
		}
		patients.reactivate(id);
		audit.record(AuditEventType.PATIENT_REACTIVATED, AuditOutcome.SUCCESS, actor.id(), actor.username(), null,
				Map.of("patientId", id.toString()));
		return find(id);
	}

	// ---- Public API for other modules -------------------------------------------------------------

	/** Names and status by id (unknown ids are absent from the map). */
	@Transactional(readOnly = true)
	public Map<UUID, PatientBrief> briefs(Collection<UUID> ids) {
		return patients.findByIds(ids, today()).stream()
				.map(p -> new PatientBrief(p.id(), p.firstName(), p.lastName(), p.active()))
				.collect(Collectors.toMap(PatientBrief::id, Function.identity()));
	}

	/**
	 * The phone to reach the patient by WhatsApp, for the messaging dispatcher only. Read at send time so a corrected
	 * number is always used; it is neither audited nor persisted by the caller.
	 */
	@Transactional(readOnly = true)
	public Optional<String> contactPhone(UUID patientId) {
		String phone = find(patientId).phone();
		return phone == null || phone.isBlank() ? Optional.empty() : Optional.of(phone);
	}

	/** Patients reachable at this number (matched on its last ten digits). Used to attribute an inbound WhatsApp reply. */
	@Transactional(readOnly = true)
	public List<UUID> idsByPhone(String phoneDigits) {
		String digits = phoneDigits == null ? "" : phoneDigits.replaceAll("\\D", "");
		if (digits.length() < 7) {
			return List.of();
		}
		return patients.idsByPhoneSuffix(digits.length() > 10 ? digits.substring(digits.length() - 10) : digits);
	}

	/** The patient, 404 if it does not exist or 409 if it is inactive. */
	@Transactional(readOnly = true)
	public PatientBrief requireActive(UUID id) {
		Patient patient = find(id);
		if (!patient.active()) {
			throw new ApiException(HttpStatus.CONFLICT, "El paciente está inactivo.");
		}
		return new PatientBrief(patient.id(), patient.firstName(), patient.lastName(), true);
	}

	/**
	 * Whether a message through {@code channel} (WHATSAPP, PHONE or EMAIL) is allowed: the patient is active, has a
	 * phone (WHATSAPP), the latest preference of the channel is OPT_IN and the latest data consent, if any, is not
	 * REJECTED or REVOKED.
	 */
	@Transactional(readOnly = true)
	public CommunicationCheck communicationAllowed(UUID patientId, String channel) {
		if (!List.of("WHATSAPP", "PHONE", "EMAIL").contains(channel)) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "El canal de comunicación no es válido.");
		}
		Patient patient = find(patientId);
		if (!patient.active()) {
			return CommunicationCheck.blocked("INACTIVE");
		}
		if (privacy.latestConsent(patientId).filter(PrivacyConsent::withdrawn).isPresent()) {
			return CommunicationCheck.blocked("CONSENT_WITHDRAWN");
		}
		if ("WHATSAPP".equals(channel) && (patient.phone() == null || patient.phone().isBlank())) {
			return CommunicationCheck.blocked("NO_PHONE");
		}
		boolean optIn = privacy.latestPreference(patientId, channel)
				.filter(p -> "OPT_IN".equals(p.status())).isPresent();
		return optIn ? CommunicationCheck.ok() : CommunicationCheck.blocked("NO_OPT_IN");
	}

	/** Active patients under the age of majority without a representative in force. */
	@Transactional(readOnly = true)
	public long countMinorsWithoutRepresentative() {
		return patients.countMinorsWithoutRepresentative(today());
	}

	// ---- Internals --------------------------------------------------------------------------------

	private Patient find(UUID id) {
		return patients.find(id, today())
				.orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "El paciente no existe."));
	}

	private void validate(PatientData data) {
		if (!patients.documentTypeActive(data.documentType())) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "El tipo de documento no es válido.");
		}
		String norm = TextNormalizer.documentNumber(data.documentNumber());
		if (norm.isEmpty() || norm.length() > 30) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "El número de documento no es válido.");
		}
		LocalDate today = today();
		if (data.birthDate().isAfter(today)) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "La fecha de nacimiento no puede ser futura.");
		}
		if (Patient.ageOf(data.birthDate(), today) > Patient.MAX_AGE) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "La fecha de nacimiento no es válida.");
		}
		if (data.phone() == null && data.email() == null) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "Indique al menos un teléfono o un correo electrónico.");
		}
	}

	private static String justification(String value) {
		if (value == null) {
			return null;
		}
		if (value.length() < MIN_JUSTIFICATION) {
			throw new ApiException(HttpStatus.BAD_REQUEST,
					"La justificación debe tener al menos " + MIN_JUSTIFICATION + " caracteres.");
		}
		return value;
	}

	private static void compare(List<String> changed, String field, Object before, Object after) {
		if (!Objects.equals(before, after)) {
			changed.add(field);
		}
	}
}
