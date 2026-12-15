package com.sonrisa.clinical.orthodontics;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.OffsetDateTime;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import com.sonrisa.documents.professional.ProfessionalLookup.Status;
import com.sonrisa.support.ApiClient;
import com.sonrisa.support.SyntheticProfessionalConfig;

import tools.jackson.databind.JsonNode;

/**
 * Orthodontic clinical values through the API (DP-04 rules V1-V16, cases Q2-xx). The clinical choices (lists, scopes,
 * minimums) are configuration pending clinical ratification: with the defaults nothing clinical is decided. Synthetic data only.
 */
class OrthodonticsV20ApiTest extends OrthodonticsTestSupport {

	@AfterEach
	void reset() {
		SyntheticProfessionalConfig.reset();
	}

	private String message(org.springframework.test.web.servlet.ResultActions r) throws Exception {
		return r.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
	}

	@Test
	void aRecordStartsWithFiveEmptyUnconfirmedValuesAndTheTechnicalConfiguration() throws Exception {
		Dentist d = dentist();
		UUID patient = patientWithRecord(d);
		JsonNode state = state(d, patient);
		assertThat(state.get("fields")).hasSize(5);
		assertThat(state.get("confirmedCount").asInt()).isZero();
		assertThat(state.get("pendingKeys")).hasSize(5);
		assertThat(state.get("canWrite").asBoolean()).isTrue();
		assertThat(state.get("canConfirm").asBoolean()).isTrue();
		for (JsonNode f : state.get("fields")) {
			assertThat(f.get("status").asString()).isEqualTo("EMPTY");
			assertThat(f.get("required").asBoolean()).isTrue();
			assertThat(f.get("current").isNull()).isTrue();
		}
		assertThat(state.get("config").get("classOptions").isNull()).as("free text until the clinic defines the list").isTrue();
		assertThat(state.get("config").get("scopeOptions")).isEmpty();
		assertThat(field(d, patient, "skeletal_class").get("allowsNotApplicable").asBoolean()).isTrue();
		assertThat(field(d, patient, "molar_class").get("allowsNotApplicable").asBoolean()).isTrue();
		assertThat(field(d, patient, "orthodontic_diagnosis").get("allowsNotApplicable").asBoolean()).isFalse();
		assertThat(field(d, patient, "involved_teeth").get("allowsScope").asBoolean()).isTrue();
	}

	@Test
	void notApplicableExistsOnlyForTheTwoClasses_Q2_03_Q2_11_Q2_14() throws Exception {
		Dentist d = dentist();
		UUID patient = patientWithRecord(d);
		for (String key : List.of("orthodontic_diagnosis", "involved_teeth", "estimated_treatment_time")) {
			assertThat(message(put(d, patient, key, notApplicable(0, "Completa sintetica", "Breve sintetica"))
					.andExpect(status().isUnprocessableEntity()))).contains("No aplica");
			assertThat(field(d, patient, key).get("status").asString()).isEqualTo("EMPTY");
		}
		for (String key : List.of("skeletal_class", "molar_class")) { // Q2-33: identical on both
			put(d, patient, key, notApplicable(0, "Completa sintetica", "Breve sintetica")).andExpect(status().isOk());
		}
	}

	@Test
	void notApplicableNeedsBothIndependentTexts_Q2_05_Q2_35() throws Exception {
		Dentist d = dentist();
		UUID patient = patientWithRecord(d);
		for (String key : List.of("skeletal_class", "molar_class")) {
			put(d, patient, key, "{\"expectedVersionNo\":0,\"valueKind\":\"NOT_APPLICABLE\"}").andExpect(status().isUnprocessableEntity());
			put(d, patient, key, "{\"expectedVersionNo\":0,\"valueKind\":\"NOT_APPLICABLE\",\"justification\":\"Completa sintetica\"}")
					.andExpect(status().isUnprocessableEntity());
			put(d, patient, key, "{\"expectedVersionNo\":0,\"valueKind\":\"NOT_APPLICABLE\",\"printedJustification\":\"Breve sintetica\"}")
					.andExpect(status().isUnprocessableEntity());
			put(d, patient, key, notApplicable(0, "Completa sintetica", "   ")).andExpect(status().isUnprocessableEntity());
			put(d, patient, key, notApplicable(0, "", "Breve sintetica")).andExpect(status().isUnprocessableEntity());
			assertThat(field(d, patient, key).get("status").asString()).isEqualTo("EMPTY");
		}
	}

