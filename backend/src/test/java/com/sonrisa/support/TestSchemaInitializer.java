package com.sonrisa.support;

import java.io.IOException;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Properties;
import java.util.UUID;

import org.springframework.boot.test.util.TestPropertyValues;
import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.event.ContextClosedEvent;

/**
 * Gives every Spring test context its own throwaway PostgreSQL schema inside the configured database
 * (created before the context starts, dropped when it closes). The {@code public} schema is never touched.
 *
 * <p>Credentials come from {@code SONRISA_DB_URL/USER/PASSWORD} (environment) or, if absent, from the
 * git-ignored {@code .env.local} / {@code backend/.env.local}. Nothing is hardcoded.
 */
public class TestSchemaInitializer implements ApplicationContextInitializer<ConfigurableApplicationContext> {

	@Override
	public void initialize(ConfigurableApplicationContext context) {
		Credentials credentials = Credentials.resolve();
		// The schema is created and migrated by the owner role (sonrisa_migrator) when configured; the application
		// connects with the runtime role and only holds the grants V7 gives it, exactly as in production.
		Credentials admin = credentials.migrator();
		String schema = "it_" + UUID.randomUUID().toString().replace("-", "").substring(0, 16);
		execute(admin, "CREATE SCHEMA " + schema);
		Runnable drop = () -> execute(admin, "DROP SCHEMA IF EXISTS " + schema + " CASCADE");
		Runtime.getRuntime().addShutdownHook(new Thread(drop, "drop-" + schema));
		context.addApplicationListener(event -> {
			if (event instanceof ContextClosedEvent closed && closed.getApplicationContext() == context) {
				drop.run();
			}
		});
		String separator = credentials.url().contains("?") ? "&" : "?";
		TestPropertyValues.of(
				"spring.datasource.url=" + credentials.url() + separator + "currentSchema=" + schema,
				"spring.datasource.username=" + credentials.user(),
				"spring.datasource.password=" + credentials.password(),
				"spring.flyway.user=" + admin.user(),
				"spring.flyway.password=" + admin.password(),
				"spring.flyway.placeholders.app_role=" + credentials.user(),
				"spring.flyway.schemas=" + schema,
				"spring.flyway.default-schema=" + schema).applyTo(context);
	}

	private static void execute(Credentials credentials, String sql) {
		try (Connection connection = DriverManager.getConnection(credentials.url(), credentials.user(),
				credentials.password()); Statement statement = connection.createStatement()) {
			statement.execute(sql);
		}
		catch (SQLException ex) {
			// Never echo the driver message (it may carry connection details), but do report what the SERVER said:
			// SQLSTATE plus the server-side message (e.g. "too many clients already"), which holds no credentials.
			String server = ex instanceof org.postgresql.util.PSQLException psql && psql.getServerErrorMessage() != null
					? psql.getServerErrorMessage().getMessage() : "no server message";
			throw new IllegalStateException("Could not run schema statement (" + sql.split(" ")[0] + "): SQLSTATE "
					+ ex.getSQLState() + ", " + server);
		}
	}

	private record Credentials(String url, String user, String password, String migratorUser,
			String migratorPassword) {

		/** Owner credentials (sonrisa_migrator) or, while roles are not separated, the same account. */
		Credentials migrator() {
			boolean separate = migratorUser != null && migratorPassword != null;
			return new Credentials(url, separate ? migratorUser : user, separate ? migratorPassword : password, null,
					null);
		}

		@Override
		public String toString() {
			return "Credentials[url=" + url + ", user=" + user + ", password=<redacted>]";
		}

		static Credentials resolve() {
			Properties fromFile = new Properties();
			for (String file : new String[] { ".env.local", "backend/.env.local" }) {
				Path path = Path.of(file);
				if (Files.isRegularFile(path)) {
					try {
						// Strip a UTF-8 BOM (common when the file is created with Windows tools).
						String content = Files.readString(path, java.nio.charset.StandardCharsets.UTF_8);
						if (!content.isEmpty() && content.charAt(0) == '\uFEFF') {
							content = content.substring(1);
						}
						fromFile.load(new java.io.StringReader(content));
					}
					catch (IOException ex) {
						throw new IllegalStateException("Could not read " + file);
					}
				}
			}
			// The separated-roles setup is opt-in (SONRISA_DB_SEPARATE_ROLES=true); otherwise the migrator variables are ignored.
			boolean separate = "true".equalsIgnoreCase(value("SONRISA_DB_SEPARATE_ROLES", fromFile));
			String url = value("SONRISA_DB_URL", fromFile);
			String user = value("SONRISA_DB_USER", fromFile);
			String password = value("SONRISA_DB_PASSWORD", fromFile);
			if (url == null || user == null || password == null) {
				// Report only variable NAMES, never values.
				java.util.List<String> missing = new java.util.ArrayList<>();
				if (url == null) missing.add("SONRISA_DB_URL");
				if (user == null) missing.add("SONRISA_DB_USER");
				if (password == null) missing.add("SONRISA_DB_PASSWORD");
				throw new IllegalStateException("Integration tests need SONRISA_DB_URL, SONRISA_DB_USER and "
						+ "SONRISA_DB_PASSWORD (environment or backend/.env.local). Missing: " + missing
						+ ". Keys read from file: " + new java.util.TreeSet<>(fromFile.stringPropertyNames())
						+ ". See backend/README.md.");
			}
			return new Credentials(url, user, password, separate ? value("SONRISA_DB_MIGRATOR_USER", fromFile) : null,
					separate ? value("SONRISA_DB_MIGRATOR_PASSWORD", fromFile) : null);
		}

		private static String value(String key, Properties fromFile) {
			String env = System.getenv(key);
			String value = env != null && !env.isBlank() ? env : fromFile.getProperty(key);
			return value == null || value.isBlank() ? null : value.trim();
		}
	}
}
