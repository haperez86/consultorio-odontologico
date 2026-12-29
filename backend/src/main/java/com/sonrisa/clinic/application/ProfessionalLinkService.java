package com.sonrisa.clinic.application;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.dao.DataAccessException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import com.sonrisa.audit.application.AuditService;
import com.sonrisa.audit.domain.AuditEventType;
import com.sonrisa.audit.domain.AuditOutcome;
import com.sonrisa.clinic.persistence.ProfessionalLinkRepository;
import com.sonrisa.clinic.persistence.ProfessionalLinkRepository.LinkRow;
import com.sonrisa.identity.domain.SonrisaUserDetails;
import com.sonrisa.identity.persistence.UserRepository;
import com.sonrisa.shared.web.ApiException;

/**
 * Associates an application account with the clinic's official professional profile (V16). Every operation requires the
 * independent {@code professional:link} permission (checked again here against the database, not only in the controller),
 * serialises with the administrator changes, is audited in the same transaction and never touches a profile's own data.
 * Nobody links or unlinks their own account.
 */
@Service
public class ProfessionalLinkService {

	public static final String PERMISSION = "professional:link";
	static final int NOTE_MAX = 300;

	private final ProfessionalLinkRepository repository;
	private final UserRepository users;
	private final AuditService audit;
	private final TransactionTemplate independentTx;

	ProfessionalLinkService(ProfessionalLinkRepository repository, UserRepository users, AuditService audit,
			PlatformTransactionManager transactionManager) {
		this.repository = repository;
		this.users = users;
		this.audit = audit;
		this.independentTx = new TransactionTemplate(transactionManager);
		this.independentTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
	}

	@Transactional(readOnly = true)
	public List<LinkRow> list(SonrisaUserDetails actor, boolean currentOnly) {
		requirePermission(actor, null, "LIST");
		return repository.findAll(currentOnly);
	}

	@Transactional
	public LinkRow link(SonrisaUserDetails actor, UUID userId, UUID professionalId, String note) {
		requirePermission(actor, userId, "LINK");
		// Same lock as the administrator changes: the actor's permission cannot change in the middle of the operation.
		users.lockAdminChanges();
		if (userId == null || professionalId == null) {
			throw reject(actor, userId, "LINK", "MISSING_DATA", HttpStatus.BAD_REQUEST, "Indique el usuario y el perfil profesional.");
		}
		if (actor.id().equals(userId)) {
			throw reject(actor, userId, "LINK", "SELF", HttpStatus.CONFLICT, "No puede asociar su propio usuario a un perfil profesional.");
		}
		String cleanNote = note == null || note.isBlank() ? null : note.strip();
		if (cleanNote != null && cleanNote.length() > NOTE_MAX) {
			throw reject(actor, userId, "LINK", "NOTE_TOO_LONG", HttpStatus.BAD_REQUEST, "La nota admite hasta 300 caracteres.");
		}
		var user = repository.userState(userId)
				.orElseThrow(() -> reject(actor, userId, "LINK", "USER_NOT_FOUND", HttpStatus.NOT_FOUND, "El usuario no existe."));
		if (!user.enabled()) {
			throw reject(actor, userId, "LINK", "USER_DISABLED", HttpStatus.UNPROCESSABLE_ENTITY, "El usuario está desactivado.");
		}
		if (!user.dentist()) {
			throw reject(actor, userId, "LINK", "NOT_DENTIST", HttpStatus.UNPROCESSABLE_ENTITY,
					"Solo se puede asociar a usuarios con el rol de odontólogo.");
		}
		boolean active = repository.professionalActive(professionalId).orElseThrow(() -> reject(actor, userId, "LINK",
				"PROFILE_NOT_FOUND", HttpStatus.NOT_FOUND, "El perfil profesional no existe."));
		if (!active) {
			throw reject(actor, userId, "LINK", "PROFILE_INACTIVE", HttpStatus.UNPROCESSABLE_ENTITY, "El perfil profesional está inactivo.");
		}
		if (repository.userHasCurrentLink(userId)) {
			throw reject(actor, userId, "LINK", "USER_ALREADY_LINKED", HttpStatus.CONFLICT,
					"El usuario ya está asociado a un perfil profesional. Desvincúlelo primero.");
		}
		if (repository.professionalHasCurrentLink(professionalId)) {
			throw reject(actor, userId, "LINK", "PROFILE_ALREADY_LINKED", HttpStatus.CONFLICT,
					"El perfil profesional ya está asociado a otro usuario. Desvincúlelo primero.");
		}
		UUID id = UUID.randomUUID();
		try {
			repository.insert(id, userId, professionalId, actor.id(), cleanNote);
		}
		catch (DuplicateKeyException ex) { // two requests raced past the checks: the unique indexes decide
			throw reject(actor, userId, "LINK", "ALREADY_LINKED", HttpStatus.CONFLICT,
					"El usuario o el perfil profesional ya tienen una asociación vigente.");
		}
		catch (DataAccessException ex) { // the trigger is the last line of defence; its text is not echoed
			throw reject(actor, userId, "LINK", "DATABASE_RULE", HttpStatus.CONFLICT, "La asociación no cumple las reglas del consultorio.");
		}
		Map<String, Object> details = new LinkedHashMap<>();
		details.put("linkId", id);
		details.put("professionalId", professionalId);
		audit.record(AuditEventType.PROFESSIONAL_LINKED, AuditOutcome.SUCCESS, actor.id(), actor.username(), userId, details);
		return repository.find(id).orElseThrow();
	}

