package com.sonrisa.identity.application;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Map;
import java.util.UUID;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import com.sonrisa.audit.application.AuditService;
import com.sonrisa.audit.domain.AuditEventType;
import com.sonrisa.audit.domain.AuditOutcome;
import com.sonrisa.identity.domain.UserAccount;
import com.sonrisa.identity.persistence.PasswordResetRepository;
import com.sonrisa.identity.persistence.UserRepository;
import com.sonrisa.shared.web.ApiException;

/** Recovery of a forgotten password with a single-use, expiring link. */
@Service
public class PasswordResetService {

	/** Links one account may ask for per hour. */
	static final int MAX_PER_HOUR = 3;

	private final UserRepository users;
	private final PasswordResetRepository tokens;
	private final PasswordEncoder passwordEncoder;
	private final PasswordPolicy passwordPolicy;
	private final UserSessionService sessions;
	private final AuditService audit;
	private final ObjectProvider<PasswordResetDelivery> delivery;
	private final Clock clock;
	private final Duration ttl;
	private final SecureRandom random = new SecureRandom();

	PasswordResetService(UserRepository users, PasswordResetRepository tokens, PasswordEncoder passwordEncoder,
			PasswordPolicy passwordPolicy, UserSessionService sessions, AuditService audit,
			ObjectProvider<PasswordResetDelivery> delivery, Clock clock,
			@Value("${sonrisa.security.password-reset-ttl:30m}") Duration ttl) {
		this.users = users;
		this.tokens = tokens;
		this.passwordEncoder = passwordEncoder;
		this.passwordPolicy = passwordPolicy;
		this.sessions = sessions;
		this.audit = audit;
		this.delivery = delivery;
		this.clock = clock;
		this.ttl = ttl;
	}

	public boolean available() {
		return delivery.getIfAvailable() != null;
	}

	/** Behaves the same for the caller whether or not the account exists. */
	@Transactional
	public void request(String rawEmail) {
		PasswordResetDelivery channel = delivery.getIfAvailable();
		if (channel == null) {
			return;
		}
		String email = AuthService.normalizeEmail(rawEmail);
		Instant now = clock.instant();
		UserAccount user = users.findByEmail(email).filter(UserAccount::enabled).orElse(null);
		boolean send = user != null && tokens.countSince(user.id(), now.minus(Duration.ofHours(1))) < MAX_PER_HOUR;
		audit.record(AuditEventType.PASSWORD_RESET_REQUESTED, send ? AuditOutcome.SUCCESS : AuditOutcome.FAILURE,
				user == null ? null : user.id(), user == null ? email : user.username(), user == null ? null : user.id(), Map.of());
		if (!send) {
			return;
		}
		byte[] bytes = new byte[32];
		random.nextBytes(bytes);
		String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
		tokens.insert(user.id(), hash(token), now, now.plus(ttl));
		// Sent only once the token is stored for good.
		TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
			@Override
			public void afterCommit() {
				channel.send(user.email(), token);
			}
		});
	}

	/** Sets the new password; the link and every other pending link of the account stop working. */
	@Transactional
	public void confirm(String token, String newPassword) {
		if (!available()) {
			throw invalidLink();
		}
		Instant now = clock.instant();
		UUID userId = tokens.consume(hash(token), now).orElseThrow(PasswordResetService::invalidLink);
		UserAccount user = users.findById(userId).filter(UserAccount::enabled).orElseThrow(PasswordResetService::invalidLink);
		// A rejected password rolls the whole transaction back, so the link can be used again.
		passwordPolicy.requireValid(newPassword, user.username());
		users.updatePassword(userId, passwordEncoder.encode(newPassword), false);
		tokens.retireAll(userId, now);
		audit.record(AuditEventType.PASSWORD_RESET_COMPLETED, AuditOutcome.SUCCESS, userId, user.username(), userId, Map.of());
		sessions.invalidateAll(user.username());
	}

	private static ApiException invalidLink() {
		return new ApiException(HttpStatus.BAD_REQUEST, "El enlace no es válido o ya venció. Solicita uno nuevo.");
	}

	private static String hash(String token) {
		try {
			return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8)));
		}
		catch (NoSuchAlgorithmException ex) {
			throw new IllegalStateException(ex);
		}
	}
}
