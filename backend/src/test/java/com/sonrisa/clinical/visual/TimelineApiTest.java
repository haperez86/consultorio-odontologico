package com.sonrisa.clinical.visual;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.JsonNode;

class TimelineApiTest extends VisualTestSupport {

	private static final String SECRET = "TEXTO-CLINICO-";

	/** Seeds one entry of every timeline type; returns the secrets that must never appear in titles. */
	private List<String> seedEverything(Scenario s) throws Exception {
		String secret = SECRET + uniqueToken();
		UUID user = s.dentist().id();
		jdbc.sql("""
				INSERT INTO clinical_anamnesis (id, record_id, version, chief_complaint, created_by)
				VALUES (:id, :r, 3, :text, :u)""").param("id", UUID.randomUUID()).param("r", s.recordId())
				.param("text", secret).param("u", user).update();
		UUID allergy = UUID.randomUUID();
		jdbc.sql("INSERT INTO clinical_allergy (id, record_id, substance, created_by) VALUES (:id, :r, :text, :u)")
				.param("id", allergy).param("r", s.recordId()).param("text", secret).param("u", user).update();
		jdbc.sql("UPDATE clinical_allergy SET ended_at = now(), ended_by = :u, end_reason = :text WHERE id = :id")
				.param("u", user).param("text", secret).param("id", allergy).update();
		jdbc.sql("INSERT INTO clinical_medication (id, record_id, name, created_by) VALUES (:id, :r, :text, :u)")
				.param("id", UUID.randomUUID()).param("r", s.recordId()).param("text", secret).param("u", user).update();
		finding(s, 16, "O", "CARIES");
		postFinding(s, 16, "M", "CARIES", secret).andExpect(status().isCreated());
		String dx = body(postDiagnosis(s, secret).andExpect(status().isCreated())).get("id").asString();
		s.dentist().client().post(s.base() + "/diagnoses/" + dx + "/revise",
				toJson(map("encounterId", s.encounterId().toString(), "description", secret + "-2")))
				.andExpect(status().isCreated());
		JsonNode plan = body(s.dentist().client().post(s.base() + "/treatment-plans", toJson(map("title", secret,
				"objective", secret, "items", List.of(map("description", secret)))))
				.andExpect(status().isCreated()));
		s.dentist().client().post(s.base() + "/treatment-plans/" + plan.get("id").asString() + "/status",
				"{\"to\":\"CANCELADO\",\"reason\":\"" + secret + "\"}").andExpect(status().isOk());
		jdbc.sql("UPDATE clinical_encounter SET reason = :text, findings = :text WHERE id = :id")
				.param("text", secret).param("id", s.encounterId()).update();
		closeEncounter(s.encounterId(), user);
		jdbc.sql("""
				INSERT INTO clinical_addendum (id, record_id, target_type, target_id, reason, content, created_by)
				VALUES (:id, :r, 'ENCOUNTER', :t, :text, :text, :u)""").param("id", UUID.randomUUID())
				.param("r", s.recordId()).param("t", s.encounterId()).param("text", secret).param("u", user).update();
		return List.of(secret);
	}

	@Test
	void timelineUnionsEveryEntryTypeNewestFirstWithGenericTitles() throws Exception {
		Scenario s = scenario();
		List<String> secrets = seedEverything(s);
		var result = s.dentist().client().get(s.base() + "/timeline?size=50").andExpect(status().isOk());
		String raw = result.andReturn().getResponse().getContentAsString();
		for (String secret : secrets) {
			assertThat(raw).doesNotContain(secret);
		}
		JsonNode page = body(result);
		assertThat(page.get("page").asInt()).isZero();
		assertThat(page.get("size").asInt()).isEqualTo(50);
		JsonNode items = page.get("items");
		assertThat(page.get("totalElements").asLong()).isEqualTo(items.size());

		Set<String> types = new HashSet<>();
		Set<String> titles = new HashSet<>();
		Instant previous = null;
		for (JsonNode item : items) {
			types.add(item.get("type").asString());
			titles.add(item.get("title").asString());
			Instant at = Instant.parse(item.get("at").asString());
			if (previous != null) {
				assertThat(at).isBeforeOrEqualTo(previous);
			}
			previous = at;
			assertThat(item.get("author").get("id").asString()).isEqualTo(s.dentist().id().toString());
			assertThat(item.get("refId").asString()).isNotBlank();
		}
		assertThat(types).containsExactlyInAnyOrder("ENCOUNTER", "ANAMNESIS", "DIAGNOSIS", "FINDING", "PLAN",
				"PLAN_EVENT", "ADDENDUM", "ALLERGY", "MEDICATION");
		assertThat(titles).contains("Evolución cerrada", "Anamnesis v3", "Hallazgo: Caries pieza 16 (O)",
				"Hallazgo: Caries pieza 16 (M)", "Diagnóstico registrado", "Diagnóstico revisado",
				"Plan de tratamiento creado", "Plan de tratamiento cancelado", "Adenda a evolución",
				"Alergia registrada", "Alergia finalizada", "Medicamento registrado");
		// The newest entry is the addendum; the closed encounter comes after the plan events.
		assertThat(items.get(0).get("type").asString()).isEqualTo("ADDENDUM");
		assertThat(items.get(0).get("encounterId").asString()).isEqualTo(s.encounterId().toString());
	}