	@Test
	void anEmptyValueOrOnlySpacesIsRejected_V3_Q2_02_Q2_04_Q2_13() throws Exception {
		Dentist d = dentist();
		UUID patient = patientWithRecord(d);
		for (String key : List.of("orthodontic_diagnosis", "skeletal_class", "molar_class", "estimated_treatment_time")) {
			put(d, patient, key, text(0, "")).andExpect(status().isUnprocessableEntity());
			put(d, patient, key, text(0, "     ")).andExpect(status().isUnprocessableEntity());
			put(d, patient, key, "{\"expectedVersionNo\":0,\"valueKind\":\"VALUE\"}").andExpect(status().isUnprocessableEntity());
		}
		put(d, patient, "involved_teeth", teeth(0, "[]")).andExpect(status().isUnprocessableEntity());
		put(d, patient, "involved_teeth", "{\"expectedVersionNo\":0,\"valueKind\":\"VALUE\"}").andExpect(status().isUnprocessableEntity());
		assertThat(state(d, patient).get("pendingKeys")).hasSize(5);
	}

	@Test
	void teethAreValidatedAsFdiAndNothingIsInferredFromTheDentition_V6_Q2_12() throws Exception {
		Dentist d = dentist();
		UUID patient = patientWithRecord(d);
		for (String bad : List.of("[19]", "[49]", "[0]", "[86]", "[11,11]", "[11,99]", "[null]")) {
			put(d, patient, "involved_teeth", teeth(0, bad)).andExpect(status().isUnprocessableEntity());
		}
		// permanent and primary pieces are both valid FDI codes; the patient's dentition is not stored, so it is not guessed
		put(d, patient, "involved_teeth", teeth(0, "[11,36,48,51,85]")).andExpect(status().isOk());
	}

	@Test
	void scopeAndPiecesAreExclusiveAndTheScopeIsNotOfferedUntilTheClinicDefinesIt_Q2_10() throws Exception {
		Dentist d = dentist();
		UUID patient = patientWithRecord(d);
		put(d, patient, "involved_teeth", "{\"expectedVersionNo\":0,\"valueKind\":\"SCOPE_GENERALIZED\",\"scopeCode\":\"X\"}")
				.andExpect(status().isUnprocessableEntity());
		put(d, patient, "orthodontic_diagnosis", "{\"expectedVersionNo\":0,\"valueKind\":\"SCOPE_GENERALIZED\",\"scopeCode\":\"X\"}")
				.andExpect(status().isUnprocessableEntity());
		put(d, patient, "orthodontic_diagnosis", "{\"expectedVersionNo\":0,\"valueKind\":\"VALUE\",\"valueText\":\"x\",\"teeth\":[11]}")
				.andExpect(status().isUnprocessableEntity());
		put(d, patient, "estimated_treatment_time", "{\"expectedVersionNo\":0,\"valueKind\":\"VALUE\",\"valueText\":\"x\",\"justification\":\"j\"}")
				.andExpect(status().isUnprocessableEntity());
	}

