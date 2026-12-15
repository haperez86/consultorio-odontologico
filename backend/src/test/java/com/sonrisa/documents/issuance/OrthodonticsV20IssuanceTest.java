package com.sonrisa.documents.issuance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.Import;

import com.sonrisa.support.ApiClient;

import tools.jackson.databind.JsonNode;

/**
 * Issuing a consent whose map declares the five orthodontic data (V20): blocked until every value is confirmed, frozen in a
 * snapshot in the same transaction, printed from that snapshot, and untouched by later edits of the record. The format is a
 * synthetic one; documents of any other format are not affected. Synthetic data only.
 */
@Import(OrthodonticsV20Support.OrthoMaps.class)
class OrthodonticsV20IssuanceTest extends OrthodonticsV20Support {

	private record Case(Actor dentist, UUID patient, String documentId) {
	}

	private Case draft(boolean withRecord) throws Exception {
		Actor dentist = actor("DENTIST");
		String template = orthoTemplate(dentist);
		UUID patient = patient(LocalDate.now().minusYears(35));
		if (withRecord) {
			record(patient, dentist.id());
		}
		String id = createDocument(dentist, patient, template, participantsOf(dentist), 201).get("id").asString();
		return new Case(dentist, patient, id);
	}

	@Test
	void aFormatThatDoesNotDeclareTheFiveDataIsNotAffected() throws Exception {
		Actor dentist = actor("DENTIST");
		UUID patient = patient(LocalDate.now().minusYears(35));
		record(patient, dentist.id());
		String id = createDocument(dentist, patient, plainTemplate(dentist), participantsOf(dentist), 201).get("id").asString();
		JsonNode values = clinicalValues(dentist, id);
		assertThat(values.get("applies").asBoolean()).isFalse();
		assertThat(values.get("ready").asBoolean()).isTrue();
		assertThat(values.get("snapshot").isNull()).isTrue();
		issueBody(dentist, id, 200); // nothing confirmed, nothing asked
		assertThat(snapshotRows(id)).isZero();
		assertThat(clinicalValues(dentist, id).get("applies").asBoolean()).isFalse();
	}

	@Test
	void issuingIsBlockedWhileAnyDataIsMissingOrUnconfirmedAndNothingIsLeftBehind_Q2_02_Q2_04_Q2_08_Q2_13() throws Exception {
		Case c = draft(true);
		JsonNode before = clinicalValues(c.dentist(), c.documentId());
		assertThat(before.get("applies").asBoolean()).isTrue();
		assertThat(before.get("ready").asBoolean()).isFalse();
		assertThat(before.get("missing")).hasSize(5);
		assertThat(before.get("missing").get(0).get("reason").asString()).isEqualTo("EMPTY");

		String message = issueBody(c.dentist(), c.documentId(), 422);
		assertThat(message).contains("Faltan datos clínicos de ortodoncia por confirmar:", "Diagnóstico ortodóncico", "Clase esqueletal", "Clase molar",
				"Dientes comprometidos", "Tiempo estimado de tratamiento");
		assertThat(statuses(UUID.fromString(c.documentId()))).containsExactly("BORRADOR");
		assertThat(snapshotRows(c.documentId())).isZero();
		assertThat(jdbc.sql("SELECT count(*) FROM document_event WHERE document_id = CAST(:d AS uuid) AND event_type = 'ISSUED'").param("d", c.documentId())
				.query(Long.class).single()).isZero();
		assertThat(auditCount("DOCUMENT_CLINICAL_VALUES_BLOCKED", c.dentist().email())).as("the block is audited even though the issuing rolled back").isEqualTo(1);

		// entered but not confirmed (Q2-15, V9): still blocked, and the reason says so
		for (String key : KEYS) {
			enter(c.dentist(), c.patient(), key, valueBody(key, 0, "Texto sintetico de " + key));
		}
		JsonNode entered = clinicalValues(c.dentist(), c.documentId());
		assertThat(entered.get("missing").get(0).get("reason").asString()).isEqualTo("ENTERED");
		issueBody(c.dentist(), c.documentId(), 422);

		// four of five confirmed: only the fifth is named
		for (String key : new String[] { "orthodontic_diagnosis", "skeletal_class", "molar_class", "involved_teeth" }) {
			confirm(c.dentist(), c.patient(), key, 1);
		}
		String last = issueBody(c.dentist(), c.documentId(), 422);
		assertThat(last).contains("Tiempo estimado de tratamiento").doesNotContain("Clase molar").doesNotContain("Diagnóstico");
		assertThat(statuses(UUID.fromString(c.documentId()))).containsExactly("BORRADOR");
		assertThat(snapshotRows(c.documentId())).isZero();
	}

