package com.sonrisa.documents;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DuplicateKeyException;

import com.sonrisa.support.AbstractIntegrationTest;

/**
 * V16 at the SQL level: every rule of the link, the snapshot and the profile hardening is exercised directly against the
 * database, so the guarantees hold even if the application were bypassed. Synthetic data only.
 */
class ProfessionalLinkSchemaIntegrationTest extends AbstractIntegrationTest {

	private static final String HASH = "a".repeat(64);

	private UUID version;
	private UUID template;
	private UUID owner;
	private int position;

	// ---- fixtures ---------------------------------------------------------------------------------------------------

	private UUID user(String... roles) {
		return users.findByEmail(createUser(roles)).orElseThrow().id();
	}

	private UUID profile(String license, boolean active) {
		UUID id = UUID.randomUUID();
		jdbc.sql("""
				INSERT INTO clinic_professional (id, full_name, title, specialty, license_number, active)
				VALUES (:id, :n, 'Dr.', 'Endodoncia', :l, :a)""").param("id", id).param("n", "Profesional Sintetico " + id.toString().substring(0, 4))
				.param("l", license).param("a", active).update();
		return id;
	}

	private String license() {
		return "RP-" + UUID.randomUUID().toString().substring(0, 8);
	}

	private UUID link(UUID user, UUID professional, UUID by) {
		UUID id = UUID.randomUUID();
		jdbc.sql("INSERT INTO app_user_professional_link (id, user_id, professional_id, linked_by) VALUES (:id, :u, :p, :b)")
				.param("id", id).param("u", user).param("p", professional).param("b", by).update();
		return id;
	}

	private void close(UUID link, UUID by, String reason) {
		jdbc.sql("UPDATE app_user_professional_link SET unlinked_at = now(), unlinked_by = :b, unlink_reason = :r WHERE id = :id")
				.param("id", link).param("b", by).param("r", reason).update();
	}

	private static void rejected(Runnable action, String fragment) {
		assertThatThrownBy(action::run).isInstanceOf(DataAccessException.class).hasMessageContaining(fragment);
	}

	private void seedDocumentBase() {
		if (version != null) {
			return;
		}
		owner = user("DENTIST");
		template = UUID.randomUUID();
		jdbc.sql("INSERT INTO document_template (id, code, name, doc_class, created_by) VALUES (:id, :c, 'Plantilla sintetica', 'PROCEDURE_CONSENT', :u)")
				.param("id", template).param("c", "SYN_" + template.toString().substring(0, 8).toUpperCase()).param("u", owner).update();
		UUID file = UUID.randomUUID();
		jdbc.sql("""
				INSERT INTO stored_file (id, storage_key, original_name, content_type, size_bytes, sha256, category, uploaded_by)
				VALUES (:id, :k, 'sintetico.bin', 'application/octet-stream', 10, :h, 'CONSENT_TEMPLATE', :u)""")
				.param("id", file).param("k", UUID.randomUUID()).param("h", HASH).param("u", owner).update();
		version = UUID.randomUUID();
		jdbc.sql("""
				INSERT INTO document_template_version (id, template_id, version_no, original_file_id, original_sha256, content, content_sha256, uploaded_by)
				VALUES (:id, :t, 1, :f, :h, '{"blocks":[]}'::jsonb, :h, :u)""").param("id", version).param("t", template).param("f", file)
				.param("h", HASH).param("u", owner).update();
		jdbc.sql("UPDATE document_template_version SET status = 'IN_REVIEW' WHERE id = :id").param("id", version).update();
		jdbc.sql("UPDATE document_template_version SET status = 'CURRENT', approved_by = :u, approved_at = now() WHERE id = :id")
				.param("u", owner).param("id", version).update();
	}