	@Test
	void textsAreStoredAndReturnedByteForByteAndControlCharactersAreRejected_Q2_37_Q2_38() throws Exception {
		Dentist d = dentist();
		UUID patient = patientWithRecord(d);
		String full = "  Texto  con  DOBLE espacio, MAYÚSCULAS y acentos áéíóú ñ.  ";
		String printed = " Breve   Con Espacios ";
		JsonNode saved = json(put(d, patient, "skeletal_class", notApplicable(0, full, printed)).andExpect(status().isOk())).get("current");
		assertThat(saved.get("justification").asString()).isEqualTo(full);
		assertThat(saved.get("printedJustification").asString()).isEqualTo(printed);
		assertThat(jdbc.sql("SELECT justification FROM clinical_value_version WHERE id = CAST(:id AS uuid)").param("id", saved.get("id").asString())
				.query(String.class).single()).isEqualTo(full);
		for (String bad : List.of("a\u0007b", "a\nb", "a\tb", "a​b", "a\u0000b")) {
			put(d, patient, "molar_class", notApplicable(0, bad, "Breve")).andExpect(status().isUnprocessableEntity());
			put(d, patient, "molar_class", notApplicable(0, "Completa", bad)).andExpect(status().isUnprocessableEntity());
			put(d, patient, "orthodontic_diagnosis", text(0, bad)).andExpect(status().isUnprocessableEntity());
		}
		assertThat(field(d, patient, "molar_class").get("status").asString()).isEqualTo("EMPTY");
	}

	@Test
	void aPrintedExplanationOverTheLimitIsRejectedNeverCutAndARewriteIsAcceptedAsNewValue_Q2_23_Q2_28_Q2_39() throws Exception {
		Dentist d = dentist();
		UUID patient = patientWithRecord(d);
		String max = state(d, patient).get("config").get("printedMaxChars").asString();
		int limit = Integer.parseInt(max);
		String tooLong = "x".repeat(limit + 1);
		assertThat(message(put(d, patient, "skeletal_class", notApplicable(0, "Completa sintetica", tooLong)).andExpect(status().isUnprocessableEntity())))
				.contains("La explicación breve no cabe en el formato; redáctala de nuevo más corta.");
		assertThat(field(d, patient, "skeletal_class").get("status").asString()).as("nothing was stored").isEqualTo("EMPTY");
		put(d, patient, "orthodontic_diagnosis", text(0, "y".repeat(501))).andExpect(status().isUnprocessableEntity());
		String atLimit = "x".repeat(limit);
		JsonNode ok = json(put(d, patient, "skeletal_class", notApplicable(0, "Completa sintetica", atLimit)).andExpect(status().isOk()));
		assertThat(ok.get("current").get("versionNo").asInt()).isEqualTo(1);
		assertThat(ok.get("current").get("printedJustification").asString()).isEqualTo(atLimit);
	}

	@Test
	void editingAConfirmedValueCreatesAPendingVersionAndKeepsTheHistory_Q2_17_Q2_18_Q2_30_Q2_31() throws Exception {
		Dentist d = dentist();
		UUID patient = patientWithRecord(d);
		int v1 = enter(d, patient, "skeletal_class", notApplicable(0, "Completa uno", "Breve uno"));
		confirm(d, patient, "skeletal_class", v1).andExpect(status().isOk());
		assertThat(field(d, patient, "skeletal_class").get("status").asString()).isEqualTo("CONFIRMED");

		// editing only the full text, only the printed text, then switching to a value: each one is a new pending version
		String[] bodies = { notApplicable(1, "Completa dos", "Breve uno"), notApplicable(2, "Completa dos", "Breve dos"),
				text(3, "Texto sintetico de clase") };
		int expected = 1;
		for (String body : bodies) {
			JsonNode f = json(put(d, patient, "skeletal_class", body).andExpect(status().isOk()));
			assertThat(f.get("current").get("versionNo").asInt()).isEqualTo(++expected);
			assertThat(f.get("status").asString()).as("the confirmation is never transferred").isEqualTo("ENTERED");
			assertThat(f.get("current").get("confirmation").isNull()).isTrue();
			if (expected == 4) {
				assertThat(f.get("current").get("justification").isNull()).as("justifications only for No aplica").isTrue();
			}
			confirm(d, patient, "skeletal_class", expected - 1).andExpect(status().isConflict()); // an old version cannot be confirmed
			if (expected < 4) {
				continue;
			}
		}
		JsonNode history = json(d.client().get(base(patient) + "/skeletal_class/history").andExpect(status().isOk()));
		assertThat(history).hasSize(4);
		assertThat(history.get(0).get("versionNo").asInt()).as("newest first").isEqualTo(4);
		assertThat(history.get(3).get("confirmation").isNull()).isFalse();
		assertThat(history.get(3).get("justification").asString()).isEqualTo("Completa uno");
		// and back to No aplica
		put(d, patient, "skeletal_class", notApplicable(4, "Otra completa", "Otra breve")).andExpect(status().isOk());
	}

