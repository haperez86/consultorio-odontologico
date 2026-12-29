package com.sonrisa.identity.persistence;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import com.sonrisa.identity.domain.RoleDefinition;
import com.sonrisa.identity.domain.UserAccount;

/** SQL access to users, roles and permissions. Instants are bound as {@link OffsetDateTime} (pgjdbc). */
@Repository
public class UserRepository {

	private static final String USER_COLUMNS = """
			id, username, email, display_name, password_hash, enabled, must_change_password, failed_attempts,
			locked_until, last_login_at, created_at""";

	private final JdbcClient jdbc;

	UserRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	public Optional<UserAccount> findByEmail(String email) {
		return jdbc.sql("SELECT " + USER_COLUMNS + " FROM app_user WHERE email = :email")
				.param("email", email)
				.query(this::mapUser)
				.optional();
	}

	public Optional<UserAccount> findByUsername(String username) {
		return jdbc.sql("SELECT " + USER_COLUMNS + " FROM app_user WHERE username = :username")
				.param("username", username)
				.query(this::mapUser)
				.optional();
	}

	public boolean existsByUsername(String username) {
		return jdbc.sql("SELECT count(*) FROM app_user WHERE username = :username")
				.param("username", username)
				.query(Long.class)
				.single() > 0;
	}

	public void updateUsername(UUID id, String username) {
		jdbc.sql("UPDATE app_user SET username = :username, updated_at = now() WHERE id = :id")
				.param("username", username)
				.param("id", id)
				.update();
	}

	public Optional<UserAccount> findById(UUID id) {
		return jdbc.sql("SELECT " + USER_COLUMNS + " FROM app_user WHERE id = :id")
				.param("id", id)
				.query(this::mapUser)
				.optional();
	}

	public List<UserAccount> findAll() {
		return jdbc.sql("SELECT " + USER_COLUMNS + " FROM app_user ORDER BY lower(display_name), username")
				.query(this::mapUser)
				.list();
	}

	public long count() {
		return jdbc.sql("SELECT count(*) FROM app_user").query(Long.class).single();
	}

	public boolean existsByEmail(String email) {
		return jdbc.sql("SELECT count(*) FROM app_user WHERE email = :email")
				.param("email", email)
				.query(Long.class)
				.single() > 0;
	}

	public void insert(UUID id, String username, String email, String displayName, String passwordHash, boolean mustChangePassword) {
		jdbc.sql("""
				INSERT INTO app_user (id, username, email, display_name, password_hash, must_change_password)
				VALUES (:id, :username, :email, :displayName, :hash, :mustChange)
				""")
				.param("id", id)
				.param("username", username)
				.param("email", email, java.sql.Types.VARCHAR)
				.param("displayName", displayName)
				.param("hash", passwordHash)
				.param("mustChange", mustChangePassword)
				.update();
	}

	/** Sets a new password and clears any lock. */
	public void updatePassword(UUID id, String passwordHash, boolean mustChangePassword) {
		jdbc.sql("""
				UPDATE app_user
				SET password_hash = :hash, must_change_password = :mustChange,
				    failed_attempts = 0, locked_until = NULL, updated_at = now()
				WHERE id = :id
				""")
				.param("hash", passwordHash)
				.param("mustChange", mustChangePassword)
				.param("id", id)
				.update();
	}

	/** Enabling also clears failed attempts and any lock. */
	public void setEnabled(UUID id, boolean enabled) {
		jdbc.sql("""
				UPDATE app_user
				SET enabled = :enabled, failed_attempts = 0, locked_until = NULL, updated_at = now()
				WHERE id = :id
				""")
				.param("enabled", enabled)
				.param("id", id)
				.update();
	}

	/** Atomic increment; locks the account and resets the counter when the limit is reached. */
	public void registerFailedAttempt(UUID id, int maxAttempts, Instant lockUntil) {
		jdbc.sql("""
				UPDATE app_user
				SET locked_until = CASE WHEN failed_attempts + 1 >= :max THEN :lockUntil ELSE locked_until END,
				    failed_attempts = CASE WHEN failed_attempts + 1 >= :max THEN 0 ELSE failed_attempts + 1 END,
				    updated_at = now()
				WHERE id = :id
				""")
				.param("max", maxAttempts)
				.param("lockUntil", OffsetDateTime.ofInstant(lockUntil, ZoneOffset.UTC))
				.param("id", id)
				.update();
	}

	public void registerSuccessfulLogin(UUID id, Instant now) {
		jdbc.sql("""
				UPDATE app_user
				SET failed_attempts = 0, locked_until = NULL, last_login_at = :now, updated_at = now()
				WHERE id = :id
				""")
				.param("now", OffsetDateTime.ofInstant(now, ZoneOffset.UTC))
				.param("id", id)
				.update();
	}

