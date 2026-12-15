package com.sonrisa.clinical.orthodontics;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;

import com.sonrisa.support.AbstractIntegrationTest;

/**
 * Database guarantees of V20: three append-only structures, a confirmation tied to ONE exact version by relations and by a
 * content hash, and a snapshot that can only copy a confirmed version while its document is still being issued.
 * Synthetic data only.
 */
class OrthodonticsV20SchemaTest extends AbstractIntegrationTest {

	private static final String HASH = "a".repeat(64);

	private UUID user;
	private UUID patient;
	private UUID record;

	private void seed() {
		user = users.findByEmail(createUser("DENTIST")).orElseThrow().id();
		patient = UUID.randomUUID();
		jdbc.sql("""
				INSERT INTO patient (id, document_type, document_number, document_number_norm, first_name, last_name, name_key,
				                     search_text, birth_date, phone, created_by)
				VALUES (:id, 'CC', :n, :n, 'Paciente', 'Sintetico', 'paciente|sintetico', 'paciente sintetico', DATE '1990-01-01', '3000000000', :u)""")
				.param("id", patient).param("n", "S" + patient.toString().substring(0, 8)).param("u", user).update();
		record = UUID.randomUUID();
		jdbc.sql("INSERT INTO clinical_record (id, patient_id, opened_by) VALUES (:id, :p, :u)").param("id", record).param("p", patient)
				.param("u", user).update();
	}

	private UUID draftDocument(UUID recordId) {
		return draftDocument(recordId, patient);
	}

	private UUID draftDocument(UUID recordId, UUID owner) {
		UUID template = UUID.randomUUID();
		jdbc.sql("INSERT INTO document_template (id, code, name, doc_class, created_by) VALUES (:id, :c, 'Plantilla sintetica', 'PROCEDURE_CONSENT', :u)")
				.param("id", template).param("c", "SCH_" + template.toString().substring(0, 8).toUpperCase()).param("u", user).update();
		UUID file = UUID.randomUUID();
		jdbc.sql("""
				INSERT INTO stored_file (id, storage_key, original_name, content_type, size_bytes, sha256, category, uploaded_by)
				VALUES (:id, :k, 'sintetico.bin', 'application/octet-stream', 10, :h, 'CONSENT_TEMPLATE', :u)""").param("id", file)
				.param("k", UUID.randomUUID()).param("h", HASH).param("u", user).update();
		UUID version = UUID.randomUUID();
		jdbc.sql("""
				INSERT INTO document_template_version (id, template_id, version_no, original_file_id, original_sha256, content, content_sha256, uploaded_by)
				VALUES (:id, :t, 1, :f, :h, '{"blocks":[]}'::jsonb, :h, :u)""").param("id", version).param("t", template).param("f", file)
				.param("h", HASH).param("u", user).update();
		jdbc.sql("UPDATE document_template_version SET status = 'IN_REVIEW' WHERE id = :id").param("id", version).update();
		jdbc.sql("UPDATE document_template_version SET status = 'CURRENT', approved_by = :u, approved_at = now() WHERE id = :id")
				.param("u", user).param("id", version).update();
		UUID document = UUID.randomUUID();
		jdbc.sql("INSERT INTO patient_document (id, patient_id, record_id, template_version_id, created_by) VALUES (:id, :p, :r, :v, :u)")
				.param("id", document).param("p", owner).param("r", recordId).param("v", version).param("u", user).update();
		return document;
	}

	/** Version of {@code key}; the caller says which columns the kind needs. */
	private UUID version(String key, int no, UUID supersedes, String kind, String text, String teeth, String full, String printed) {
		UUID id = UUID.randomUUID();
		jdbc.sql("""
				INSERT INTO clinical_value_version (id, record_id, field_key, version_no, value_kind, value_text, teeth, justification,
				       printed_justification, source, action, supersedes_id, entered_by)
				VALUES (:id, :r, :k, :n, :kind, :text, CAST(:teeth AS smallint[]), :j, :p, 'DENTIST_ENTRY', 'TYPED', :s, :u)""")
				.param("id", id).param("r", record).param("k", key).param("n", no).param("kind", kind).param("text", text, java.sql.Types.VARCHAR)
				.param("teeth", teeth, java.sql.Types.VARCHAR).param("j", full, java.sql.Types.VARCHAR).param("p", printed, java.sql.Types.VARCHAR)
				.param("s", supersedes, java.sql.Types.OTHER).param("u", user).update();
		return id;
	}

	private UUID textVersion(String key, int no, UUID supersedes) {
		return version(key, no, supersedes, "VALUE", "Texto sintetico " + no, null, null, null);
	}

