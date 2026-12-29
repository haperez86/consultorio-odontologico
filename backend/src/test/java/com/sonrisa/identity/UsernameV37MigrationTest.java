package com.sonrisa.identity;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import javax.sql.DataSource;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationVersion;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;

import com.sonrisa.support.AbstractIntegrationTest;

/** V37 on accounts that already exist: nobody is left without a name, and the preview announces the same ones. */
@TestPropertySource(properties = "spring.flyway.target=36")
class UsernameV37MigrationTest extends AbstractIntegrationTest {

	@Autowired
	private Flyway flyway;

	@Autowired
	private DataSource dataSource;

	private void account(String email, int order) {
		jdbc.sql("""
				INSERT INTO app_user (id, email, display_name, password_hash, created_at)
				VALUES (:id, :e, 'Prueba', 'hash', now() + make_interval(secs => :o))""")
				.param("id", UUID.randomUUID()).param("e", email).param("o", order).update();
	}

	@Test
	void everyExistingAccountGetsAUniqueValidUsernameAsThePreviewSaid() throws Exception {
		List<String> emails = List.of("ana@example.test", "ana@other.test", "ana2@example.test", "ana@third.test",
				"josé.nuñez+citas@example.test", "a@example.test", "b!@example.test", "x".repeat(60) + "@a.test",
				"x".repeat(60) + "@b.test");
		for (int i = 0; i < emails.size(); i++) {
			account(emails.get(i), i);
		}

		Map<String, String> preview = preview();
		Flyway.configure().configuration(flyway.getConfiguration()).target(MigrationVersion.fromVersion("37")).load().migrate();

		Map<String, String> assigned = new HashMap<>();
		jdbc.sql("SELECT email, username FROM app_user").query(rs -> {
			assigned.put(rs.getString("email"), rs.getString("username"));
		});
		assertThat(assigned).isEqualTo(preview);
		assertThat(assigned).containsEntry("ana@example.test", "ana").containsEntry("ana@other.test", "ana2")
				.containsEntry("ana2@example.test", "ana22").containsEntry("ana@third.test", "ana3")
				.containsEntry("josé.nuñez+citas@example.test", "jose.nunezcitas").containsEntry("a@example.test", "usuario")
				.containsEntry("b!@example.test", "usuario2").containsEntry("x".repeat(60) + "@a.test", "x".repeat(40))
				.containsEntry("x".repeat(60) + "@b.test", "x".repeat(39) + "2");
	}

	/** Runs the script shipped for the owner and reads the rows it prints. */
	private Map<String, String> preview() throws Exception {
		String script = Files.readString(Path.of("..", "docs", "operacion", "preview-usernames.sql"), StandardCharsets.UTF_8);
		Map<String, String> rows = new HashMap<>();
		try (Connection connection = dataSource.getConnection(); Statement statement = connection.createStatement()) {
			boolean isRows = statement.execute(script);
			while (isRows || statement.getUpdateCount() != -1) {
				if (isRows) {
					try (ResultSet rs = statement.getResultSet()) {
						while (rs.next()) {
							rows.put(rs.getString("email"), rs.getString("username"));
						}
					}
				}
				isRows = statement.getMoreResults();
			}
		}
		return rows;
	}
}