	@Test
	void identicalContentIsNotANewVersion() throws Exception {
		Dentist d = dentist();
		UUID patient = patientWithRecord(d);
		enter(d, patient, "estimated_treatment_time", text(0, "12 meses"));
		assertThat(message(put(d, patient, "estimated_treatment_time", text(1, "12 meses")).andExpect(status().isUnprocessableEntity())))
				.contains("No hay cambios respecto de la versión vigente.");
	}

	@Test
	void aStaleExpectedVersionIsRefused() throws Exception {
		Dentist d = dentist();
		UUID patient = patientWithRecord(d);
		put(d, patient, "estimated_treatment_time", text(1, "12 meses")).andExpect(status().isConflict());
		enter(d, patient, "estimated_treatment_time", text(0, "12 meses"));
		put(d, patient, "estimated_treatment_time", text(0, "14 meses")).andExpect(status().isConflict());
		put(d, patient, "estimated_treatment_time", "{\"valueKind\":\"VALUE\",\"valueText\":\"14 meses\"}").andExpect(status().isConflict());
	}

	@Test
	void twoSimultaneousEditsOfTheSameVersionLoseNoVersion_Concurrency() throws Exception {
		Dentist a = dentist();
		Dentist b = dentist();
		UUID patient = patientWithRecord(a);
		ExecutorService pool = Executors.newFixedThreadPool(2);
		try {
			CountDownLatch go = new CountDownLatch(1);
			Callable<Integer> one = () -> {
				go.await();
				return put(a, patient, "estimated_treatment_time", text(0, "Texto A")).andReturn().getResponse().getStatus();
			};
			Callable<Integer> two = () -> {
				go.await();
				return put(b, patient, "estimated_treatment_time", text(0, "Texto B")).andReturn().getResponse().getStatus();
			};
			Future<Integer> f1 = pool.submit(one);
			Future<Integer> f2 = pool.submit(two);
			go.countDown();
			List<Integer> codes = List.of(f1.get(), f2.get());
			assertThat(codes).containsExactlyInAnyOrder(200, 409);
		}
		finally {
			pool.shutdownNow();
		}
		assertThat(jdbc.sql("SELECT count(*) FROM clinical_value_version WHERE field_key = 'estimated_treatment_time' AND record_id = (SELECT id FROM clinical_record WHERE patient_id = :p)")
				.param("p", patient).query(Long.class).single()).isEqualTo(1);
	}

	@Test
	void confirmationIsIndividualServerTimedAndIgnoresClientIdentityAndTime_Q2_16_Q2_20() throws Exception {
		Dentist d = dentist();
		UUID patient = patientWithRecord(d);
		int v = enter(d, patient, "estimated_treatment_time", text(0, "12 meses"));
		enter(d, patient, "orthodontic_diagnosis", text(0, "Diagnostico sintetico"));
		// no bulk endpoint exists
		assertThat(d.client().post(base(patient) + "/confirm", "{\"versionNo\":1}").andReturn().getResponse().getStatus()).isBetween(400, 405);
		d.client().post(base(patient) + "/confirm-all", "{}").andExpect(status().is4xxClientError());
		assertThat(state(d, patient).get("confirmedCount").asInt()).isZero();
		confirm(d, patient, "no_such_field", 1).andExpect(status().isNotFound());

		JsonNode confirmed = json(d.client().post(base(patient) + "/estimated_treatment_time/confirm",
				"{\"versionNo\":" + v + ",\"confirmedBy\":\"" + UUID.randomUUID() + "\",\"confirmedAt\":\"2001-01-01T00:00:00Z\"}")
				.andExpect(status().isOk()));
		assertThat(confirmed.get("status").asString()).isEqualTo("CONFIRMED");
		assertThat(state(d, patient).get("confirmedCount").asInt()).as("only that value was confirmed").isEqualTo(1);
		assertThat(field(d, patient, "orthodontic_diagnosis").get("status").asString()).isEqualTo("ENTERED");
		assertThat(jdbc.sql("SELECT confirmed_by FROM clinical_value_confirmation WHERE version_id = CAST(:v AS uuid)")
				.param("v", confirmed.get("current").get("id").asString()).query(UUID.class).single()).isEqualTo(d.id());
		OffsetDateTime at = jdbc.sql("SELECT confirmed_at FROM clinical_value_confirmation WHERE version_id = CAST(:v AS uuid)")
				.param("v", confirmed.get("current").get("id").asString()).query(OffsetDateTime.class).single();
		assertThat(at).isAfter(OffsetDateTime.now().minusMinutes(5));
		confirm(d, patient, "estimated_treatment_time", v).andExpect(status().isConflict());
		confirm(d, patient, "skeletal_class", 1).andExpect(status().isUnprocessableEntity());
	}

