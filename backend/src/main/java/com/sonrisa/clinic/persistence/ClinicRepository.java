package com.sonrisa.clinic.persistence;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import com.sonrisa.clinic.domain.Clinic;
import com.sonrisa.clinic.domain.OpeningRange;
import com.sonrisa.clinic.domain.Professional;

/** SQL access to the single-row {@code clinic} table and to {@code clinic_professional}. */
@Repository
public class ClinicRepository {

	private static final String PROFESSIONAL_COLUMNS = "id, full_name, title, specialty, license_number, display_order, active";

	private final JdbcClient jdbc;

	ClinicRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	public Optional<Clinic> find() {
		return jdbc.sql("""
				SELECT display_name, legal_name, tagline, phone, email, address, city, primary_color,
				       accent_color, timezone, updated_at
				FROM clinic WHERE id = 1""").query(this::mapClinic).optional();
	}

	public void update(Clinic c) {
		jdbc.sql("""
				UPDATE clinic SET display_name = :displayName, legal_name = :legalName, tagline = :tagline,
				       phone = :phone, email = :email, address = :address, city = :city,
				       primary_color = :primaryColor, accent_color = :accentColor, timezone = :timezone, updated_at = now()
				WHERE id = 1""")
				.param("displayName", c.displayName())
				.param("legalName", c.legalName())
				.param("tagline", c.tagline())
				.param("phone", c.phone())
				.param("email", c.email())
				.param("address", c.address())
				.param("city", c.city())
				.param("primaryColor", c.primaryColor())
				.param("accentColor", c.accentColor())
				.param("timezone", c.timezone())
				.update();
	}

	public List<OpeningRange> findOpeningHours() {
		return jdbc.sql("""
				SELECT weekday, to_char(opens_at, 'HH24:MI') AS opens_at, to_char(closes_at, 'HH24:MI') AS closes_at
				FROM clinic_opening_hours ORDER BY weekday, clinic_opening_hours.opens_at""")
				.query((rs, i) -> new OpeningRange(rs.getInt("weekday"), rs.getString("opens_at"), rs.getString("closes_at")))
				.list();
	}

	public void replaceOpeningHours(List<OpeningRange> ranges) {
		jdbc.sql("DELETE FROM clinic_opening_hours").update();
		for (OpeningRange range : ranges) {
			jdbc.sql("""
					INSERT INTO clinic_opening_hours (weekday, opens_at, closes_at)
					VALUES (:weekday, CAST(:opensAt AS time), CAST(:closesAt AS time))""")
					.param("weekday", range.weekday())
					.param("opensAt", range.opensAt())
					.param("closesAt", range.closesAt())
					.update();
		}
	}

	public List<Professional> findProfessionals() {
		return jdbc.sql("SELECT " + PROFESSIONAL_COLUMNS
				+ " FROM clinic_professional ORDER BY display_order, lower(full_name), id")
				.query(this::mapProfessional).list();
	}

	public Optional<Professional> findProfessional(UUID id) {
		return jdbc.sql("SELECT " + PROFESSIONAL_COLUMNS + " FROM clinic_professional WHERE id = :id")
				.param("id", id).query(this::mapProfessional).optional();
	}

	public void insertProfessional(Professional p) {
		jdbc.sql("""
				INSERT INTO clinic_professional (id, full_name, title, specialty, license_number, display_order, active)
				VALUES (:id, :fullName, :title, :specialty, :licenseNumber, :displayOrder, :active)""")
				.param("id", p.id())
				.param("fullName", p.fullName())
				.param("title", p.title())
				.param("specialty", p.specialty())
				.param("licenseNumber", p.licenseNumber())
				.param("displayOrder", p.displayOrder())
				.param("active", p.active())
				.update();
	}

	public int updateProfessional(Professional p) {
		return jdbc.sql("""
				UPDATE clinic_professional SET full_name = :fullName, title = :title, specialty = :specialty,
				       license_number = :licenseNumber, display_order = :displayOrder, updated_at = now()
				WHERE id = :id""")
				.param("id", p.id())
				.param("fullName", p.fullName())
				.param("title", p.title())
				.param("specialty", p.specialty())
				.param("licenseNumber", p.licenseNumber())
				.param("displayOrder", p.displayOrder())
				.update();
	}

	/** True when another ACTIVE profile already uses this license number (compared without case or edge spaces). */
	public boolean activeLicenseInUse(String licenseNumber, UUID excludingId) {
		if (licenseNumber == null) {
			return false;
		}
		return jdbc.sql("""
				SELECT count(*) FROM clinic_professional
				 WHERE active AND license_number IS NOT NULL AND lower(btrim(license_number)) = lower(btrim(:license))
				   AND (CAST(:excluding AS uuid) IS NULL OR id <> CAST(:excluding AS uuid))""")
				.param("license", licenseNumber).param("excluding", excludingId, java.sql.Types.OTHER)
				.query(Long.class).single() > 0;
	}

	public int setProfessionalActive(UUID id, boolean active) {
		return jdbc.sql("UPDATE clinic_professional SET active = :active, updated_at = now() WHERE id = :id")
				.param("id", id).param("active", active).update();
	}

	private Clinic mapClinic(ResultSet rs, int row) throws SQLException {
		return new Clinic(rs.getString("display_name"), rs.getString("legal_name"), rs.getString("tagline"),
				rs.getString("phone"), rs.getString("email"), rs.getString("address"), rs.getString("city"),
				rs.getString("primary_color"), rs.getString("accent_color"), rs.getString("timezone"),
				rs.getObject("updated_at", OffsetDateTime.class).toInstant());
	}

	private Professional mapProfessional(ResultSet rs, int row) throws SQLException {
		return new Professional(rs.getObject("id", UUID.class), rs.getString("full_name"), rs.getString("title"),
				rs.getString("specialty"), rs.getString("license_number"), rs.getInt("display_order"),
				rs.getBoolean("active"));
	}
}