	@Test
	void timelineIsPaginatedAndFilterable() throws Exception {
		Scenario s = scenario();
		seedEverything(s);
		JsonNode all = body(s.dentist().client().get(s.base() + "/timeline?size=50"));
		long total = all.get("totalElements").asLong();
		assertThat(total).isGreaterThan(5);

		Set<String> seen = new HashSet<>();
		int pages = 0;
		for (int p = 0; ; p++) {
			JsonNode page = body(s.dentist().client().get(s.base() + "/timeline?size=4&page=" + p)
					.andExpect(status().isOk()));
			assertThat(page.get("totalPages").asInt()).isEqualTo((int) ((total + 3) / 4));
			if (page.get("items").isEmpty()) {
				break;
			}
			assertThat(page.get("items").size()).isLessThanOrEqualTo(4);
			for (JsonNode item : page.get("items")) {
				assertThat(seen.add(item.get("type").asString() + item.get("refId").asString()
						+ item.get("title").asString())).isTrue();
			}
			pages++;
		}
		assertThat(seen).hasSize((int) total);
		assertThat(pages).isEqualTo((int) ((total + 3) / 4));

		JsonNode findings = body(s.dentist().client().get(s.base() + "/timeline?types=FINDING&size=50"));
		assertThat(findings.get("totalElements").asLong()).isEqualTo(2);
		findings.get("items").forEach(i -> assertThat(i.get("type").asString()).isEqualTo("FINDING"));
		s.dentist().client().get(s.base() + "/timeline?types=ALLERGY,medication&size=50")
				.andExpect(jsonPath("$.totalElements").value(3));
		s.dentist().client().get(s.base() + "/timeline?types=NOPE").andExpect(status().isBadRequest());
		s.dentist().client().get(s.base() + "/timeline?size=51").andExpect(status().isBadRequest());
		s.dentist().client().get(s.base() + "/timeline?size=0").andExpect(status().isBadRequest());
		s.dentist().client().get(s.base() + "/timeline?page=-1").andExpect(status().isBadRequest());
	}

	@Test
	void timelineBelongsToTheRecordOfTheUrlAndIsAudited() throws Exception {
		Scenario a = scenario();
		seedEverything(a);
		String patientB = createPatient();
		openRecord(patientB, a.dentist().id());
		a.dentist().client().get("/api/patients/" + patientB + "/clinical-record/timeline")
				.andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(0));
		a.dentist().client().get("/api/patients/" + UUID.randomUUID() + "/clinical-record/timeline")
				.andExpect(status().isNotFound());
		String noRecord = createPatient();
		a.dentist().client().get("/api/patients/" + noRecord + "/clinical-record/timeline")
				.andExpect(status().isNotFound());

		long before = auditCount("CLINICAL_RECORD_VIEWED", a.dentist().email());
		a.dentist().client().get(a.base() + "/timeline").andExpect(status().isOk());
		assertThat(auditCount("CLINICAL_RECORD_VIEWED", a.dentist().email())).isEqualTo(before + 1);
		assertThat(auditDetailsContaining(SECRET)).isZero();
	}

	@Test
	void inactivePatientTimelineStaysReadable() throws Exception {
		Scenario s = scenario();
		finding(s, 16, "O", "CARIES");
		deactivatePatient(s.patientId());
		s.dentist().client().get(s.base() + "/timeline").andExpect(status().isOk())
				.andExpect(jsonPath("$.totalElements").value(2));
	}
}
