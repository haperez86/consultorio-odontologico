package com.sonrisa.support;

import java.util.Set;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.web.servlet.MockMvc;

import com.sonrisa.identity.persistence.UserRepository;

/** Boots the full application against PostgreSQL in a disposable schema (see {@link TestSchemaInitializer}). */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@org.springframework.context.annotation.Import({ SyntheticProfessionalConfig.class, SyntheticFidelityConfig.class })
@ContextConfiguration(initializers = TestSchemaInitializer.class)
public abstract class AbstractIntegrationTest {

	/** Synthetic test password; satisfies the password policy. */
	protected static final String PASSWORD = "Synthetic-Passw0rd-1";

	@Autowired
	protected MockMvc mvc;
	@Autowired
	protected JdbcClient jdbc;
	@Autowired
	protected UserRepository users;
	@Autowired
	protected PasswordEncoder passwordEncoder;

	protected ApiClient client() {
		return new ApiClient(mvc);
	}

	protected String uniqueEmail() {
		return "user-" + UUID.randomUUID().toString().substring(0, 8) + "@example.test";
	}

	/** Creates an active user with {@link #PASSWORD} and the given roles; returns its email. */
	protected String createUser(boolean mustChangePassword, String... roles) {
		String email = uniqueEmail();
		UUID id = UUID.randomUUID();
		users.insert(id, email, "Usuario de prueba", passwordEncoder.encode(PASSWORD), mustChangePassword);
		users.replaceRoles(id, Set.of(roles));
		return email;
	}

	protected String createUser(String... roles) {
		return createUser(false, roles);
	}

	protected ApiClient loggedIn(String email) throws Exception {
		ApiClient client = client();
		client.login(email, PASSWORD);
		return client;
	}

	protected long auditCount(String eventType, String actorEmail) {
		return jdbc.sql("SELECT count(*) FROM audit_event WHERE event_type = :t AND actor_email = :e")
				.param("t", eventType).param("e", actorEmail).query(Long.class).single();
	}
}