	/** A document issued by {@code issuer}; each given user is added as a professional participant. */
	private UUID issuedDocument(UUID issuer, UUID... professionalParticipants) {
		seedDocumentBase();
		UUID patient = UUID.randomUUID();
		jdbc.sql("""
				INSERT INTO patient (id, document_type, document_number, document_number_norm, first_name, last_name, name_key,
				                     search_text, birth_date, phone, created_by)
				VALUES (:id, 'CC', :n, :n, 'Paciente', 'Sintetico', 'paciente|sintetico', 'paciente sintetico', DATE '1990-01-01', '3000000000', :u)""")
				.param("id", patient).param("n", "S" + patient.toString().substring(0, 8)).param("u", owner).update();
		UUID doc = UUID.randomUUID();
		jdbc.sql("INSERT INTO patient_document (id, patient_id, template_version_id, created_by, field_values) VALUES (:id, :p, :v, :u, '{}'::jsonb)")
				.param("id", doc).param("p", patient).param("v", version).param("u", issuer).update();
		for (UUID professional : professionalParticipants) {
			jdbc.sql("INSERT INTO document_participant (id, document_id, role, full_name, user_id, required, position) VALUES (:id, :d, 'DENTIST', 'Profesional', :u, true, :pos)")
					.param("id", UUID.randomUUID()).param("d", doc).param("u", professional).param("pos", position++).update();
		}
		jdbc.sql("UPDATE patient_document SET status = 'PENDIENTE_FIRMA', issued_by = :u, issued_at = now(), unsigned_pdf_sha256 = :h WHERE id = :id")
				.param("u", issuer).param("h", HASH).param("id", doc).update();
		return doc;
	}

	private void snapshot(UUID doc, UUID link, UUID professional, UUID user, String license) {
		var p = jdbc.sql("SELECT full_name, title, specialty FROM clinic_professional WHERE id = :id").param("id", professional)
				.query((rs, n) -> new String[] { rs.getString(1), rs.getString(2), rs.getString(3) }).single();
		snapshotValues(doc, link, professional, user, p[0], p[1], p[2], license);
	}

	private void snapshotValues(UUID doc, UUID link, UUID professional, UUID user, String name, String title, String specialty, String license) {
		jdbc.sql("""
				INSERT INTO document_professional_snapshot (document_id, link_id, professional_id, user_id, full_name, title, specialty, license_number, snapshot_sha256)
				VALUES (:d, :l, :p, :u, :n, :t, :s, :lic, repeat('0', 64))""").param("d", doc).param("l", link).param("p", professional)
				.param("u", user).param("n", name).param("t", title).param("s", specialty).param("lic", license).update();
	}

	/** Dentist + profile + current link made by an ADMIN; returns {dentist, profile, link, license}. */
	private Object[] linkedDentist() {
		UUID admin = user("ADMIN");
		UUID dentist = user("DENTIST");
		String license = license();
		UUID prof = profile(license, true);
		return new Object[] { dentist, prof, link(dentist, prof, admin), license, admin };
	}

	// ---- permission --------------------------------------------------------------------------------------------------

	@Test
	void theLinkPermissionBelongsOnlyToAdmin() {
		List<String> roles = jdbc.sql("SELECT role_code FROM app_role_permission WHERE permission_code = 'professional:link'")
				.query(String.class).list();
		assertThat(roles).containsExactly("ADMIN");
	}

	@Test
	void onlyAnEnabledAccountWithThePermissionCanLinkOrUnlink() {
		UUID dentist = user("DENTIST");
		UUID prof = profile(license(), true);
		rejected(() -> link(dentist, prof, user("DENTIST")), "lacks the professional:link permission");
		rejected(() -> link(dentist, prof, user("ASSISTANT")), "lacks the professional:link permission");
		UUID disabledAdmin = user("ADMIN");
		jdbc.sql("UPDATE app_user SET enabled = false WHERE id = :id").param("id", disabledAdmin).update();
		rejected(() -> link(dentist, prof, disabledAdmin), "lacks the professional:link permission");

		UUID admin = user("ADMIN");
		UUID link = link(dentist, prof, admin);
		rejected(() -> close(link, user("DENTIST"), "motivo de prueba"), "lacks the professional:link permission");
		close(link, admin, "motivo de prueba");
	}

	// ---- uniqueness, self-assignment --------------------------------------------------------------------------------

