package com.sonrisa.patient.persistence;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import com.sonrisa.patient.domain.Patient;
import com.sonrisa.patient.domain.PatientData;
import com.sonrisa.patient.domain.TextNormalizer;

/** SQL access to {@code patient} and {@code identity_document_type}. */
@Repository
public class PatientRepository {

	/** Representative in force on :today (flag active and inside the validity window). */
	static final String REPRESENTATIVE_IN_FORCE = """
			EXISTS (SELECT 1 FROM patient_representative r WHERE r.patient_id = p.id AND r.active
			        AND r.valid_from <= :today AND (r.valid_until IS NULL OR r.valid_until >= :today))""";

	private static final String COLUMNS = """
			p.id, p.document_type, p.document_number, p.first_name, p.last_name, p.birth_date, p.sex, p.phone,
			p.secondary_phone, p.email, p.address, p.city, p.status, p.deactivated_at, p.deactivation_reason,
			p.duplicate_justification, p.created_at, p.updated_at, """ + REPRESENTATIVE_IN_FORCE + " AS rep_in_force";

	private final JdbcClient jdbc;

	PatientRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	public record DocumentType(String code, String name) {
	}

	public List<DocumentType> documentTypes() {
		return jdbc.sql("SELECT code, name FROM identity_document_type WHERE active ORDER BY name")
				.query((rs, row) -> new DocumentType(rs.getString("code"), rs.getString("name"))).list();
	}

	public boolean documentTypeActive(String code) {
		return jdbc.sql("SELECT EXISTS (SELECT 1 FROM identity_document_type WHERE code = :code AND active)")
				.param("code", code).query(Boolean.class).single();
	}

	public Optional<Patient> find(UUID id, LocalDate today) {
		return jdbc.sql("SELECT " + COLUMNS + " FROM patient p WHERE p.id = :id")
				.param("id", id).param("today", today).query(this::map).optional();
	}

	public List<Patient> findByIds(Collection<UUID> ids, LocalDate today) {
		if (ids.isEmpty()) {
			return List.of();
		}
		return jdbc.sql("SELECT " + COLUMNS + " FROM patient p WHERE p.id IN (:ids)")
				.param("ids", ids).param("today", today).query(this::map).list();
	}

	/** True when a patient other than {@code exceptId} has the same document type and normalized number. */
	public boolean documentExists(String type, String normalizedNumber, UUID exceptId) {
		UUID except = exceptId == null ? new UUID(0L, 0L) : exceptId;
		return jdbc.sql("""
				SELECT EXISTS (SELECT 1 FROM patient WHERE document_type = :type AND document_number_norm = :norm
				               AND id <> :except)""")
				.param("type", type).param("norm", normalizedNumber).param("except", except)
				.query(Boolean.class).single();
	}

	public List<Patient> findByDocument(String type, String normalizedNumber, LocalDate today) {
		return jdbc.sql("SELECT " + COLUMNS + " FROM patient p WHERE p.document_type = :type "
				+ "AND p.document_number_norm = :norm ORDER BY lower(p.last_name), lower(p.first_name), p.id")
				.param("type", type).param("norm", normalizedNumber).param("today", today)
				.query(this::map).list();
	}

	public List<Patient> findByNameAndBirthDate(String nameKey, LocalDate birthDate, LocalDate today) {
		return jdbc.sql("SELECT " + COLUMNS + " FROM patient p WHERE p.name_key = :key AND p.birth_date = :birth "
				+ "ORDER BY lower(p.last_name), lower(p.first_name), p.id")
				.param("key", nameKey).param("birth", birthDate).param("today", today)
				.query(this::map).list();
	}

	/**
	 * Page of patients. Every token must match the accent-free full name/document text or the normalized document.
	 * {@code status} is {@code ACTIVE}, {@code INACTIVE} or {@code null} (all).
	 */
	public List<Patient> search(List<String> tokens, String status, int limit, long offset, LocalDate today) {
		Map<String, Object> params = new HashMap<>();
		String where = where(tokens, status, params);
		params.put("today", today);
		params.put("limit", limit);
		params.put("offset", offset);
		return jdbc.sql("SELECT " + COLUMNS + " FROM patient p" + where
				+ " ORDER BY lower(p.last_name), lower(p.first_name), p.id LIMIT :limit OFFSET :offset")
				.params(params).query(this::map).list();
	}

	public long count(List<String> tokens, String status) {
		Map<String, Object> params = new HashMap<>();
		String where = where(tokens, status, params);
		return jdbc.sql("SELECT count(*) FROM patient p" + where).params(params).query(Long.class).single();
	}

	private static String where(List<String> tokens, String status, Map<String, Object> params) {
		StringBuilder sql = new StringBuilder(" WHERE 1 = 1");
		if (status != null) {
			sql.append(" AND p.status = :status");
			params.put("status", status);
		}
		for (int i = 0; i < tokens.size(); i++) {
			String token = tokens.get(i);
			String document = TextNormalizer.documentNumber(token);
			sql.append(" AND (p.search_text LIKE :t").append(i).append(" ESCAPE '\\'");
			params.put("t" + i, "%" + escapeLike(token) + "%");
			if (!document.isEmpty()) {
				sql.append(" OR p.document_number_norm LIKE :d").append(i).append(" ESCAPE '\\'");
				params.put("d" + i, "%" + escapeLike(document) + "%");
			}
			sql.append(')');
		}
		return sql.toString();
	}

