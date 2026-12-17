package com.sonrisa.patient.persistence;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import com.sonrisa.patient.domain.CommunicationPreference;
import com.sonrisa.patient.domain.PrivacyConsent;

/** SQL access to the append-only {@code privacy_consent} and {@code communication_preference} tables. */
@Repository
public class PrivacyRepository {

	private static final String CONSENT_SELECT = """
			SELECT c.id, c.patient_id, c.decision, c.policy_version, c.channel, c.given_by, c.representative_id,
			       c.granted_at, c.evidence_note, c.recorded_at, u.display_name AS recorded_by_name
			FROM privacy_consent c JOIN app_user u ON u.id = c.recorded_by""";

	private static final String PREFERENCE_SELECT = """
			SELECT c.id, c.patient_id, c.channel, c.status, c.source, c.note, c.recorded_at,
			       COALESCE(u.display_name, 'Paciente (por WhatsApp)') AS recorded_by_name
			FROM communication_preference c LEFT JOIN app_user u ON u.id = c.recorded_by""";

	private final JdbcClient jdbc;

	PrivacyRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	public void insertConsent(PrivacyConsent c, UUID recordedBy) {
		jdbc.sql("""
				INSERT INTO privacy_consent (id, patient_id, decision, policy_version, channel, given_by,
				       representative_id, granted_at, evidence_note, recorded_by)
				VALUES (:id, :patientId, :decision, :version, :channel, :givenBy, :representativeId, :grantedAt,
				        :note, :recordedBy)""")
				.param("id", c.id()).param("patientId", c.patientId()).param("decision", c.decision())
				.param("version", c.policyVersion()).param("channel", c.channel()).param("givenBy", c.givenBy())
				.param("representativeId", c.representativeId(), java.sql.Types.OTHER)
				.param("grantedAt", OffsetDateTime.ofInstant(c.grantedAt(), java.time.ZoneOffset.UTC))
				.param("note", c.evidenceNote()).param("recordedBy", recordedBy).update();
	}

	/** Most recent first. */
	public List<PrivacyConsent> consents(UUID patientId) {
		return jdbc.sql(CONSENT_SELECT + " WHERE c.patient_id = :patientId ORDER BY c.seq DESC")
				.param("patientId", patientId).query(this::mapConsent).list();
	}

	public Optional<PrivacyConsent> findConsent(UUID id) {
		return jdbc.sql(CONSENT_SELECT + " WHERE c.id = :id").param("id", id).query(this::mapConsent).optional();
	}

	public Optional<PrivacyConsent> latestConsent(UUID patientId) {
		return jdbc.sql(CONSENT_SELECT + " WHERE c.patient_id = :patientId ORDER BY c.seq DESC LIMIT 1")
				.param("patientId", patientId).query(this::mapConsent).optional();
	}

	public void insertPreference(UUID id, UUID patientId, String channel, String status, String source, String note,
			UUID recordedBy) {
		jdbc.sql("""
				INSERT INTO communication_preference (id, patient_id, channel, status, source, note, recorded_by)
				VALUES (:id, :patientId, :channel, :status, :source, :note, :recordedBy)""")
				.param("id", id).param("patientId", patientId).param("channel", channel).param("status", status)
				.param("source", source).param("note", note).param("recordedBy", recordedBy, java.sql.Types.OTHER).update();
	}

	/** Most recent first. */
	public List<CommunicationPreference> preferences(UUID patientId) {
		return jdbc.sql(PREFERENCE_SELECT + " WHERE c.patient_id = :patientId ORDER BY c.seq DESC")
				.param("patientId", patientId).query(this::mapPreference).list();
	}

	public Optional<CommunicationPreference> findPreference(UUID id) {
		return jdbc.sql(PREFERENCE_SELECT + " WHERE c.id = :id").param("id", id).query(this::mapPreference).optional();
	}

	public Optional<CommunicationPreference> latestPreference(UUID patientId, String channel) {
		return jdbc.sql(PREFERENCE_SELECT
				+ " WHERE c.patient_id = :patientId AND c.channel = :channel ORDER BY c.seq DESC LIMIT 1")
				.param("patientId", patientId).param("channel", channel).query(this::mapPreference).optional();
	}

	private PrivacyConsent mapConsent(ResultSet rs, int row) throws SQLException {
		return new PrivacyConsent(rs.getObject("id", UUID.class), rs.getObject("patient_id", UUID.class),
				rs.getString("decision"), rs.getString("policy_version"), rs.getString("channel"),
				rs.getString("given_by"), rs.getObject("representative_id", UUID.class), instant(rs, "granted_at"),
				rs.getString("evidence_note"), instant(rs, "recorded_at"), rs.getString("recorded_by_name"));
	}

	private CommunicationPreference mapPreference(ResultSet rs, int row) throws SQLException {
		return new CommunicationPreference(rs.getObject("id", UUID.class), rs.getObject("patient_id", UUID.class),
				rs.getString("channel"), rs.getString("status"), rs.getString("source"), rs.getString("note"),
				instant(rs, "recorded_at"), rs.getString("recorded_by_name"));
	}

	private static Instant instant(ResultSet rs, String column) throws SQLException {
		return rs.getObject(column, OffsetDateTime.class).toInstant();
	}
}