	private UUID confirmation(UUID version) {
		UUID id = UUID.randomUUID();
		jdbc.sql("""
				INSERT INTO clinical_value_confirmation (id, version_id, record_id, field_key, version_no, confirmed_by, confirmed_content_sha256)
				SELECT :id, v.id, v.record_id, v.field_key, v.version_no, :u, orthodontic_content_sha256(v.value_kind, v.justification, v.printed_justification)
				FROM clinical_value_version v WHERE v.id = :v""").param("id", id).param("u", user).param("v", version).update();
		return id;
	}

	private UUID snapshot(UUID document, UUID version, UUID confirmation) {
		UUID id = UUID.randomUUID();
		jdbc.sql("""
				INSERT INTO document_clinical_snapshot (id, document_id, field_key, value_kind, value_text, teeth, scope_code, justification,
				       printed_justification, source, confirmed_by, confirmed_at, confirmation_id, source_version_id, confirmed_content_sha256, snapshot_sha256)
				SELECT :id, :d, v.field_key, v.value_kind, v.value_text, v.teeth, v.scope_code, v.justification, v.printed_justification, v.source,
				       c.confirmed_by, c.confirmed_at, c.id, v.id, c.confirmed_content_sha256, :h
				FROM clinical_value_version v JOIN clinical_value_confirmation c ON c.id = :c WHERE v.id = :v""")
				.param("id", id).param("d", document).param("h", HASH).param("c", confirmation).param("v", version).update();
		return id;
	}

	@Test
	void theThreeStructuresAreAppendOnly() {
		seed();
		UUID document = draftDocument(record);
		UUID v = textVersion("estimated_treatment_time", 1, null);
		UUID c = confirmation(v);
		UUID s = snapshot(document, v, c);
		for (String[] table : new String[][] { { "clinical_value_version", "id", v.toString() },
				{ "clinical_value_confirmation", "id", c.toString() }, { "document_clinical_snapshot", "id", s.toString() } }) {
			assertThatThrownBy(() -> jdbc.sql("UPDATE " + table[0] + " SET " + (table[0].equals("clinical_value_confirmation") ? "confirmed_by = confirmed_by"
					: "field_key = field_key") + " WHERE id = CAST(:i AS uuid)").param("i", table[2]).update()).as("update " + table[0])
					.hasMessageContaining("never changed or deleted");
			assertThatThrownBy(() -> jdbc.sql("DELETE FROM " + table[0] + " WHERE id = CAST(:i AS uuid)").param("i", table[2]).update())
					.as("delete " + table[0]).hasMessageContaining("never changed or deleted");
			assertThatThrownBy(() -> jdbc.sql("TRUNCATE " + table[0] + " CASCADE").update()).as("truncate " + table[0])
					.hasMessageContaining("never truncated");
		}
		assertThat(jdbc.sql("SELECT count(*) FROM clinical_value_version WHERE record_id = :r").param("r", record).query(Long.class).single()).isEqualTo(1);
	}

