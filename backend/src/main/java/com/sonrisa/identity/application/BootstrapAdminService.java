package com.sonrisa.identity.application;

import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.sonrisa.audit.application.AuditService;
import com.sonrisa.audit.domain.AuditEventType;
import com.sonrisa.audit.domain.AuditOutcome;
import com.sonrisa.identity.domain.Usernames;
import com.sonrisa.identity.persistence.UserRepository;
import com.sonrisa.shared.config.SonrisaProperties;

/**
 * Creates the first administrator from {@code SONRISA_BOOTSTRAP_ADMIN_EMAIL/PASSWORD}, only when there are
 * no users. The password is never logged or audited.
 */
@Service
public class BootstrapAdminService {

	private static final Logger log = LoggerFactory.getLogger(BootstrapAdminService.class);

	private final UserRepository users;
	private final PasswordEncoder passwordEncoder;
	private final PasswordPolicy passwordPolicy;
	private final AuditService audit;
	private final SonrisaProperties.Bootstrap bootstrap;

	BootstrapAdminService(UserRepository users, PasswordEncoder passwordEncoder, PasswordPolicy passwordPolicy,
			AuditService audit, SonrisaProperties properties) {
		this.users = users;
		this.passwordEncoder = passwordEncoder;
		this.passwordPolicy = passwordPolicy;
		this.audit = audit;
		this.bootstrap = properties.bootstrap();
	}

	/** @return true when the administrator was created by this call. */
	@Transactional
	public boolean bootstrapIfNeeded() {
		boolean hasName = !bootstrap.adminUsername().isBlank() || !bootstrap.adminEmail().isBlank();
		boolean hasPassword = !bootstrap.adminPassword().isBlank();
		if (!hasName && !hasPassword) {
			return false;
		}
		if (hasName != hasPassword) {
			log.warn("Initial administrator ignored: SONRISA_BOOTSTRAP_ADMIN_USERNAME (or _EMAIL) "
					+ "and SONRISA_BOOTSTRAP_ADMIN_PASSWORD are required.");
			return false;
		}
		if (users.count() > 0) {
			return false;
		}
		String email = bootstrap.adminEmail().isBlank() ? null : AuthService.normalizeEmail(bootstrap.adminEmail());
		// Without an explicit username, the part of the e-mail before the @.
		String username = Usernames.normalize(!bootstrap.adminUsername().isBlank() ? bootstrap.adminUsername()
				: email.split("@", 2)[0]);
		if (!Usernames.isValid(username)) {
			throw new IllegalStateException("SONRISA_BOOTSTRAP_ADMIN_USERNAME must be 3 to 40 of a-z, 0-9, dot, hyphen or underscore");
		}
		// Fails startup (without printing the value) when the configured password is not acceptable.
		passwordPolicy.requireValid(bootstrap.adminPassword(), username);
		UUID id = UUID.randomUUID();
		try {
			users.insert(id, username, email, "Administrador", passwordEncoder.encode(bootstrap.adminPassword()), true);
		}
		catch (DuplicateKeyException ex) {
			return false; // another instance won the race
		}
		users.replaceRoles(id, Set.of("ADMIN"));
		audit.record(AuditEventType.ADMIN_BOOTSTRAPPED, AuditOutcome.SUCCESS, null, null, id, Map.of());
		log.info("Initial administrator created.");
		return true;
	}
}
