package com.sonrisa.identity.application;

import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import com.sonrisa.audit.application.AuditService;
import com.sonrisa.audit.domain.AuditEventType;
import com.sonrisa.audit.domain.AuditOutcome;
import com.sonrisa.identity.domain.RoleDefinition;
import com.sonrisa.identity.domain.SonrisaUserDetails;
import com.sonrisa.identity.domain.UserAccount;
import com.sonrisa.identity.domain.Usernames;
import com.sonrisa.identity.persistence.UserRepository;
import com.sonrisa.shared.web.ApiException;

/**
 * Administration of users and roles (RF-002). Every change is audited in the same transaction.
 *
 * <p>Administration and clinical work stay in separate accounts: nobody changes their own roles, and no account holds
 * ADMIN and DENTIST together. The clinic has one dentist, so at most one enabled account holds DENTIST. Attempts to
 * break any of these rules are refused and audited.
 *
 * <p>The administrator receives every temporary password issued here, the dentist's included: the holder must change it at
 * first sign-in, and creation, role changes and resets are audited. Until that change the administrator could use it;
 * this is an accepted decision of the clinic, taken for lack of a delivery channel the administrator cannot read.
 */
@Service
public class UserAdminService {

	private static final Pattern EMAIL = Pattern.compile("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$");
	private static final String ADMIN_ROLE = "ADMIN";
	private static final String DENTIST_ROLE = "DENTIST";

	private final UserRepository users;
	private final PasswordEncoder passwordEncoder;
	private final TemporaryPasswordGenerator passwordGenerator;
	private final AuditService audit;
	private final UserSessionService sessions;
	private final Clock clock;
	private final TransactionTemplate independentTx;

	UserAdminService(UserRepository users, PasswordEncoder passwordEncoder,
			TemporaryPasswordGenerator passwordGenerator, AuditService audit, UserSessionService sessions,
			Clock clock, PlatformTransactionManager transactionManager) {
		this.users = users;
		this.passwordEncoder = passwordEncoder;
		this.passwordGenerator = passwordGenerator;
		this.audit = audit;
		this.sessions = sessions;
		this.clock = clock;
		this.independentTx = new TransactionTemplate(transactionManager);
		this.independentTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
	}

	@Transactional(readOnly = true)
	public List<UserSummary> list() {
		Map<UUID, Set<String>> roles = users.findAllRoleCodes();
		Instant now = clock.instant();
		return users.findAll().stream()
				.map(u -> summary(u, roles.getOrDefault(u.id(), Set.of()), now))
				.toList();
	}

