package com.sonrisa.identity.application;

import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.sonrisa.audit.application.AuditService;
import com.sonrisa.audit.domain.AuditEventType;
import com.sonrisa.audit.domain.AuditOutcome;
import com.sonrisa.identity.domain.SonrisaUserDetails;
import com.sonrisa.identity.domain.UserAccount;
import com.sonrisa.identity.domain.Usernames;
import com.sonrisa.identity.persistence.UserRepository;
import com.sonrisa.shared.config.SonrisaProperties;
import com.sonrisa.shared.web.ApiException;

/** Login, logout auditing and password change. */
@Service
public class AuthService {

	private final UserRepository users;
	private final PasswordEncoder passwordEncoder;
	private final PasswordPolicy passwordPolicy;
	private final IdentityAssembler assembler;
	private final AuditService audit;
	private final UserSessionService sessions;
	private final SonrisaProperties.Security security;
	private final Clock clock;
	/** Used to spend the same time on unknown accounts as on known ones. */
	private final String dummyHash;

	AuthService(UserRepository users, PasswordEncoder passwordEncoder, PasswordPolicy passwordPolicy,
			IdentityAssembler assembler, AuditService audit, UserSessionService sessions,
			SonrisaProperties properties, Clock clock) {
		this.users = users;
		this.passwordEncoder = passwordEncoder;
		this.passwordPolicy = passwordPolicy;
		this.assembler = assembler;
		this.audit = audit;
		this.sessions = sessions;
		this.security = properties.security();
		this.clock = clock;
		this.dummyHash = passwordEncoder.encode("sonrisa-timing-equalizer-1");
	}

	public static String normalizeEmail(String email) {
		return email == null ? "" : email.trim().toLowerCase(Locale.ROOT);
	}

	/**
	 * Verifies credentials. Failed attempts are persisted (and audited) even though the caller receives an
	 * {@link InvalidCredentialsException}.
	 */
	@Transactional(noRollbackFor = InvalidCredentialsException.class)
	public SonrisaUserDetails login(String rawUsername, String password) {
		String username = Usernames.normalize(rawUsername);
		Instant now = clock.instant();
		UserAccount user = users.findByUsername(username).orElse(null);

		if (user == null) {
			passwordEncoder.matches(password, dummyHash);
			auditFailure(AuditEventType.LOGIN_FAILURE, null, username, null, "UNKNOWN_ACCOUNT");
			throw new InvalidCredentialsException();
		}
		if (!user.enabled()) {
			passwordEncoder.matches(password, dummyHash);
			auditFailure(AuditEventType.LOGIN_FAILURE, user, username, user.id(), "ACCOUNT_DISABLED");
			throw new InvalidCredentialsException();
		}
		if (user.isLocked(now)) {
			passwordEncoder.matches(password, dummyHash);
			auditFailure(AuditEventType.LOGIN_BLOCKED, user, username, user.id(), "ACCOUNT_LOCKED");
			throw new InvalidCredentialsException();
		}
		if (!passwordEncoder.matches(password, user.passwordHash())) {
			boolean locksNow = user.failedAttempts() + 1 >= security.maxFailedAttempts();
			users.registerFailedAttempt(user.id(), security.maxFailedAttempts(), now.plus(security.lockDuration()));
			Map<String, Object> details = new LinkedHashMap<>();
			details.put("reason", "BAD_CREDENTIALS");
			details.put("lockedNow", locksNow);
			audit.record(AuditEventType.LOGIN_FAILURE, AuditOutcome.FAILURE, user.id(), user.username(), user.id(),
					details);
			throw new InvalidCredentialsException();
		}

		users.registerSuccessfulLogin(user.id(), now);
		audit.record(AuditEventType.LOGIN_SUCCESS, AuditOutcome.SUCCESS, user.id(), user.username(), user.id(), Map.of());
		return assembler.principalFor(user);
	}

	@Transactional
	public void logout(SonrisaUserDetails principal) {
		audit.record(AuditEventType.LOGOUT, AuditOutcome.SUCCESS, principal.id(), principal.username(), principal.id(),
				Map.of());
	}

	/**
	 * Changes the password of the authenticated user, ends their other sessions and returns the refreshed
	 * principal (no longer forced to change the password).
	 */
	@Transactional(noRollbackFor = ApiException.class)
	public SonrisaUserDetails changePassword(SonrisaUserDetails principal, String currentPassword,
			String newPassword, String currentSessionId) {
		UserAccount user = users.findById(principal.id())
				.orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "Debe iniciar sesión para continuar."));
		if (!passwordEncoder.matches(currentPassword, user.passwordHash())) {
			audit.record(AuditEventType.PASSWORD_CHANGE_FAILED, AuditOutcome.FAILURE, user.id(), user.username(),
					user.id(), Map.of("reason", "CURRENT_PASSWORD_INCORRECT"));
			throw new ApiException(HttpStatus.BAD_REQUEST, "La contraseña actual no es correcta.");
		}
		passwordPolicy.requireValid(newPassword, user.username());
		if (passwordEncoder.matches(newPassword, user.passwordHash())) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "La nueva contraseña debe ser distinta de la actual.");
		}
		users.updatePassword(user.id(), passwordEncoder.encode(newPassword), false);
		audit.record(AuditEventType.PASSWORD_CHANGED, AuditOutcome.SUCCESS, user.id(), user.username(), user.id(),
				Map.of());
		sessions.invalidateOthers(user.username(), currentSessionId);
		return principal.withMustChangePassword(false);
	}

	private void auditFailure(AuditEventType type, UserAccount user, String attempted, java.util.UUID targetId,
			String reason) {
		// What was typed for an unknown account is kept unless it could be a password typed in the wrong box.
		boolean couldBePassword = !attempted.contains("@") && passwordPolicy.violations(attempted, null).isEmpty();
		String actorEmail = user != null ? user.username() : (couldBePassword ? null : attempted);
		audit.record(type, AuditOutcome.FAILURE, user != null ? user.id() : null, actorEmail, targetId,
				Map.of("reason", reason));
	}
}
