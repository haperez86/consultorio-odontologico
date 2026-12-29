package com.sonrisa.clinic.persistence;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** SQL access to the account-to-professional links (V16). The database enforces every invariant. */
@Repository
public class ProfessionalLinkRepository {

	public record LinkRow(UUID id, UUID userId, String username, String userDisplayName, UUID professionalId,
			String professionalName, String licenseNumber, OffsetDateTime linkedAt, UUID linkedBy, String linkNote,
			OffsetDateTime unlinkedAt, UUID unlinkedBy, String unlinkReason) {
	}

	public record UserState(boolean enabled, boolean dentist) {
	}

	private static final String SELECT = """
			SELECT l.id, l.user_id, u.username, u.display_name, l.professional_id, p.full_name, p.license_number, l.linked_at,
			       l.linked_by, l.link_note, l.unlinked_at, l.unlinked_by, l.unlink_reason
			  FROM app_user_professional_link l
			  JOIN app_user u ON u.id = l.user_id
			  JOIN clinic_professional p ON p.id = l.professional_id
			""";

	private final JdbcClient jdbc;

	ProfessionalLinkRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	public List<LinkRow> findAll(boolean currentOnly) {
		return jdbc.sql(SELECT + (currentOnly ? " WHERE l.unlinked_at IS NULL" : "") + " ORDER BY l.linked_at DESC, l.id")
				.query(this::map).list();
	}

	public Optional<LinkRow> find(UUID id) {
		return jdbc.sql(SELECT + " WHERE l.id = :id").param("id", id).query(this::map).optional();
	}

	public boolean hasPermission(UUID userId, String permission) {
		return jdbc.sql("""
				SELECT count(*) FROM app_user u
				  JOIN app_user_role ur ON ur.user_id = u.id
				  JOIN app_role_permission rp ON rp.role_code = ur.role_code
				 WHERE u.id = :id AND u.enabled AND rp.permission_code = :p""")
				.param("id", userId).param("p", permission).query(Long.class).single() > 0;
	}

	public Optional<UserState> userState(UUID userId) {
		return jdbc.sql("""
				SELECT enabled, EXISTS (SELECT 1 FROM app_user_role r WHERE r.user_id = app_user.id AND r.role_code = 'DENTIST') AS dentist
				  FROM app_user WHERE id = :id""").param("id", userId)
				.query((rs, n) -> new UserState(rs.getBoolean("enabled"), rs.getBoolean("dentist"))).optional();
	}

	/** Active flag of the profile, or empty when it does not exist. */
	public Optional<Boolean> professionalActive(UUID professionalId) {
		return jdbc.sql("SELECT active FROM clinic_professional WHERE id = :id").param("id", professionalId)
				.query(Boolean.class).optional();
	}

	public boolean userHasCurrentLink(UUID userId) {
		return jdbc.sql("SELECT count(*) FROM app_user_professional_link WHERE user_id = :id AND unlinked_at IS NULL")
				.param("id", userId).query(Long.class).single() > 0;
	}

	public boolean professionalHasCurrentLink(UUID professionalId) {
		return jdbc.sql("SELECT count(*) FROM app_user_professional_link WHERE professional_id = :id AND unlinked_at IS NULL")
				.param("id", professionalId).query(Long.class).single() > 0;
	}

	public void insert(UUID id, UUID userId, UUID professionalId, UUID linkedBy, String note) {
		jdbc.sql("""
				INSERT INTO app_user_professional_link (id, user_id, professional_id, linked_by, link_note)
				VALUES (:id, :user, :prof, :by, :note)""")
				.param("id", id).param("user", userId).param("prof", professionalId).param("by", linkedBy)
				.param("note", note).update();
	}

	public int close(UUID id, UUID by, String reason) {
		return jdbc.sql("""
				UPDATE app_user_professional_link SET unlinked_at = now(), unlinked_by = :by, unlink_reason = :reason
				 WHERE id = :id AND unlinked_at IS NULL""")
				.param("id", id).param("by", by).param("reason", reason).update();
	}

	private LinkRow map(java.sql.ResultSet rs, int row) throws java.sql.SQLException {
		return new LinkRow(rs.getObject("id", UUID.class), rs.getObject("user_id", UUID.class), rs.getString("username"),
				rs.getString("display_name"), rs.getObject("professional_id", UUID.class), rs.getString("full_name"),
				rs.getString("license_number"), rs.getObject("linked_at", OffsetDateTime.class),
				rs.getObject("linked_by", UUID.class), rs.getString("link_note"),
				rs.getObject("unlinked_at", OffsetDateTime.class), rs.getObject("unlinked_by", UUID.class),
				rs.getString("unlink_reason"));
	}
}