	@Transactional
	public CreatedUser create(SonrisaUserDetails actor, String rawUsername, String rawEmail, String displayName,
			Set<String> roles) {
		String username = requireValidUsername(rawUsername);
		String email = rawEmail == null || rawEmail.isBlank() ? null : AuthService.normalizeEmail(rawEmail);
		if (email != null && (!EMAIL.matcher(email).matches() || email.length() > 100)) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "El correo electrónico no es válido.");
		}
		Set<String> validRoles = requireValidRoles(roles);
		requireSeparateDuties(actor, AuditEventType.USER_CREATED, null, validRoles);
		if (validRoles.contains(DENTIST_ROLE)) {
			users.lockAdminChanges();
			requireNoOtherEnabledDentist(actor, AuditEventType.USER_CREATED, null);
		}
		if (users.existsByUsername(username)) {
			throw duplicateUsername();
		}
		if (email != null && users.existsByEmail(email)) {
			throw duplicateEmail();
		}
		String temporaryPassword = passwordGenerator.generate();
		UUID id = UUID.randomUUID();
		try {
			users.insert(id, username, email, displayName.trim(), passwordEncoder.encode(temporaryPassword), true);
		}
		catch (DuplicateKeyException ex) {
			// Another request took the username in between.
			throw duplicateUsername();
		}
		users.replaceRoles(id, validRoles);
		audit.record(AuditEventType.USER_CREATED, AuditOutcome.SUCCESS, actor.id(), actor.username(), id,
				Map.of("roles", validRoles));
		return new CreatedUser(summary(id), temporaryPassword);
	}

	/** The new name is used from the next sign-in; permissions and history stay with the account. */
	@Transactional
	public UserSummary changeUsername(SonrisaUserDetails actor, UUID id, String rawUsername) {
		UserAccount user = require(id);
		String username = requireValidUsername(rawUsername);
		if (username.equals(user.username())) {
			return summary(id);
		}
		if (users.existsByUsername(username)) {
			throw duplicateUsername();
		}
		try {
			users.updateUsername(id, username);
		}
		catch (DuplicateKeyException ex) {
			throw duplicateUsername();
		}
		audit.record(AuditEventType.USER_USERNAME_CHANGED, AuditOutcome.SUCCESS, actor.id(), actor.username(), id,
				Map.of("from", user.username(), "to", username));
		sessions.invalidateAll(user.username());
		return summary(id);
	}

	private static String requireValidUsername(String rawUsername) {
		String username = Usernames.normalize(rawUsername);
		if (!Usernames.isValid(username)) {
			throw new ApiException(HttpStatus.BAD_REQUEST,
					"El nombre de usuario debe tener de 3 a 40 caracteres: letras sin tilde ni ñ, números, punto, guion o guion bajo.");
		}
		return username;
	}

	private static ApiException duplicateUsername() {
		return new ApiException(HttpStatus.CONFLICT, "Ya existe un usuario con ese nombre de usuario.");
	}

	@Transactional
	public UserSummary replaceRoles(SonrisaUserDetails actor, UUID id, Set<String> roles) {
		UserAccount user = require(id);
		if (actor.id().equals(id)) {
			throw reject(actor, AuditEventType.USER_ROLES_CHANGED, id, "SELF", "No puede modificar sus propios roles.");
		}
		Set<String> newRoles = requireValidRoles(roles);
		requireSeparateDuties(actor, AuditEventType.USER_ROLES_CHANGED, id, newRoles);
		users.lockAdminChanges();
		if (!newRoles.contains(ADMIN_ROLE)) {
			requireAnotherEnabledAdmin(id);
		}
		Set<String> oldRoles = users.findRoleCodes(id);
		if (newRoles.contains(DENTIST_ROLE) && !oldRoles.contains(DENTIST_ROLE)) {
			requireNoOtherEnabledDentist(actor, AuditEventType.USER_ROLES_CHANGED, id);
		}
		users.replaceRoles(id, newRoles);
		Map<String, Object> details = new LinkedHashMap<>();
		details.put("from", oldRoles);
		details.put("to", newRoles);
		audit.record(AuditEventType.USER_ROLES_CHANGED, AuditOutcome.SUCCESS, actor.id(), actor.username(), id, details);
		sessions.invalidateAll(user.username());
		return summary(id);
	}

	@Transactional
	public UserSummary deactivate(SonrisaUserDetails actor, UUID id) {
		UserAccount user = require(id);
		if (actor.id().equals(id)) {
			throw new ApiException(HttpStatus.CONFLICT, "No puede desactivar su propia cuenta.");
		}
		users.lockAdminChanges();
		requireAnotherEnabledAdmin(id);
		users.setEnabled(id, false);
		audit.record(AuditEventType.USER_DEACTIVATED, AuditOutcome.SUCCESS, actor.id(), actor.username(), id, Map.of());
		sessions.invalidateAll(user.username());
		return summary(id);
	}

	@Transactional
	public UserSummary activate(SonrisaUserDetails actor, UUID id) {
		users.lockAdminChanges();
		UserAccount user = require(id);
		Set<String> roles = users.findRoleCodes(id);
		if (!user.enabled() && roles.contains(DENTIST_ROLE)) {
			requireSeparateDuties(actor, AuditEventType.USER_ACTIVATED, id, roles);
			requireNoOtherEnabledDentist(actor, AuditEventType.USER_ACTIVATED, id);
		}
		users.setEnabled(id, true);
		audit.record(AuditEventType.USER_ACTIVATED, AuditOutcome.SUCCESS, actor.id(), actor.username(), id, Map.of());
		return summary(id);
	}

	/** Sets a new temporary password (returned once), forces a change and ends the user's sessions. */
	@Transactional
	public TemporaryPassword resetPassword(SonrisaUserDetails actor, UUID id) {
		UserAccount user = require(id);
		String temporaryPassword = passwordGenerator.generate();
		users.updatePassword(id, passwordEncoder.encode(temporaryPassword), true);
		audit.record(AuditEventType.USER_PASSWORD_RESET, AuditOutcome.SUCCESS, actor.id(), actor.username(), id,
				Map.of());
		sessions.invalidateAll(user.username());
		return new TemporaryPassword(id, temporaryPassword);
	}

	/**
	 * Rejects the change when {@code targetId} is the only enabled administrator. The caller must already hold
	 * {@link UserRepository#lockAdminChanges()}: deciding on rows read after the lock closes the race where two
	 * administrators demote or deactivate each other at the same time and leave the system without one.
	 */
	private void requireAnotherEnabledAdmin(UUID targetId) {
		List<UUID> admins = users.findEnabledAdminIds();
		if (admins.contains(targetId) && admins.stream().allMatch(targetId::equals)) {
			throw new ApiException(HttpStatus.CONFLICT, "Debe quedar al menos un administrador activo.");
		}
	}

	private void requireSeparateDuties(SonrisaUserDetails actor, AuditEventType type, UUID targetId, Set<String> roles) {
		if (roles.contains(ADMIN_ROLE) && roles.contains(DENTIST_ROLE)) {
			throw reject(actor, type, targetId, "ADMIN_WITH_DENTIST",
					"Una misma cuenta no puede tener los roles de administrador y odontólogo.");
		}
	}

	/** The caller must already hold {@link UserRepository#lockAdminChanges()}, so that two changes cannot both pass. */
	private void requireNoOtherEnabledDentist(SonrisaUserDetails actor, AuditEventType type, UUID targetId) {
		if (users.findEnabledDentistIds().stream().anyMatch(id -> !id.equals(targetId))) {
			throw reject(actor, type, targetId, "DENTIST_ALREADY_ACTIVE",
					"Ya existe una cuenta de odontólogo activa. El consultorio admite solo una.");
		}
	}

	/** Audits the refused attempt in its own transaction, so it survives the rollback of the refused one. */
	private ApiException reject(SonrisaUserDetails actor, AuditEventType type, UUID targetId, String reason, String message) {
		independentTx.executeWithoutResult(s -> audit.record(type, AuditOutcome.FAILURE, actor.id(), actor.username(), targetId,
				Map.of("reason", reason)));
		return new ApiException(HttpStatus.CONFLICT, message);
	}

	private UserAccount require(UUID id) {
		return users.findById(id).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "El usuario no existe."));
	}

	private Set<String> requireValidRoles(Set<String> roles) {
		if (roles == null || roles.isEmpty()) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "Debe asignar al menos un rol.");
		}
		Set<String> existing = users.findExistingRoleCodes();
		Set<String> normalized = new LinkedHashSet<>();
		for (String role : roles) {
			if (role == null || !existing.contains(role)) {
				throw new ApiException(HttpStatus.BAD_REQUEST, "Uno de los roles indicados no existe.");
			}
			normalized.add(role);
		}
		return normalized;
	}

	private UserSummary summary(UUID id) {
		return summary(require(id), users.findRoleCodes(id), clock.instant());
	}

	private static UserSummary summary(UserAccount u, Set<String> roles, Instant now) {
		return new UserSummary(u.id(), u.username(), u.email(), u.displayName(), u.enabled(), u.isLocked(now),
				u.mustChangePassword(), roles, u.lastLoginAt(), u.createdAt());
	}

	private static ApiException duplicateEmail() {
		return new ApiException(HttpStatus.CONFLICT, "Ya existe un usuario con ese correo electrónico.");
	}

	public record CreatedUser(UserSummary user, String temporaryPassword) {

		@Override
		public String toString() {
			return "CreatedUser[user=" + user + ", temporaryPassword=<redacted>]";
		}
	}

	public record TemporaryPassword(UUID userId, String temporaryPassword) {

		@Override
		public String toString() {
			return "TemporaryPassword[userId=" + userId + ", temporaryPassword=<redacted>]";
		}
	}

	/** Available roles with their permissions (RF-003). */
	@Transactional(readOnly = true)
	public List<RoleDefinition> roles() {
		return users.findRoleDefinitions();
	}
}