	@Test
	void withTheFiveConfirmedTheDocumentIsIssuedWithItsSnapshotAndPrintsFromIt_Q2_01_Q2_06_Q2_27_Q2_29_Q2_32() throws Exception {
		Case c = draft(true);
		fillAll(c.dentist(), c.patient(), true);
		JsonNode ready = clinicalValues(c.dentist(), c.documentId());
		assertThat(ready.get("ready").asBoolean()).isTrue();
		assertThat(ready.get("values")).hasSize(5);

		issueBody(c.dentist(), c.documentId(), 200);
		assertThat(statuses(UUID.fromString(c.documentId()))).containsExactly("PENDIENTE_FIRMA");
		assertThat(snapshotRows(c.documentId())).isEqualTo(5);
		// the snapshot keeps provenance, authors, both texts and the exact confirmed version
		var skeletal = jdbc.sql("""
				SELECT value_kind, justification, printed_justification, source, confirmed_by, confirmed_content_sha256, snapshot_sha256
				FROM document_clinical_snapshot WHERE document_id = CAST(:d AS uuid) AND field_key = 'skeletal_class'""").param("d", c.documentId())
				.query((rs, n) -> new String[] { rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getString(5), rs.getString(6), rs.getString(7) }).single();
		assertThat(skeletal[0]).isEqualTo("NOT_APPLICABLE");
		assertThat(skeletal[1]).isEqualTo("Justificacion completa sintetica NO IMPRIMIR");
		assertThat(skeletal[2]).isEqualTo("Breve sintetica impresa");
		assertThat(skeletal[3]).isEqualTo("DENTIST_ENTRY");
		assertThat(skeletal[4]).isEqualTo(c.dentist().id().toString());
		assertThat(skeletal[6]).matches("[0-9a-f]{64}");

		// the PDF prints the values, "No aplica" plus ONLY the printed explanation, and no audit metadata
		String pdf = text(download(c.dentist(), c.documentId(), "issued"));
		assertThat(pdf).contains("Texto sintetico de orthodontic_diagnosis", "11, 21", "Texto sintetico de estimated_treatment_time",
				"Texto sintetico de molar_class", "No aplica: Breve sintetica impresa");
		assertThat(pdf).doesNotContain("Justificacion completa", "NO IMPRIMIR", "DENTIST_ENTRY", "CONFIRMED", c.dentist().email(), skeletal[5], skeletal[6],
				c.dentist().id().toString());
		// frozen values are not part of the editable draft values of the document
		assertThat(jdbc.sql("SELECT field_values::text FROM patient_document WHERE id = CAST(:d AS uuid)").param("d", c.documentId()).query(String.class).single())
				.doesNotContain("orthodontic_diagnosis", "skeletal_class", "No aplica");

		JsonNode view = clinicalValues(c.dentist(), c.documentId());
		assertThat(view.get("snapshot").get("entries")).hasSize(5);
		assertThat(view.get("snapshot").get("snapshotSha256").asString()).matches("[0-9a-f]{64}");
		assertThat(view.get("snapshot").get("frozenAt").isNull()).isFalse();
		assertThat(auditCount("DOCUMENT_CLINICAL_SNAPSHOT_FROZEN", c.dentist().email())).isEqualTo(1);
		String details = jdbc.sql("SELECT details::text FROM audit_event WHERE event_type = 'DOCUMENT_CLINICAL_SNAPSHOT_FROZEN' AND details->>'documentId' = :d")
				.param("d", c.documentId()).query(String.class).single();
		assertThat(details).doesNotContain("Texto sintetico", "Justificacion", "Breve sintetica");
	}