	private static String escapeLike(String value) {
		return value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
	}

	public long countMinorsWithoutRepresentative(LocalDate today) {
		return jdbc.sql("SELECT count(*) FROM patient p WHERE p.status = 'ACTIVE' AND p.birth_date > :cutoff AND NOT "
				+ REPRESENTATIVE_IN_FORCE)
				.param("cutoff", today.minusYears(Patient.AGE_OF_MAJORITY)).param("today", today)
				.query(Long.class).single();
	}

	public void insert(UUID id, PatientData d, String justification, UUID createdBy) {
		String norm = TextNormalizer.documentNumber(d.documentNumber());
		jdbc.sql("""
				INSERT INTO patient (id, document_type, document_number, document_number_norm, first_name, last_name,
				                     name_key, search_text, birth_date, sex, phone, secondary_phone, email, address,
				                     city, duplicate_justification, created_by)
				VALUES (:id, :type, :number, :norm, :first, :last, :nameKey, :search, :birth, :sex, :phone, :phone2,
				        :email, :address, :city, :justification, :createdBy)""")
				.param("id", id).param("type", d.documentType()).param("number", d.documentNumber())
				.param("norm", norm).param("first", d.firstName()).param("last", d.lastName())
				.param("nameKey", TextNormalizer.nameKey(d.firstName(), d.lastName()))
				.param("search", TextNormalizer.searchText(d.firstName(), d.lastName(), norm))
				.param("birth", d.birthDate()).param("sex", d.sex()).param("phone", d.phone())
				.param("phone2", d.secondaryPhone()).param("email", d.email()).param("address", d.address())
				.param("city", d.city()).param("justification", justification).param("createdBy", createdBy)
				.update();
	}

	public int update(UUID id, PatientData d, String justification) {
		String norm = TextNormalizer.documentNumber(d.documentNumber());
		return jdbc.sql("""
				UPDATE patient SET document_type = :type, document_number = :number, document_number_norm = :norm,
				       first_name = :first, last_name = :last, name_key = :nameKey, search_text = :search,
				       birth_date = :birth, sex = :sex, phone = :phone, secondary_phone = :phone2, email = :email,
				       address = :address, city = :city, duplicate_justification = :justification, updated_at = now()
				WHERE id = :id""")
				.param("id", id).param("type", d.documentType()).param("number", d.documentNumber())
				.param("norm", norm).param("first", d.firstName()).param("last", d.lastName())
				.param("nameKey", TextNormalizer.nameKey(d.firstName(), d.lastName()))
				.param("search", TextNormalizer.searchText(d.firstName(), d.lastName(), norm))
				.param("birth", d.birthDate()).param("sex", d.sex()).param("phone", d.phone())
				.param("phone2", d.secondaryPhone()).param("email", d.email()).param("address", d.address())
				.param("city", d.city()).param("justification", justification).update();
	}

	public int deactivate(UUID id, String reason) {
		return jdbc.sql("""
				UPDATE patient SET status = 'INACTIVE', deactivated_at = now(), deactivation_reason = :reason,
				       updated_at = now() WHERE id = :id""").param("id", id).param("reason", reason).update();
	}

	public int reactivate(UUID id) {
		return jdbc.sql("""
				UPDATE patient SET status = 'ACTIVE', deactivated_at = NULL, deactivation_reason = NULL,
				       updated_at = now() WHERE id = :id""").param("id", id).update();
	}

	private Patient map(ResultSet rs, int row) throws SQLException {
		OffsetDateTime deactivated = rs.getObject("deactivated_at", OffsetDateTime.class);
		return new Patient(rs.getObject("id", UUID.class), rs.getString("document_type"),
				rs.getString("document_number"), rs.getString("first_name"), rs.getString("last_name"),
				rs.getObject("birth_date", LocalDate.class), rs.getString("sex"), rs.getString("phone"),
				rs.getString("secondary_phone"), rs.getString("email"), rs.getString("address"),
				rs.getString("city"), rs.getString("status"), deactivated == null ? null : deactivated.toInstant(),
				rs.getString("deactivation_reason"), rs.getString("duplicate_justification"),
				rs.getBoolean("rep_in_force"), rs.getObject("created_at", OffsetDateTime.class).toInstant(),
				rs.getObject("updated_at", OffsetDateTime.class).toInstant());
	}

	/** Ids of patients whose phone or secondary phone ends in these digits (the last ten of an E.164 number). */
	public List<UUID> idsByPhoneSuffix(String lastDigits) {
		return jdbc.sql("""
				SELECT id FROM patient
				WHERE right(regexp_replace(COALESCE(phone, ''), '\\D', '', 'g'), :n) = :d
				   OR right(regexp_replace(COALESCE(secondary_phone, ''), '\\D', '', 'g'), :n) = :d""")
				.param("n", lastDigits.length()).param("d", lastDigits).query(UUID.class).list();
	}
}