	@Transactional
	public LinkRow unlink(SonrisaUserDetails actor, UUID linkId, String reason) {
		requirePermission(actor, null, "UNLINK");
		users.lockAdminChanges();
		LinkRow link = repository.find(linkId)
				.orElseThrow(() -> reject(actor, null, "UNLINK", "LINK_NOT_FOUND", HttpStatus.NOT_FOUND, "La asociación no existe."));
		if (actor.id().equals(link.userId())) {
			throw reject(actor, link.userId(), "UNLINK", "SELF", HttpStatus.CONFLICT, "No puede desvincular su propio usuario.");
		}
		if (link.unlinkedAt() != null) {
			throw reject(actor, link.userId(), "UNLINK", "ALREADY_CLOSED", HttpStatus.CONFLICT, "La asociación ya estaba cerrada.");
		}
		String cleanReason = reason == null ? "" : reason.strip();
		if (cleanReason.length() < 3 || cleanReason.length() > NOTE_MAX) {
			throw reject(actor, link.userId(), "UNLINK", "REASON", HttpStatus.BAD_REQUEST,
					"Indique el motivo de la desvinculación (entre 3 y 300 caracteres).");
		}
		try {
			if (repository.close(linkId, actor.id(), cleanReason) != 1) {
				throw reject(actor, link.userId(), "UNLINK", "ALREADY_CLOSED", HttpStatus.CONFLICT, "La asociación ya estaba cerrada.");
			}
		}
		catch (DataAccessException ex) {
			throw reject(actor, link.userId(), "UNLINK", "DATABASE_RULE", HttpStatus.CONFLICT, "No se pudo cerrar la asociación.");
		}
		audit.record(AuditEventType.PROFESSIONAL_UNLINKED, AuditOutcome.SUCCESS, actor.id(), actor.username(), link.userId(),
				Map.of("linkId", linkId, "professionalId", link.professionalId()));
		return repository.find(linkId).orElseThrow();
	}

	private void requirePermission(SonrisaUserDetails actor, UUID target, String operation) {
		if (actor == null || !repository.hasPermission(actor.id(), PERMISSION)) {
			if (actor != null) {
				auditRejection(actor, target, operation, "PERMISSION");
			}
			throw new AccessDeniedException("professional:link is required");
		}
	}

	/** Records the rejection in its own transaction (the caller's one is rolled back by the exception) and builds the error. */
	private ApiException reject(SonrisaUserDetails actor, UUID target, String operation, String reason, HttpStatus status, String message) {
		auditRejection(actor, target, operation, reason);
		return new ApiException(status, message);
	}

	private void auditRejection(SonrisaUserDetails actor, UUID target, String operation, String reason) {
		independentTx.executeWithoutResult(s -> audit.record(AuditEventType.PROFESSIONAL_LINK_REJECTED, AuditOutcome.FAILURE,
				actor.id(), actor.username(), target, Map.of("operation", operation, "reason", reason)));
	}
}
