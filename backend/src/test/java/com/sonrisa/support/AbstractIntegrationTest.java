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

	/**
	 * Creates an active user with {@link #PASSWORD} and the given roles; returns its username, also stored as the e-mail so that
	 * a test can look the account up by either column.
	 */
	protected String createUser(boolean mustChangePassword, String... roles) {
		String email = "u-" + UUID.randomUUID().toString().replace("-", "");
		UUID id = UUID.randomUUID();
		if (hasUsernameColumn()) {
			users.insert(id, email, email, "Usuario de prueba", passwordEncoder.encode(PASSWORD), mustChangePassword);
		}
		else { // migration tests start on a schema older than V37
			jdbc.sql("INSERT INTO app_user (id, email, display_name, password_hash, must_change_password) VALUES (:id, :e, :n, :h, :m)")
					.param("id", id).param("e", email).param("n", "Usuario de prueba").param("h", passwordEncoder.encode(PASSWORD))
					.param("m", mustChangePassword).update();
		}
		users.replaceRoles(id, Set.of(roles));
		return email;
	}

	private boolean hasUsernameColumn() {
		return jdbc.sql("""
				SELECT count(*) FROM information_schema.columns
				WHERE table_schema = current_schema() AND table_name = 'app_user' AND column_name = 'username'""")
				.query(Long.class).single() > 0;
	}

	/** The id of an account, on any schema version. */
	protected UUID accountIdOf(String email) {
		return jdbc.sql("SELECT id FROM app_user WHERE email = :e").param("e", email).query(UUID.class).single();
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
