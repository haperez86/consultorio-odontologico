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
import org.springframework.transaction.annotation.Transactional;

import com.sonrisa.audit.application.AuditService;
import com.sonrisa.audit.domain.AuditEventType;
import com.sonrisa.audit.domain.AuditOutcome;
import com.sonrisa.identity.domain.RoleDefinition;
import com.sonrisa.identity.domain.SonrisaUserDetails;
import com.sonrisa.identity.domain.UserAccount;
import com.sonrisa.identity.persistence.UserRepository;
import com.sonrisa.shared.web.ApiException;

/** Administration of users and roles (RF-002). Every change is audited in the same transaction. */
@Service
public class UserAdminService {

	private static final Pattern EMAIL = Pattern.compile("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$");
	private static final String ADMIN_ROLE = "ADMIN";

	private final UserRepository users;
	private final PasswordEncoder passwordEncoder;
	private final TemporaryPasswordGenerator passwordGenerator;
	private final AuditService audit;
	private final UserSessionService sessions;
	private final Clock clock;

	UserAdminService(UserRepository users, PasswordEncoder passwordEncoder,
			TemporaryPasswordGenerator passwordGenerator, AuditService audit, UserSessionService sessions,
			Clock clock) {
		this.users = users;
		this.passwordEncoder = passwordEncoder;
		this.passwordGenerator = passwordGenerator;
		this.audit = audit;
		this.sessions = sessions;
		this.clock = clock;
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
	public CreatedUser create(SonrisaUserDetails actor, String rawEmail, String displayName, Set<String> roles) {
		String email = AuthService.normalizeEmail(rawEmail);
		if (!EMAIL.matcher(email).matches() || email.length() > 100) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "El correo electrónico no es válido.");
		}
		Set<String> validRoles = requireValidRoles(roles);
		if (users.existsByEmail(email)) {
			throw duplicateEmail();
		}
		String temporaryPassword = passwordGenerator.generate();
		UUID id = UUID.randomUUID();
		try {
			users.insert(id, email, displayName.trim(), passwordEncoder.encode(temporaryPassword), true);
		}
		catch (DuplicateKeyException ex) {
			throw duplicateEmail();
		}
		users.replaceRoles(id, validRoles);
		audit.record(AuditEventType.USER_CREATED, AuditOutcome.SUCCESS, actor.id(), actor.email(), id,
				Map.of("roles", validRoles));
		return new CreatedUser(summary(id), temporaryPassword);
	}

	@Transactional
	public UserSummary replaceRoles(SonrisaUserDetails actor, UUID id, Set<String> roles) {
		UserAccount user = require(id);
		Set<String> newRoles = requireValidRoles(roles);
		if (actor.id().equals(id) && !newRoles.contains(ADMIN_ROLE)) {
			throw new ApiException(HttpStatus.CONFLICT, "No puede quitarse a sí mismo el rol de administrador.");
		}
		if (!newRoles.contains(ADMIN_ROLE)) {
			requireAnotherEnabledAdmin(id);
		}
		Set<String> oldRoles = users.findRoleCodes(id);
		users.replaceRoles(id, newRoles);
		Map<String, Object> details = new LinkedHashMap<>();
		details.put("from", oldRoles);
		details.put("to", newRoles);
		audit.record(AuditEventType.USER_ROLES_CHANGED, AuditOutcome.SUCCESS, actor.id(), actor.email(), id, details);
		sessions.invalidateAll(user.email());
		return summary(id);
	}

	@Transactional
	public UserSummary deactivate(SonrisaUserDetails actor, UUID id) {
		UserAccount user = require(id);
		if (actor.id().equals(id)) {
			throw new ApiException(HttpStatus.CONFLICT, "No puede desactivar su propia cuenta.");
		}
		requireAnotherEnabledAdmin(id);
		users.setEnabled(id, false);
		audit.record(AuditEventType.USER_DEACTIVATED, AuditOutcome.SUCCESS, actor.id(), actor.email(), id, Map.of());
		sessions.invalidateAll(user.email());
		return summary(id);
	}

	@Transactional
	public UserSummary activate(SonrisaUserDetails actor, UUID id) {
		require(id);
		users.setEnabled(id, true);
		audit.record(AuditEventType.USER_ACTIVATED, AuditOutcome.SUCCESS, actor.id(), actor.email(), id, Map.of());
		return summary(id);
	}

	/** Sets a new temporary password (returned once), forces a change and ends the user's sessions. */
	@Transactional
	public TemporaryPassword resetPassword(SonrisaUserDetails actor, UUID id) {
		UserAccount user = require(id);
		String temporaryPassword = passwordGenerator.generate();
		users.updatePassword(id, passwordEncoder.encode(temporaryPassword), true);
		audit.record(AuditEventType.USER_PASSWORD_RESET, AuditOutcome.SUCCESS, actor.id(), actor.email(), id,
				Map.of());
		sessions.invalidateAll(user.email());
		return new TemporaryPassword(id, temporaryPassword);
	}

	/**
	 * Serialises administrator changes and rejects the change when {@code targetId} is the only enabled
	 * administrator. Deciding on rows read after the lock closes the race where two administrators demote or
	 * deactivate each other at the same time and leave the system without one.
	 */
	private void requireAnotherEnabledAdmin(UUID targetId) {
		users.lockAdminChanges();
		List<UUID> admins = users.findEnabledAdminIds();
		if (admins.contains(targetId) && admins.stream().allMatch(targetId::equals)) {
			throw new ApiException(HttpStatus.CONFLICT, "Debe quedar al menos un administrador activo.");
		}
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
		return new UserSummary(u.id(), u.email(), u.displayName(), u.enabled(), u.isLocked(now),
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