	@Test
	void oneCurrentLinkPerAccountAndPerProfileInBothDirections() {
		UUID admin = user("ADMIN");
		UUID dentist = user("DENTIST");
		UUID otherDentist = user("DENTIST");
		UUID prof = profile(license(), true);
		UUID otherProf = profile(license(), true);
		UUID first = link(dentist, prof, admin);

		assertThatThrownBy(() -> link(dentist, otherProf, admin)).isInstanceOf(DuplicateKeyException.class)
				.hasMessageContaining("link_one_active_per_user");
		assertThatThrownBy(() -> link(otherDentist, prof, admin)).isInstanceOf(DuplicateKeyException.class)
				.hasMessageContaining("link_one_active_per_professional");

		// After closing, both can be linked again; the history keeps both rows.
		close(first, admin, "cambio de perfil");
		link(dentist, otherProf, admin);
		link(otherDentist, prof, admin);
		assertThat(jdbc.sql("SELECT count(*) FROM app_user_professional_link WHERE user_id = :u").param("u", dentist).query(Long.class).single())
				.isEqualTo(2);
	}

	@Test
	void nobodyLinksOrUnlinksTheirOwnAccountButTwoIndependentAccountsOfOnePersonCan() {
		UUID bothRoles = user("ADMIN", "DENTIST");
		UUID prof = profile(license(), true);
		rejected(() -> link(bothRoles, prof, bothRoles), "link_not_self");

		// The same person with two independent accounts (decision 1): the ADMIN account links the DENTIST account.
		UUID adminAccount = user("ADMIN");
		UUID dentistAccount = user("DENTIST");
		UUID link = link(dentistAccount, prof, adminAccount);
		close(link, adminAccount, "cierre de prueba");

		UUID again = link(bothRoles, prof, adminAccount);
		rejected(() -> close(again, bothRoles, "cierre propio"), "unlink_not_self");
	}

	@Test
	void onlyEnabledDentistAccountsAndActiveProfilesCanBeLinked() {
		UUID admin = user("ADMIN");
		UUID prof = profile(license(), true);
		rejected(() -> link(user("ASSISTANT"), prof, admin), "only users with the DENTIST role");
		rejected(() -> link(user("ADMIN"), prof, admin), "only users with the DENTIST role");

		UUID disabled = user("DENTIST");
		jdbc.sql("UPDATE app_user SET enabled = false WHERE id = :id").param("id", disabled).update();
		rejected(() -> link(disabled, prof, admin), "the user must be enabled");

		UUID inactive = profile(license(), false);
		rejected(() -> link(user("DENTIST"), inactive, admin), "the professional profile must be active");
	}

	@Test
	void aLinkIsOnlyClosedWithAReasonNeverEditedNorDeleted() {
		Object[] linked = linkedDentist();
		UUID link = (UUID) linked[2];
		UUID admin = (UUID) linked[4];

		rejected(() -> jdbc.sql("DELETE FROM app_user_professional_link WHERE id = :id").param("id", link).update(), "never deleted");
		rejected(() -> close(link, admin, null), "link_unlink_complete");
		rejected(() -> close(link, admin, "ab"), "link_unlink_complete");
		rejected(() -> jdbc.sql("UPDATE app_user_professional_link SET link_note = 'otra nota' WHERE id = :id").param("id", link).update(),
				"identity of a professional link");
		rejected(() -> jdbc.sql("UPDATE app_user_professional_link SET professional_id = :p WHERE id = :id")
				.param("p", profile(license(), true)).param("id", link).update(), "identity of a professional link");
		rejected(() -> jdbc.sql("UPDATE app_user_professional_link SET unlinked_at = NULL WHERE id = :id").param("id", link).update(),
				"can only be closed");

		close(link, admin, "baja del profesional");
		rejected(() -> close(link, admin, "otro cierre"), "closed professional link cannot be changed");
		rejected(() -> jdbc.sql("UPDATE app_user_professional_link SET unlinked_at = NULL, unlinked_by = NULL, unlink_reason = NULL WHERE id = :id")
				.param("id", link).update(), "closed professional link cannot be changed");
	}

	// ---- duplicate professional registrations -----------------------------------------------------------------------