	@Test
	void editingTheRecordAfterIssuingChangesNeitherTheDocumentNorItsSnapshot_Q2_19_Q2_34() throws Exception {
		Case c = draft(true);
		fillAll(c.dentist(), c.patient(), true);
		issueBody(c.dentist(), c.documentId(), 200);
		approve(c.dentist(), c.documentId());
		byte[] before = download(c.dentist(), c.documentId(), "issued");
		JsonNode snapshotBefore = clinicalValues(c.dentist(), c.documentId()).get("snapshot");

		enter(c.dentist(), c.patient(), "orthodontic_diagnosis", valueBody("orthodontic_diagnosis", 1, "Otro diagnostico sintetico"));
		enter(c.dentist(), c.patient(), "skeletal_class", naBody(1, "Otra justificacion completa", "Otra breve"));

		assertThat(download(c.dentist(), c.documentId(), "issued")).isEqualTo(before);
		assertThat(clinicalValues(c.dentist(), c.documentId()).get("snapshot")).isEqualTo(snapshotBefore);
		assertThat(approval(c.dentist(), c.documentId()).get("state").asString()).as("the approval still holds").isEqualTo("APPROVED");
		assertThat(snapshotRows(c.documentId())).isEqualTo(5);
	}

	@Test
	void editingAConfirmedValueBlocksTheIssuingUntilItIsConfirmedAgain_Q2_17_Q2_30_Q2_31() throws Exception {
		Case c = draft(true);
		fillAll(c.dentist(), c.patient(), true);
		int v2 = enter(c.dentist(), c.patient(), "skeletal_class", naBody(1, "Justificacion completa sintetica NO IMPRIMIR", "Breve sintetica nueva"));
		assertThat(issueBody(c.dentist(), c.documentId(), 422)).contains("Clase esqueletal");
		assertThat(statuses(UUID.fromString(c.documentId()))).containsExactly("BORRADOR");
		confirm(c.dentist(), c.patient(), "skeletal_class", v2);
		issueBody(c.dentist(), c.documentId(), 200);
		assertThat(text(download(c.dentist(), c.documentId(), "issued"))).contains("No aplica: Breve sintetica nueva").doesNotContain("Breve sintetica impresa");
	}

	@Test
	void aPrintedExplanationThatDoesNotFitItsBlankIsRejectedWithoutCuttingAndNothingIsFrozen_Q2_28_Q2_39() throws Exception {
		Case c = draft(true);
		for (String key : KEYS) {
			if (!"molar_class".equals(key)) {
				confirm(c.dentist(), c.patient(), key, enter(c.dentist(), c.patient(), key, valueBody(key, 0, "Texto sintetico de " + key)));
			}
		}
		// within the configured ceiling but longer than the short blank of the format
		String tooWide = "W".repeat(40);
		int v1 = enter(c.dentist(), c.patient(), "molar_class", naBody(0, "Justificacion completa sintetica", tooWide));
		confirm(c.dentist(), c.patient(), "molar_class", v1);
		String message = issueBody(c.dentist(), c.documentId(), 422);
		assertThat(message).contains("La explicación breve no cabe en el formato; redáctala de nuevo más corta.");
		assertThat(statuses(UUID.fromString(c.documentId()))).containsExactly("BORRADOR");
		assertThat(snapshotRows(c.documentId())).as("the snapshot is rolled back with the issuing").isZero();
		assertThat(jdbc.sql("SELECT count(*) FROM document_event WHERE document_id = CAST(:d AS uuid) AND event_type = 'ISSUED'").param("d", c.documentId()).query(Long.class).single())
				.as("no event of an issuing that did not happen").isZero();

		// rewriting it shorter is a new version that needs its own confirmation; the rejected text left no value
		int v2 = enter(c.dentist(), c.patient(), "molar_class", naBody(1, "Justificacion completa sintetica", "Breve"));
		assertThat(issueBody(c.dentist(), c.documentId(), 422)).contains("Clase molar");
		confirm(c.dentist(), c.patient(), "molar_class", v2);
		issueBody(c.dentist(), c.documentId(), 200);
		assertThat(text(download(c.dentist(), c.documentId(), "issued"))).contains("No aplica: Breve").doesNotContain("WWWWWWWWWW");
	}