	@Test
	void theValueRulesAreEnforcedByTheDatabaseToo() {
		seed();
		String[][] invalid = {
				// kind, key, text, teeth, full, printed
				{ "NOT_APPLICABLE", "orthodontic_diagnosis", null, null, "c", "b" },
				{ "NOT_APPLICABLE", "involved_teeth", null, null, "c", "b" },
				{ "NOT_APPLICABLE", "estimated_treatment_time", null, null, "c", "b" },
				{ "NOT_APPLICABLE", "skeletal_class", null, null, "c", null },
				{ "NOT_APPLICABLE", "skeletal_class", null, null, null, "b" },
				{ "NOT_APPLICABLE", "molar_class", null, null, "  ", "b" },
				{ "NOT_APPLICABLE", "molar_class", null, null, "c", " " },
				{ "NOT_APPLICABLE", "molar_class", "valor", null, "c", "b" },
				{ "VALUE", "skeletal_class", "x", null, "c", "b" },
				{ "VALUE", "skeletal_class", null, null, null, null },
				{ "VALUE", "skeletal_class", "   ", null, null, null },
				{ "VALUE", "skeletal_class", "x", "{11}", null, null },
				{ "VALUE", "involved_teeth", null, null, null, null },
				{ "VALUE", "involved_teeth", null, "{19}", null, null },
				{ "VALUE", "involved_teeth", null, "{11,11}", null, null },
				{ "VALUE", "involved_teeth", null, "{}", null, null },
				{ "VALUE", "involved_teeth", "texto", "{11}", null, null },
				{ "SCOPE_GENERALIZED", "skeletal_class", null, null, null, null },
				{ "OTRO", "skeletal_class", "x", null, null, null },
				{ "VALUE", "otro_campo", "x", null, null, null } };
		int n = 0;
		for (String[] row : invalid) {
			n++;
			int no = n;
			assertThatThrownBy(() -> version(row[1], 1 + no * 0, null, row[0], row[2], row[3], row[4], row[5])).as(String.join("|", java.util.Arrays.stream(row).map(String::valueOf).toList()))
					.isInstanceOf(DataIntegrityViolationException.class);
		}
		// scope: only for the teeth involved, never with pieces
		assertThatThrownBy(() -> jdbc.sql("""
				INSERT INTO clinical_value_version (id, record_id, field_key, version_no, value_kind, scope_code, source, action, entered_by)
				VALUES (:id, :r, 'molar_class', 1, 'SCOPE_GENERALIZED', 'X', 'DENTIST_ENTRY', 'TYPED', :u)""").param("id", UUID.randomUUID())
				.param("r", record).param("u", user).update()).isInstanceOf(DataIntegrityViolationException.class);
		assertThatThrownBy(() -> jdbc.sql("""
				INSERT INTO clinical_value_version (id, record_id, field_key, version_no, value_kind, value_text, source, action, entered_by)
				VALUES (:id, :r, 'molar_class', 1, 'VALUE', 'x', 'DENTIST_ENTRY', 'SUGGESTION_COPIED', :u)""").param("id", UUID.randomUUID())
				.param("r", record).param("u", user).update()).as("provenance is coherent with the action").isInstanceOf(DataIntegrityViolationException.class);
		// and the valid shapes are accepted
		version("skeletal_class", 1, null, "NOT_APPLICABLE", null, null, "Completa", "Breve");
		UUID teeth = version("involved_teeth", 1, null, "VALUE", null, "{11,36,85}", null, null);
		jdbc.sql("""
				INSERT INTO clinical_value_version (id, record_id, field_key, version_no, value_kind, scope_code, source, action, supersedes_id, entered_by)
				VALUES (:id, :r, 'involved_teeth', 2, 'SCOPE_GENERALIZED', 'X', 'DENTIST_ENTRY', 'TYPED', :s, :u)""").param("id", UUID.randomUUID())
				.param("r", record).param("s", teeth).param("u", user).update();
	}

	@Test
	void aVersionNumberIsUniqueAndAVersionContinuesThePreviousOneOfTheSameValue() {
		seed();
		UUID v1 = textVersion("estimated_treatment_time", 1, null);
		assertThatThrownBy(() -> textVersion("estimated_treatment_time", 1, null)).isInstanceOf(DataIntegrityViolationException.class);
		assertThatThrownBy(() -> textVersion("estimated_treatment_time", 2, null)).as("a later version names its predecessor").hasMessageContaining("previous version");
		assertThatThrownBy(() -> textVersion("estimated_treatment_time", 3, v1)).as("no gaps").hasMessageContaining("previous version");
		UUID otherValue = textVersion("molar_class", 1, null);
		assertThatThrownBy(() -> textVersion("estimated_treatment_time", 2, otherValue)).as("not the predecessor of another value")
				.hasMessageContaining("previous version");
		assertThatThrownBy(() -> textVersion("orthodontic_diagnosis", 1, v1)).hasMessageContaining("no predecessor");
		UUID v2 = textVersion("estimated_treatment_time", 2, v1);
		assertThatThrownBy(() -> textVersion("estimated_treatment_time", 3, v1)).as("a version has one successor").isInstanceOf(DataIntegrityViolationException.class);
		assertThat(v2).isNotNull();
	}

