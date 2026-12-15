package com.sonrisa.documents.issuance;

import java.time.Clock;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import com.sonrisa.audit.application.AuditService;
import com.sonrisa.audit.domain.AuditEventType;
import com.sonrisa.audit.domain.AuditOutcome;
import com.sonrisa.clinic.application.ClinicService;
import com.sonrisa.documents.issuance.DocumentRepository.RepresentativeInfo;
import com.sonrisa.shared.web.ApiException;

/**
 * Validity of a legal representation (V21). The stored data of {@code patient_representative} (active flag,
 * valid_from, valid_until) is read from the database on every check: nothing is cached, so an expired or deactivated
 * representation can never be treated as valid because of stale data. "Today" is the date in the clinic time zone.
 *
 * <p>No other state exists in the model: there is no separate "revoked" flag, so a deactivated representation is
 * reported as inactive. A missing {@code valid_until} means the representation has no end date and stays valid.
 */
@Component
class RepresentationGuard {

	/** Evaluated state of a representation on a given date. */
	enum State {
		VIGENTE, NO_VIGENTE_AUN, VENCIDA, INACTIVA
	}

	/** Result of one check; {@code evaluatedOn} is the clinic date it was evaluated on. */
	record Check(State state, boolean active, LocalDate validFrom, LocalDate validUntil, LocalDate evaluatedOn) {

		boolean valid() {
			return state == State.VIGENTE;
		}

		/** Valid with no end date. */
		boolean openEnded() {
			return validUntil == null;
		}

		String message() {
			return switch (state) {
				case VIGENTE -> "La representación legal está vigente.";
				case INACTIVA -> "La representación legal está inactiva; actívela o registre otro representante.";
				case NO_VIGENTE_AUN -> "La representación legal aún no está vigente (desde el " + DATE.format(validFrom) + ").";
				case VENCIDA -> "La representación legal venció el " + DATE.format(validUntil)
						+ "; actualice su vigencia o registre otro representante.";
			};
		}

		/** What is kept as evidence of the representation that was used. */
		Map<String, Object> evidence(UUID representativeId) {
			Map<String, Object> out = new LinkedHashMap<>();
			out.put("representativeId", representativeId);
			out.put("state", state.name());
			out.put("active", active);
			out.put("validFrom", validFrom.toString());
			out.put("validUntil", validUntil == null ? null : validUntil.toString());
			out.put("openEnded", openEnded());
			out.put("evaluatedOn", evaluatedOn.toString());
			return out;
		}
	}

	private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy");

	private final DocumentRepository repository;
	private final ClinicService clinic;
	private final Clock clock;
	private final AuditService audit;
	private final TransactionTemplate independentTx;

	RepresentationGuard(DocumentRepository repository, ClinicService clinic, Clock clock, AuditService audit,
			PlatformTransactionManager transactionManager) {
		this.repository = repository;
		this.clinic = clinic;
		this.clock = clock;
		this.audit = audit;
		this.independentTx = new TransactionTemplate(transactionManager);
		this.independentTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
	}

	LocalDate today() {
		return LocalDate.now(clock.withZone(clinic.zone()));
	}

	/** Pure rule: the representation is valid only if active and today lies within [valid_from, valid_until]. */
	static Check evaluate(boolean active, LocalDate validFrom, LocalDate validUntil, LocalDate today) {
		State state;
		if (!active) {
			state = State.INACTIVA;
		}
		else if (validFrom == null || today.isBefore(validFrom)) {
			state = State.NO_VIGENTE_AUN;
		}
		else if (validUntil != null && today.isAfter(validUntil)) {
			state = State.VENCIDA;
		}
		else {
			state = State.VIGENTE;
		}
		return new Check(state, active, validFrom, validUntil, today);
	}

	/**
	 * Reads the representation fresh from the database and evaluates it. It must exist and belong to the patient of the
	 * document; otherwise it is rejected as not belonging to the patient (never a cross-patient association).
	 */
	Check check(UUID representativeId, UUID patientId) {
		RepresentativeInfo rep = representativeId == null ? null : repository.representative(representativeId).orElse(null);
		if (rep == null || !rep.patientId().equals(patientId)) {
			throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "El representante legal debe ser uno registrado del paciente.");
		}
		return evaluate(rep.active(), rep.validFrom(), rep.validUntil(), today());
	}

	/**
	 * Checks the representation for {@code operation} (CREATE, ISSUE, SIGN, LINK). A blocked attempt is audited in its own
	 * transaction, so the record survives the rollback of the rejected request, and rejected with 422. A valid one is
	 * returned without writing anything: the caller records it inside its own transaction ({@link #recordValidated}).
	 */
	Check enforce(String operation, UUID patientId, UUID documentId, UUID representativeId, UUID actorId, String actorEmail) {
		Check check = check(representativeId, patientId);
		if (!check.valid()) {
			Map<String, Object> details = details(operation, patientId, documentId, representativeId, check);
			independentTx.executeWithoutResult(s -> audit.record(AuditEventType.DOCUMENT_REPRESENTATION_BLOCKED,
					AuditOutcome.FAILURE, actorId, actorEmail, null, details));
			throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, check.message());
		}
		return check;
	}

	/** Audits a successful validation; needs the caller's transaction. */
	void recordValidated(String operation, UUID patientId, UUID documentId, UUID representativeId, Check check, UUID actorId,
			String actorEmail) {
		audit.record(AuditEventType.DOCUMENT_REPRESENTATION_VALIDATED, AuditOutcome.SUCCESS, actorId, actorEmail, null,
				details(operation, patientId, documentId, representativeId, check));
	}

	/** {@link #enforce} followed by {@link #recordValidated}, for operations that already run in a transaction. */
	Check require(String operation, UUID patientId, UUID documentId, UUID representativeId, UUID actorId, String actorEmail) {
		Check check = enforce(operation, patientId, documentId, representativeId, actorId, actorEmail);
		recordValidated(operation, patientId, documentId, representativeId, check, actorId, actorEmail);
		return check;
	}

	private static Map<String, Object> details(String operation, UUID patientId, UUID documentId, UUID representativeId, Check check) {
		Map<String, Object> details = new LinkedHashMap<>(check.evidence(representativeId));
		details.put("operation", operation);
		details.put("patientId", patientId);
		if (documentId != null) {
			details.put("documentId", documentId);
		}
		return details;
	}
}