	@Test
	void theConfirmationRecordsTheExactContentOfBothTexts_Q2_36() throws Exception {
		Dentist d = dentist();
		UUID patient = patientWithRecord(d);
		int v = enter(d, patient, "molar_class", notApplicable(0, "Completa exacta", "Breve exacta"));
		confirm(d, patient, "molar_class", v).andExpect(status().isOk());
		String expected = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
				.digest(("NOT_APPLICABLE\u001fCompleta exacta\u001fBreve exacta").getBytes(StandardCharsets.UTF_8)));
		assertThat(jdbc.sql("""
				SELECT c.confirmed_content_sha256 FROM clinical_value_confirmation c JOIN clinical_value_version v ON v.id = c.version_id
				WHERE v.field_key = 'molar_class' AND v.record_id = (SELECT id FROM clinical_record WHERE patient_id = :p)""")
				.param("p", patient).query(String.class).single()).isEqualTo(expected);
	}

	@Test
	void aSuggestionFromThePlanIsCalculatedNeverStoredAndUsingItCreatesAnUnconfirmedValue_Q2_15() throws Exception {
		Dentist d = dentist();
		UUID patient = patient();
		UUID record = record(patient, d.id());
		UUID plan = UUID.randomUUID();
		UUID item = UUID.randomUUID();
		jdbc.sql("INSERT INTO treatment_plan (id, record_id, title, created_by) VALUES (:id, :r, 'Plan sintetico', :u)").param("id", plan)
				.param("r", record).param("u", d.id()).update();
		jdbc.sql("INSERT INTO treatment_item (id, plan_id, record_id, seq, description, tooth_code) VALUES (:id, :p, :r, 1, 'Item sintetico', 36)")
				.param("id", item).param("p", plan).param("r", record).update();
		JsonNode teeth = field(d, patient, "involved_teeth");
		assertThat(teeth.get("suggestions")).hasSize(1);
		assertThat(teeth.get("suggestions").get(0).get("source").asString()).isEqualTo("TREATMENT_PLAN");
		assertThat(teeth.get("suggestions").get(0).get("teeth").get(0).asInt()).isEqualTo(36);
		assertThat(teeth.get("status").asString()).as("a suggestion is not a value").isEqualTo("EMPTY");
		assertThat(jdbc.sql("SELECT count(*) FROM clinical_value_version WHERE record_id = :r").param("r", record).query(Long.class).single()).isZero();

		JsonNode used = json(put(d, patient, "involved_teeth", "{\"expectedVersionNo\":0,\"valueKind\":\"VALUE\",\"teeth\":[36],"
				+ "\"action\":\"SUGGESTION_COPIED\",\"sourceRefId\":\"" + item + "\"}").andExpect(status().isOk()));
		assertThat(used.get("status").asString()).isEqualTo("ENTERED");
		assertThat(used.get("current").get("source").asString()).isEqualTo("TREATMENT_PLAN");
		assertThat(used.get("current").get("action").asString()).isEqualTo("SUGGESTION_COPIED");
		// a copied suggestion must be the suggestion; an unknown reference or another field is refused
		put(d, patient, "involved_teeth", "{\"expectedVersionNo\":1,\"valueKind\":\"VALUE\",\"teeth\":[37],\"action\":\"SUGGESTION_COPIED\",\"sourceRefId\":\"" + item + "\"}")
				.andExpect(status().isUnprocessableEntity());
		put(d, patient, "involved_teeth", "{\"expectedVersionNo\":1,\"valueKind\":\"VALUE\",\"teeth\":[37],\"action\":\"SUGGESTION_EDITED\",\"sourceRefId\":\"" + UUID.randomUUID() + "\"}")
				.andExpect(status().isUnprocessableEntity());
		put(d, patient, "estimated_treatment_time", "{\"expectedVersionNo\":0,\"valueKind\":\"VALUE\",\"valueText\":\"x\",\"action\":\"SUGGESTION_COPIED\",\"sourceRefId\":\"" + item + "\"}")
				.andExpect(status().isUnprocessableEntity());
		JsonNode edited = json(put(d, patient, "involved_teeth", "{\"expectedVersionNo\":1,\"valueKind\":\"VALUE\",\"teeth\":[36,37],"
				+ "\"action\":\"SUGGESTION_EDITED\",\"sourceRefId\":\"" + item + "\"}").andExpect(status().isOk()));
		assertThat(edited.get("current").get("action").asString()).isEqualTo("SUGGESTION_EDITED");
		assertThat(edited.get("status").asString()).isEqualTo("ENTERED");
	}

	@Test
	void activeDiagnosesAreOnlyAReferenceAndNeverPrefillTheValue() throws Exception {
		Dentist d = dentist();
		UUID patient = patient();
		UUID record = record(patient, d.id());
		UUID encounter = UUID.randomUUID();
		jdbc.sql("INSERT INTO clinical_encounter (id, record_id, professional_id, reason) VALUES (:id, :r, :u, 'Motivo sintetico')").param("id", encounter)
				.param("r", record).param("u", d.id()).update();
		jdbc.sql("INSERT INTO clinical_diagnosis (id, record_id, encounter_id, description, created_by) VALUES (:id, :r, :e, 'Diagnostico de referencia sintetico', :u)")
				.param("id", UUID.randomUUID()).param("r", record).param("e", encounter).param("u", d.id()).update();
		JsonNode f = field(d, patient, "orthodontic_diagnosis");
		assertThat(f.get("references")).hasSize(1);
		assertThat(f.get("references").get(0).asString()).isEqualTo("Diagnostico de referencia sintetico");
		assertThat(f.get("status").asString()).isEqualTo("EMPTY");
		assertThat(f.get("current").isNull()).isTrue();
		assertThat(f.get("suggestions")).isEmpty();
	}

	@Test
	void anAssistantAndAnAdministratorAreRefusedEverywhere_Q2_21() throws Exception {
		Dentist d = dentist();
		UUID patient = patientWithRecord(d);
		int v = enter(d, patient, "estimated_treatment_time", text(0, "12 meses"));
		for (String role : List.of("ASSISTANT", "ADMIN")) {
			ApiClient other = loggedIn(createUser(role));
			other.get(base(patient)).andExpect(status().isForbidden());
			other.get(base(patient) + "/estimated_treatment_time/history").andExpect(status().isForbidden());
			other.put(base(patient) + "/estimated_treatment_time", text(1, "otro")).andExpect(status().isForbidden());
			other.post(base(patient) + "/estimated_treatment_time/confirm", "{\"versionNo\":" + v + "}").andExpect(status().isForbidden());
		}
		client().get(base(patient)).andExpect(status().is4xxClientError());
		assertThat(field(d, patient, "estimated_treatment_time").get("status").asString()).isEqualTo("ENTERED");
	}

	@Test
	void aDentistWithoutAVerifiedProfessionalLinkCanEnterButNotConfirm_V7_Q2_21() throws Exception {
		Dentist d = dentist();
		UUID patient = patientWithRecord(d);
		int v = enter(d, patient, "estimated_treatment_time", text(0, "12 meses"));
		SyntheticProfessionalConfig.block(d.id(), Status.NOT_LINKED);
		assertThat(state(d, patient).get("canConfirm").asBoolean()).isFalse();
		assertThat(state(d, patient).get("canWrite").asBoolean()).isTrue();
		confirm(d, patient, "estimated_treatment_time", v).andExpect(status().isForbidden());
		assertThat(field(d, patient, "estimated_treatment_time").get("status").asString()).isEqualTo("ENTERED");
		enter(d, patient, "estimated_treatment_time", text(1, "13 meses"));
		SyntheticProfessionalConfig.reset();
		confirm(d, patient, "estimated_treatment_time", 2).andExpect(status().isOk());
	}

	@Test
	void valuesNeverMixBetweenPatientsAndAnotherPatientsDataAnswers404_Q2_22_V8() throws Exception {
		Dentist d = dentist();
		UUID a = patientWithRecord(d);
		UUID b = patientWithRecord(d);
		int v = enter(d, a, "estimated_treatment_time", text(0, "Solo del paciente A"));
		confirm(d, a, "estimated_treatment_time", v).andExpect(status().isOk());
		assertThat(field(d, b, "estimated_treatment_time").get("status").asString()).isEqualTo("EMPTY");
		assertThat(json(d.client().get(base(b) + "/estimated_treatment_time/history").andExpect(status().isOk()))).isEmpty();
		confirm(d, b, "estimated_treatment_time", v).andExpect(status().isUnprocessableEntity());
		// a patient without an open record or that does not exist is 404 on every route
		UUID noRecord = patient();
		d.client().get(base(noRecord)).andExpect(status().isNotFound());
		put(d, noRecord, "estimated_treatment_time", text(0, "x")).andExpect(status().isNotFound());
		confirm(d, noRecord, "estimated_treatment_time", 1).andExpect(status().isNotFound());
		d.client().get(base(noRecord) + "/estimated_treatment_time/history").andExpect(status().isNotFound());
		d.client().get(base(UUID.randomUUID())).andExpect(status().isNotFound());
		d.client().get(base(a) + "/not_a_field/history").andExpect(status().isNotFound());
	}

	@Test
	void auditEventsCarryIdsKeysAndVersionsButNeverClinicalText() throws Exception {
		Dentist d = dentist();
		UUID patient = patientWithRecord(d);
		String secretFull = "TextoClinicoCompletoSecreto";
		String secretPrinted = "TextoImpresoSecreto";
		String secretValue = "ValorClinicoSecreto";
		int v = enter(d, patient, "skeletal_class", notApplicable(0, secretFull, secretPrinted));
		confirm(d, patient, "skeletal_class", v).andExpect(status().isOk());
		enter(d, patient, "orthodontic_diagnosis", text(0, secretValue));
		assertThat(auditCount("CLINICAL_VALUE_ENTERED", d.email())).isEqualTo(2);
		assertThat(auditCount("CLINICAL_VALUE_CONFIRMED", d.email())).isEqualTo(1);
		String details = jdbc.sql("SELECT string_agg(details::text, ' ') FROM audit_event WHERE actor_email = :e AND event_type LIKE 'CLINICAL_VALUE%'")
				.param("e", d.email()).query(String.class).single();
		assertThat(details).contains("fieldKey", "skeletal_class", "versionNo", "recordId", "patientId")
				.doesNotContain(secretFull, secretPrinted, secretValue);
	}

	@Test
	void aRejectedValueLeavesNothingBehind() throws Exception {
		Dentist d = dentist();
		UUID patient = patientWithRecord(d);
		// a rejected value leaves nothing behind, not even a half-written version
		put(d, patient, "skeletal_class", notApplicable(0, "Completa", "x".repeat(500))).andExpect(status().isUnprocessableEntity());
		assertThat(jdbc.sql("SELECT count(*) FROM clinical_value_version WHERE record_id = (SELECT id FROM clinical_record WHERE patient_id = :p)")
				.param("p", patient).query(Long.class).single()).isZero();
		assertThat(auditCount("CLINICAL_VALUE_ENTERED", d.email())).isZero();
	}
}