	@Test
	void aConfirmationIsTiedToOneExactVersionAndItsContent() {
		seed();
		UUID v1 = version("skeletal_class", 1, null, "NOT_APPLICABLE", null, null, "Completa", "Breve");
		// a wrong version number / record / key / hash for that version is refused by the composite relation or the hash trigger
		String insert = """
				INSERT INTO clinical_value_confirmation (id, version_id, record_id, field_key, version_no, confirmed_by, confirmed_content_sha256)
				VALUES (:id, :v, :r, :k, :n, :u, :h)""";
		String good = jdbc.sql("SELECT orthodontic_content_sha256('NOT_APPLICABLE', 'Completa', 'Breve')").query(String.class).single();
		assertThatThrownBy(() -> jdbc.sql(insert).param("id", UUID.randomUUID()).param("v", v1).param("r", record).param("k", "skeletal_class")
				.param("n", 2).param("u", user).param("h", good).update()).as("wrong version number").isInstanceOf(DataIntegrityViolationException.class);
		assertThatThrownBy(() -> jdbc.sql(insert).param("id", UUID.randomUUID()).param("v", v1).param("r", record).param("k", "molar_class")
				.param("n", 1).param("u", user).param("h", good).update()).as("wrong field").isInstanceOf(DataIntegrityViolationException.class);
		UUID otherRecord = UUID.randomUUID();
		UUID otherPatient = UUID.randomUUID();
		jdbc.sql("""
				INSERT INTO patient (id, document_type, document_number, document_number_norm, first_name, last_name, name_key,
				                     search_text, birth_date, phone, created_by)
				VALUES (:id, 'CC', :n, :n, 'Otro', 'Sintetico', 'otro|sintetico', 'otro sintetico', DATE '1990-01-01', '3000000000', :u)""")
				.param("id", otherPatient).param("n", "T" + otherPatient.toString().substring(0, 8)).param("u", user).update();
		jdbc.sql("INSERT INTO clinical_record (id, patient_id, opened_by) VALUES (:id, :p, :u)").param("id", otherRecord).param("p", otherPatient)
				.param("u", user).update();
		assertThatThrownBy(() -> jdbc.sql(insert).param("id", UUID.randomUUID()).param("v", v1).param("r", otherRecord).param("k", "skeletal_class")
				.param("n", 1).param("u", user).param("h", good).update()).as("a version of another record").isInstanceOf(DataIntegrityViolationException.class);
		for (String wrong : List.of(HASH, jdbc.sql("SELECT orthodontic_content_sha256('NOT_APPLICABLE', 'Completa', 'Otra')").query(String.class).single(),
				jdbc.sql("SELECT orthodontic_content_sha256('VALUE', 'Completa', 'Breve')").query(String.class).single())) {
			assertThatThrownBy(() -> jdbc.sql(insert).param("id", UUID.randomUUID()).param("v", v1).param("r", record).param("k", "skeletal_class")
					.param("n", 1).param("u", user).param("h", wrong).update()).as("content that is not the version's").hasMessageContaining("confirmed content");
		}
		jdbc.sql(insert).param("id", UUID.randomUUID()).param("v", v1).param("r", record).param("k", "skeletal_class").param("n", 1).param("u", user)
				.param("h", good).update();
		assertThatThrownBy(() -> confirmation(v1)).as("one confirmation per version").isInstanceOf(DataIntegrityViolationException.class);
		// the confirmation time is the server's
		assertThat(jdbc.sql("SELECT confirmed_at >= now() - interval '1 minute' FROM clinical_value_confirmation WHERE version_id = :v").param("v", v1)
				.query(Boolean.class).single()).isTrue();
	}

	@Test
	void onlyTheVersionInForceCanBeConfirmedAndANewVersionStartsUnconfirmed() {
		seed();
		UUID v1 = textVersion("estimated_treatment_time", 1, null);
		confirmation(v1);
		UUID v2 = textVersion("estimated_treatment_time", 2, v1);
		assertThat(jdbc.sql("SELECT status FROM clinical_value_current WHERE record_id = :r AND field_key = 'estimated_treatment_time'").param("r", record)
				.query(String.class).single()).as("the confirmation is not transferred").isEqualTo("ENTERED");
		UUID v3 = textVersion("estimated_treatment_time", 3, v2);
		assertThatThrownBy(() -> confirmation(v2)).as("a superseded version cannot be confirmed").hasMessageContaining("only the version in force");
		confirmation(v3);
		assertThat(jdbc.sql("SELECT status || ':' || version_no FROM clinical_value_current WHERE record_id = :r AND field_key = 'estimated_treatment_time'")
				.param("r", record).query(String.class).single()).isEqualTo("CONFIRMED:3");
		textVersion("molar_class", 1, null);
		assertThat(jdbc.sql("SELECT count(*) FROM clinical_value_current WHERE record_id = :r").param("r", record).query(Long.class).single())
				.as("one row per value: the latest version").isEqualTo(2);
	}