	private static final long ADMIN_CHANGES_LOCK = 7_001_001L;

	/**
	 * Serialises every change that can remove an administrator or enable a dentist until the transaction ends. A row
	 * lock on {@code app_user} is not enough: a role change only touches {@code app_user_role}, so a waiting
	 * transaction would not see it. After this call the next statement runs with a fresh snapshot.
	 */
	public void lockAdminChanges() {
		jdbc.sql("SELECT pg_advisory_xact_lock(:key)").param("key", ADMIN_CHANGES_LOCK).query().listOfRows();
	}

	public List<UUID> findEnabledAdminIds() {
		return findEnabledIdsByRole("ADMIN");
	}

	public List<UUID> findEnabledDentistIds() {
		return findEnabledIdsByRole("DENTIST");
	}

	private List<UUID> findEnabledIdsByRole(String roleCode) {
		return jdbc.sql("""
				SELECT u.id FROM app_user u
				WHERE u.enabled
				  AND EXISTS (SELECT 1 FROM app_user_role ur WHERE ur.user_id = u.id AND ur.role_code = :role)
				""")
				.param("role", roleCode)
				.query(UUID.class)
				.list();
	}

	public Set<String> findRoleCodes(UUID userId) {
		return new LinkedHashSet<>(jdbc.sql("SELECT role_code FROM app_user_role WHERE user_id = :id ORDER BY role_code")
				.param("id", userId)
				.query(String.class)
				.list());
	}

	public Map<UUID, Set<String>> findAllRoleCodes() {
		Map<UUID, Set<String>> result = new HashMap<>();
		jdbc.sql("SELECT user_id, role_code FROM app_user_role ORDER BY role_code")
				.query((rs, n) -> {
					result.computeIfAbsent(rs.getObject("user_id", UUID.class), k -> new LinkedHashSet<>())
							.add(rs.getString("role_code"));
					return null;
				})
				.list();
		return result;
	}

	public Set<String> findPermissionCodes(UUID userId) {
		return new LinkedHashSet<>(jdbc.sql("""
				SELECT DISTINCT rp.permission_code
				FROM app_user_role ur
				JOIN app_role_permission rp ON rp.role_code = ur.role_code
				WHERE ur.user_id = :id
				ORDER BY rp.permission_code
				""")
				.param("id", userId)
				.query(String.class)
				.list());
	}

	public Set<String> findExistingRoleCodes() {
		return new LinkedHashSet<>(jdbc.sql("SELECT code FROM app_role ORDER BY code").query(String.class).list());
	}

	public void replaceRoles(UUID userId, Set<String> roleCodes) {
		jdbc.sql("DELETE FROM app_user_role WHERE user_id = :id").param("id", userId).update();
		for (String code : roleCodes) {
			jdbc.sql("INSERT INTO app_user_role (user_id, role_code) VALUES (:id, :code)")
					.param("id", userId)
					.param("code", code)
					.update();
		}
	}

	public List<RoleDefinition> findRoleDefinitions() {
		Map<String, String[]> meta = new LinkedHashMap<>();
		Map<String, List<String>> permissions = new LinkedHashMap<>();
		jdbc.sql("""
				SELECT r.code, r.name, r.description, rp.permission_code
				FROM app_role r
				LEFT JOIN app_role_permission rp ON rp.role_code = r.code
				ORDER BY r.code, rp.permission_code
				""")
				.query((rs, n) -> {
					String code = rs.getString("code");
					meta.putIfAbsent(code, new String[] { rs.getString("name"), rs.getString("description") });
					List<String> list = permissions.computeIfAbsent(code, k -> new java.util.ArrayList<>());
					String permission = rs.getString("permission_code");
					if (permission != null) {
						list.add(permission);
					}
					return null;
				})
				.list();
		return meta.entrySet().stream()
				.map(e -> new RoleDefinition(e.getKey(), e.getValue()[0], e.getValue()[1],
						permissions.get(e.getKey())))
				.toList();
	}

	private UserAccount mapUser(ResultSet rs, int rowNum) throws SQLException {
		return new UserAccount(
				rs.getObject("id", UUID.class),
				rs.getString("username"),
				rs.getString("email"),
				rs.getString("display_name"),
				rs.getString("password_hash"),
				rs.getBoolean("enabled"),
				rs.getBoolean("must_change_password"),
				rs.getInt("failed_attempts"),
				toInstant(rs.getObject("locked_until", OffsetDateTime.class)),
				toInstant(rs.getObject("last_login_at", OffsetDateTime.class)),
				toInstant(rs.getObject("created_at", OffsetDateTime.class)));
	}

	private static Instant toInstant(OffsetDateTime value) {
		return value == null ? null : value.toInstant();
	}
}