	@Test
	void activeProfilesCannotShareALicenseButInactiveOnesMay() {
		String license = license();
		UUID first = profile(license, true);
		assertThatThrownBy(() -> profile(license.toLowerCase() + "  ", true)).isInstanceOf(DuplicateKeyException.class)
				.hasMessageContaining("clinic_professional_license_active_uq");
		assertThatThrownBy(() -> profile(" " + license, true)).isInstanceOf(DuplicateKeyException.class);

		UUID inactive = profile(license, false); // allowed: only ACTIVE profiles are unique
		assertThatThrownBy(() -> jdbc.sql("UPDATE clinic_professional SET active = true WHERE id = :id").param("id", inactive).update())
				.isInstanceOf(DuplicateKeyException.class);
		jdbc.sql("UPDATE clinic_professional SET active = false WHERE id = :id").param("id", first).update();
		jdbc.sql("UPDATE clinic_professional SET active = true WHERE id = :id").param("id", inactive).update(); // now it is free

		rejected(() -> profile("   ", true), "clinic_professional_license_not_blank");
		profile(null, true);
		profile(null, true); // profiles without a registration are not constrained
	}

	// ---- snapshot ---------------------------------------------------------------------------------------------------

	@Test
	void aSnapshotOfTheIssuingLinkedProfessionalIsAcceptedAndFingerprintedByTheDatabase() throws Exception {
		Object[] linked = linkedDentist();
		UUID dentist = (UUID) linked[0];
		UUID doc = issuedDocument(dentist, dentist);
		snapshot(doc, (UUID) linked[2], (UUID) linked[1], dentist, (String) linked[3]);

		var row = jdbc.sql("SELECT full_name, title, specialty, license_number, snapshot_sha256 FROM document_professional_snapshot WHERE document_id = :d")
				.param("d", doc).query((rs, n) -> new String[] { rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getString(5) })
				.single();
		String canonical = "document=" + doc + "\nprofessional=" + linked[1] + "\nuser=" + dentist + "\nfull_name=" + row[0] + "\ntitle=" + row[1]
				+ "\nspecialty=" + row[2] + "\nlicense=" + row[3];
		String expected = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(canonical.getBytes(StandardCharsets.UTF_8)));
		assertThat(row[4]).isEqualTo(expected); // computed independently of the database function
	}

	@Test
	void theSnapshotMustBelongToTheIssuerTheCurrentLinkAndTheLiveProfile() {
		Object[] linked = linkedDentist();
		UUID dentist = (UUID) linked[0];
		UUID prof = (UUID) linked[1];
		UUID link = (UUID) linked[2];
		String license = (String) linked[3];

		// not the issuer
		UUID otherDentist = user("DENTIST");
		UUID byOther = issuedDocument(otherDentist);
		rejected(() -> snapshot(byOther, link, prof, dentist, license), "the snapshot user must be the user who issues");

		// a draft is not issued
		UUID doc = issuedDocument(dentist, dentist);
		// invented or stale values
		rejected(() -> snapshotValues(doc, link, prof, dentist, "Nombre Inventado", "Dr.", "Endodoncia", license), "must match the active professional profile");
		rejected(() -> snapshot(doc, link, prof, dentist, "OTRO-REGISTRO"), "must match the active professional profile");
		// the link belongs to someone else / is another profile
		UUID admin = user("ADMIN");
		UUID otherDentistLink = link(otherDentist, profile(license(), true), admin);
		rejected(() -> snapshot(doc, otherDentistLink, prof, dentist, license), "must use the active link");
		rejected(() -> snapshot(doc, UUID.randomUUID(), prof, dentist, license), "must use the active link");
	}

	@Test
	void aSecondProfessionalParticipantIsRejected() {
		Object[] linked = linkedDentist();
		UUID dentist = (UUID) linked[0];
		UUID intruder = user("DENTIST");
		UUID doc = issuedDocument(dentist, dentist, intruder);
		rejected(() -> snapshot(doc, (UUID) linked[2], (UUID) linked[1], dentist, (String) linked[3]),
				"professional participant who is not the issuing professional");
	}

	@Test
	void theSnapshotIsRefusedWhenTheAccountOrLinkOrProfileNoLongerQualify() {
		// closed link
		Object[] a = linkedDentist();
		UUID docA = issuedDocument((UUID) a[0], (UUID) a[0]);
		close((UUID) a[2], (UUID) a[4], "baja antes de emitir");
		rejected(() -> snapshot(docA, (UUID) a[2], (UUID) a[1], (UUID) a[0], (String) a[3]), "must use the active link");

		// account lost the DENTIST role
		Object[] b = linkedDentist();
		UUID docB = issuedDocument((UUID) b[0], (UUID) b[0]);
		jdbc.sql("DELETE FROM app_user_role WHERE user_id = :u AND role_code = 'DENTIST'").param("u", b[0]).update();
		rejected(() -> snapshot(docB, (UUID) b[2], (UUID) b[1], (UUID) b[0], (String) b[3]), "must be enabled and keep the DENTIST role");

		// account disabled
		Object[] c = linkedDentist();
		UUID docC = issuedDocument((UUID) c[0], (UUID) c[0]);
		jdbc.sql("UPDATE app_user SET enabled = false WHERE id = :u").param("u", c[0]).update();
		rejected(() -> snapshot(docC, (UUID) c[2], (UUID) c[1], (UUID) c[0], (String) c[3]), "must be enabled and keep the DENTIST role");

		// profile deactivated
		Object[] d = linkedDentist();
		UUID docD = issuedDocument((UUID) d[0], (UUID) d[0]);
		jdbc.sql("UPDATE clinic_professional SET active = false WHERE id = :p").param("p", d[1]).update();
		rejected(() -> snapshot(docD, (UUID) d[2], (UUID) d[1], (UUID) d[0], (String) d[3]), "must match the active professional profile");
	}

	@Test
	void aSnapshotIsImmutableAndSurvivesLaterChangesToTheLinkAndTheProfile() {
		Object[] linked = linkedDentist();
		UUID dentist = (UUID) linked[0];
		UUID doc = issuedDocument(dentist, dentist);
		snapshot(doc, (UUID) linked[2], (UUID) linked[1], dentist, (String) linked[3]);
		String before = jdbc.sql("SELECT snapshot_sha256 FROM document_professional_snapshot WHERE document_id = :d").param("d", doc)
				.query(String.class).single();

		rejected(() -> jdbc.sql("UPDATE document_professional_snapshot SET full_name = 'Otro' WHERE document_id = :d").param("d", doc).update(), "immutable");
		rejected(() -> jdbc.sql("DELETE FROM document_professional_snapshot WHERE document_id = :d").param("d", doc).update(), "immutable");
		assertThatThrownBy(() -> snapshot(doc, (UUID) linked[2], (UUID) linked[1], dentist, (String) linked[3]))
				.isInstanceOf(DuplicateKeyException.class);

		// The profile may change and the link may be closed afterwards: the issued document keeps its own copy.
		jdbc.sql("UPDATE clinic_professional SET full_name = 'Nombre Nuevo', license_number = 'RP-NUEVO' WHERE id = :p").param("p", linked[1]).update();
		close((UUID) linked[2], (UUID) linked[4], "cambio posterior");
		assertThat(jdbc.sql("SELECT snapshot_sha256 FROM document_professional_snapshot WHERE document_id = :d").param("d", doc)
				.query(String.class).single()).isEqualTo(before);
		assertThat(jdbc.sql("SELECT license_number FROM document_professional_snapshot WHERE document_id = :d").param("d", doc)
				.query(String.class).single()).isEqualTo(linked[3]);
		// and the fingerprint still verifies against the stored values
		assertThat(jdbc.sql("""
				SELECT snapshot_sha256 = professional_snapshot_hash(document_id, professional_id, user_id, full_name, title, specialty, license_number)
				  FROM document_professional_snapshot WHERE document_id = :d""").param("d", doc).query(Boolean.class).single()).isTrue();
		// the closed link and the professional referenced by an issued document cannot disappear
		rejected(() -> jdbc.sql("DELETE FROM app_user_professional_link WHERE id = :id").param("id", linked[2]).update(), "never deleted");
	}

	@Test
	void theCutoverMarkerIsImmutableAndPredatesNewDocuments() {
		Object[] linked = linkedDentist();
		UUID doc = issuedDocument((UUID) linked[0], (UUID) linked[0]);
		assertThat(jdbc.sql("""
				SELECT c.applied_at <= d.issued_at FROM professional_link_cutover c, patient_document d WHERE d.id = :d""")
				.param("d", doc).query(Boolean.class).single()).isTrue();
		rejected(() -> jdbc.sql("UPDATE professional_link_cutover SET applied_at = now() + interval '1 day'").update(), "immutable");
		rejected(() -> jdbc.sql("DELETE FROM professional_link_cutover").update(), "immutable");
		assertThat(jdbc.sql("SELECT count(*) FROM professional_link_cutover").query(Long.class).single()).isEqualTo(1);
	}
}