	@Test
	void ifTheSnapshotCannotBeWrittenNothingIsIssued() throws Exception {
		Case c = draft(true);
		fillAll(c.dentist(), c.patient(), false);
		// a stray row makes the second write of the same value fail inside the issuing transaction
		UUID version = jdbc.sql("SELECT v.id FROM clinical_value_version v JOIN clinical_record r ON r.id = v.record_id WHERE r.patient_id = :p AND v.field_key = 'molar_class'")
				.param("p", c.patient()).query(UUID.class).single();
		jdbc.sql("""
				INSERT INTO document_clinical_snapshot (id, document_id, field_key, value_kind, value_text, teeth, scope_code, justification,
				       printed_justification, source, confirmed_by, confirmed_at, confirmation_id, source_version_id, confirmed_content_sha256, snapshot_sha256)
				SELECT :id, CAST(:d AS uuid), v.field_key, v.value_kind, v.value_text, v.teeth, v.scope_code, v.justification, v.printed_justification, v.source,
				       k.confirmed_by, k.confirmed_at, k.id, v.id, k.confirmed_content_sha256, repeat('b', 64)
				FROM clinical_value_version v JOIN clinical_value_confirmation k ON k.version_id = v.id WHERE v.id = :v""")
				.param("id", UUID.randomUUID()).param("d", c.documentId()).param("v", version).update();
		c.dentist().client().post("/api/patient-documents/" + c.documentId() + "/issue", "{}").andExpect(status().is5xxServerError());
		assertThat(statuses(UUID.fromString(c.documentId()))).containsExactly("BORRADOR");
		assertThat(snapshotRows(c.documentId())).as("only the stray row: the issuing wrote nothing").isEqualTo(1);
		assertThat(jdbc.sql("SELECT count(*) FROM document_event WHERE document_id = CAST(:d AS uuid) AND event_type = 'ISSUED'").param("d", c.documentId()).query(Long.class).single()).isZero();
		assertThat(jdbc.sql("SELECT unsigned_pdf_file_id IS NULL FROM patient_document WHERE id = CAST(:d AS uuid)").param("d", c.documentId())
				.query(Boolean.class).single()).isTrue();
	}

	@Test
	void aDocumentNeverTakesValuesFromAnotherPatientsRecordOrFromNoRecord_Q2_22() throws Exception {
		Case withValues = draft(true);
		fillAll(withValues.dentist(), withValues.patient(), false);
		// same dentist, another patient with an empty record: the first patient's confirmed values do not count
		Actor dentist = withValues.dentist();
		UUID other = patient(LocalDate.now().minusYears(40));
		record(other, dentist.id());
		String template = orthoTemplate(dentist);
		String otherDoc = createDocument(dentist, other, template, participantsOf(dentist), 201).get("id").asString();
		assertThat(issueBody(dentist, otherDoc, 422)).contains("Faltan datos clínicos de ortodoncia por confirmar:");
		assertThat(snapshotRows(otherDoc)).isZero();
		// a patient without an opened record cannot issue it either (and does not fail with a server error)
		UUID noRecord = patient(LocalDate.now().minusYears(30));
		String doc = createDocument(dentist, noRecord, template, participantsOf(dentist), 201).get("id").asString();
		assertThat(clinicalValues(dentist, doc).get("missing")).hasSize(5);
		assertThat(issueBody(dentist, doc, 422)).contains("Faltan datos clínicos de ortodoncia por confirmar:");
	}

	@Test
	void thePreviewShowsTheConfirmedValuesWithoutFreezingAnything() throws Exception {
		Case c = draft(true);
		for (String key : new String[] { "orthodontic_diagnosis", "involved_teeth" }) {
			confirm(c.dentist(), c.patient(), key, enter(c.dentist(), c.patient(), key, valueBody(key, 0, "Texto sintetico de " + key)));
		}
		enter(c.dentist(), c.patient(), "estimated_treatment_time", valueBody("estimated_treatment_time", 0, "Sin confirmar sintetico"));
		String pdf = text(c.dentist().client().get("/api/patient-documents/" + c.documentId() + "/preview").andExpect(status().isOk()).andReturn()
				.getResponse().getContentAsByteArray());
		assertThat(pdf).contains("Texto sintetico de orthodontic_diagnosis", "11, 21").doesNotContain("Sin confirmar sintetico");
		assertThat(snapshotRows(c.documentId())).isZero();
	}

	@Test
	void theDocumentEndpointNeedsAuthenticationAndDocumentPermissions() throws Exception {
		Case c = draft(true);
		client().get("/api/patient-documents/" + c.documentId() + "/clinical-values").andExpect(status().is4xxClientError());
		ApiClient nobody = loggedIn(createUser());
		nobody.get("/api/patient-documents/" + c.documentId() + "/clinical-values").andExpect(status().isForbidden());
		c.dentist().client().get("/api/patient-documents/" + UUID.randomUUID() + "/clinical-values").andExpect(status().isNotFound());
	}
}
