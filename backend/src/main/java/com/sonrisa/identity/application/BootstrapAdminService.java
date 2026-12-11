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
		boolean hasEmail = !bootstrap.adminEmail().isBlank();
		boolean hasPassword = !bootstrap.adminPassword().isBlank();
		if (!hasEmail && !hasPassword) {
			return false;
		}
		if (hasEmail != hasPassword) {
			log.warn("Initial administrator ignored: both SONRISA_BOOTSTRAP_ADMIN_EMAIL and "
					+ "SONRISA_BOOTSTRAP_ADMIN_PASSWORD are required.");
			return false;
		}
		if (users.count() > 0) {
			return false;
		}
		String email = AuthService.normalizeEmail(bootstrap.adminEmail());
		// Fails startup (without printing the value) when the configured password is not acceptable.
		passwordPolicy.requireValid(bootstrap.adminPassword(), email);
		UUID id = UUID.randomUUID();
		try {
			users.insert(id, email, "Administrador", passwordEncoder.encode(bootstrap.adminPassword()), true);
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