	@Test
	void aSnapshotCopiesOnlyAConfirmedVersionOfThatRecordWhileTheDocumentIsBeingIssued() {
		seed();
		UUID document = draftDocument(record);
		UUID unconfirmed = textVersion("molar_class", 1, null);
		UUID other = textVersion("estimated_treatment_time", 1, null);
		UUID otherConfirmation = confirmation(other);
		// an unconfirmed version, or a confirmation that belongs to another version, cannot be copied
		assertThatThrownBy(() -> snapshot(document, unconfirmed, otherConfirmation)).isInstanceOf(DataIntegrityViolationException.class);
		assertThatThrownBy(() -> jdbc.sql("""
				INSERT INTO document_clinical_snapshot (id, document_id, field_key, value_kind, value_text, source, confirmed_by, confirmed_at,
				       confirmation_id, source_version_id, confirmed_content_sha256, snapshot_sha256)
				VALUES (:id, :d, 'molar_class', 'VALUE', 'x', 'DENTIST_ENTRY', :u, now(), :c, :v, :h, :h)""").param("id", UUID.randomUUID())
				.param("d", document).param("u", user).param("c", UUID.randomUUID()).param("v", unconfirmed).param("h", HASH).update())
				.isInstanceOf(DataIntegrityViolationException.class);
		UUID s = snapshot(document, other, otherConfirmation);
		assertThat(s).isNotNull();
		assertThatThrownBy(() -> snapshot(document, other, otherConfirmation)).as("one row per value and document").isInstanceOf(DataIntegrityViolationException.class);
		// the copy must be faithful and carry the confirmation of that version
		UUID second = draftDocument(record);
		assertThatThrownBy(() -> jdbc.sql("""
				INSERT INTO document_clinical_snapshot (id, document_id, field_key, value_kind, value_text, source, confirmed_by, confirmed_at,
				       confirmation_id, source_version_id, confirmed_content_sha256, snapshot_sha256)
				SELECT :id, :d, v.field_key, v.value_kind, 'OTRO TEXTO', v.source, c.confirmed_by, c.confirmed_at, c.id, v.id, c.confirmed_content_sha256, :h
				FROM clinical_value_version v JOIN clinical_value_confirmation c ON c.version_id = v.id WHERE v.id = :v""")
				.param("id", UUID.randomUUID()).param("d", second).param("h", HASH).param("v", other).update()).hasMessageContaining("copy the confirmed version exactly");
		assertThatThrownBy(() -> jdbc.sql("""
				INSERT INTO document_clinical_snapshot (id, document_id, field_key, value_kind, value_text, source, confirmed_by, confirmed_at,
				       confirmation_id, source_version_id, confirmed_content_sha256, snapshot_sha256)
				SELECT :id, :d, v.field_key, v.value_kind, v.value_text, v.source, c.confirmed_by, now() - interval '1 day', c.id, v.id, c.confirmed_content_sha256, :h
				FROM clinical_value_version v JOIN clinical_value_confirmation c ON c.version_id = v.id WHERE v.id = :v""")
				.param("id", UUID.randomUUID()).param("d", second).param("h", HASH).param("v", other).update()).hasMessageContaining("confirmation of that version");
		// a value superseded after its confirmation is no longer the one in force
		UUID next = textVersion("estimated_treatment_time", 2, other);
		assertThat(next).isNotNull();
		assertThatThrownBy(() -> snapshot(second, other, otherConfirmation)).hasMessageContaining("value in force");
	}

	@Test
	void aSnapshotBelongsToTheRecordOfItsDocumentAndNeverToAnIssuedDocument() {
		seed();
		UUID v = textVersion("estimated_treatment_time", 1, null);
		UUID c = confirmation(v);
		// a document of another record
		UUID otherPatient = UUID.randomUUID();
		jdbc.sql("""
				INSERT INTO patient (id, document_type, document_number, document_number_norm, first_name, last_name, name_key,
				                     search_text, birth_date, phone, created_by)
				VALUES (:id, 'CC', :n, :n, 'Otro', 'Sintetico', 'otro|sintetico', 'otro sintetico', DATE '1990-01-01', '3000000000', :u)""")
				.param("id", otherPatient).param("n", "U" + otherPatient.toString().substring(0, 8)).param("u", user).update();
		UUID otherRecord = UUID.randomUUID();
		jdbc.sql("INSERT INTO clinical_record (id, patient_id, opened_by) VALUES (:id, :p, :u)").param("id", otherRecord).param("p", otherPatient)
				.param("u", user).update();
		UUID doc = draftDocument(otherRecord, otherPatient);
		assertThatThrownBy(() -> snapshot(doc, v, c)).hasMessageContaining("does not belong to the clinical record");
		// a document without a record, and an issued document, cannot receive one
		UUID noRecord = draftDocument(null);
		assertThatThrownBy(() -> snapshot(noRecord, v, c)).hasMessageContaining("does not belong to the clinical record");
		UUID own = draftDocument(record);
		jdbc.sql("UPDATE patient_document SET status = 'PENDIENTE_FIRMA', issued_by = :u, issued_at = now(), unsigned_pdf_sha256 = :h WHERE id = :id")
				.param("u", user).param("h", HASH).param("id", own).update();
		assertThatThrownBy(() -> snapshot(own, v, c)).hasMessageContaining("only while the document is being issued");
	}
}
