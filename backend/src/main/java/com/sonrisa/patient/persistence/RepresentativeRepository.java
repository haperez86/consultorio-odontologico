package com.sonrisa.patient.persistence;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import com.sonrisa.patient.domain.Representative;

/** SQL access to {@code patient_representative}. */
@Repository
public class RepresentativeRepository {

	private static final String COLUMNS = """
			id, patient_id, full_name, document_type, document_number, relationship, phone, email, address,
			valid_from, valid_until, active""";

	private final JdbcClient jdbc;

	RepresentativeRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	public List<Representative> findByPatient(UUID patientId) {
		return jdbc.sql("SELECT " + COLUMNS + " FROM patient_representative WHERE patient_id = :patientId "
				+ "ORDER BY active DESC, valid_from DESC, created_at DESC, id")
				.param("patientId", patientId).query(this::map).list();
	}

	public Optional<Representative> find(UUID patientId, UUID id) {
		return jdbc.sql("SELECT " + COLUMNS + " FROM patient_representative WHERE id = :id AND patient_id = :patientId")
				.param("id", id).param("patientId", patientId).query(this::map).optional();
	}

	public void insert(Representative r) {
		jdbc.sql("""
				INSERT INTO patient_representative (id, patient_id, full_name, document_type, document_number,
				       relationship, phone, email, address, valid_from, valid_until, active)
				VALUES (:id, :patientId, :fullName, :type, :number, :relationship, :phone, :email, :address,
				        :validFrom, :validUntil, true)""")
				.param("id", r.id()).param("patientId", r.patientId()).param("fullName", r.fullName())
				.param("type", r.documentType()).param("number", r.documentNumber())
				.param("relationship", r.relationship()).param("phone", r.phone()).param("email", r.email())
				.param("address", r.address()).param("validFrom", r.validFrom())
				.param("validUntil", r.validUntil(), java.sql.Types.DATE).update();
	}

	public int update(Representative r) {
		return jdbc.sql("""
				UPDATE patient_representative SET full_name = :fullName, document_type = :type,
				       document_number = :number, relationship = :relationship, phone = :phone, email = :email,
				       address = :address, valid_from = :validFrom, valid_until = :validUntil, updated_at = now()
				WHERE id = :id AND patient_id = :patientId""")
				.param("id", r.id()).param("patientId", r.patientId()).param("fullName", r.fullName())
				.param("type", r.documentType()).param("number", r.documentNumber())
				.param("relationship", r.relationship()).param("phone", r.phone()).param("email", r.email())
				.param("address", r.address()).param("validFrom", r.validFrom())
				.param("validUntil", r.validUntil(), java.sql.Types.DATE).update();
	}

	public int setActive(UUID patientId, UUID id, boolean active) {
		return jdbc.sql("UPDATE patient_representative SET active = :active, updated_at = now() "
				+ "WHERE id = :id AND patient_id = :patientId")
				.param("id", id).param("patientId", patientId).param("active", active).update();
	}

	private Representative map(ResultSet rs, int row) throws SQLException {
		return new Representative(rs.getObject("id", UUID.class), rs.getObject("patient_id", UUID.class),
				rs.getString("full_name"), rs.getString("document_type"), rs.getString("document_number"),
				rs.getString("relationship"), rs.getString("phone"), rs.getString("email"),
				rs.getString("address"), rs.getObject("valid_from", LocalDate.class),
				rs.getObject("valid_until", LocalDate.class), rs.getBoolean("active"));
	}
}
