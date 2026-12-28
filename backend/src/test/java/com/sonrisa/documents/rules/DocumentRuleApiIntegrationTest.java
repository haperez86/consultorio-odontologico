package com.sonrisa.documents.rules;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.sonrisa.support.AbstractIntegrationTest;
import com.sonrisa.support.ApiClient;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Service/template matrix (RF-057), patient-profile rules (RF-058) and the resolution of the document set. Synthetic data only. */
class DocumentRuleApiIntegrationTest extends AbstractIntegrationTest {

	private static final JsonMapper JSON = JsonMapper.builder().build();
	private static final String HASH = "a".repeat(64);

	private UUID owner;
	private UUID serviceA;
	private UUID serviceB;
	private UUID consent;     // T1, has a CURRENT version
	private UUID anesthesia;  // T2, has a CURRENT version
	private UUID draftOnly;   // T3, no CURRENT version
	private UUID pediatric;   // T4
	private UUID chronic;     // T5

	@BeforeEach
	void seed() {
		// The schema is shared by the tests of this context and rules are never deleted: retire what earlier tests left.
		jdbc.sql("UPDATE procedure_document_rule SET active = false WHERE active").update();
		owner = users.findByEmail(createUser("DENTIST")).orElseThrow().id();
		List<UUID> services = jdbc.sql("SELECT id FROM service WHERE active ORDER BY name_key LIMIT 2").query(UUID.class).list();
		serviceA = services.get(0);
		serviceB = services.get(1);
		consent = template("CONSENT", true);
		anesthesia = template("ANESTHESIA", true, "OTHER");
		draftOnly = template("DRAFTONLY", false);
		pediatric = template("PEDIATRIC", true, "OTHER");
		chronic = template("CHRONIC", true, "OTHER");
	}

	private UUID template(String prefix, boolean withCurrent) {
		return template(prefix, withCurrent, "PROCEDURE_CONSENT");
	}

	private UUID template(String prefix, boolean withCurrent, String docClass) {
		UUID id = UUID.randomUUID();
		jdbc.sql("INSERT INTO document_template (id, code, name, doc_class, created_by) VALUES (:id, :c, :n, :class, :u)")
				.param("id", id).param("c", prefix + "_" + id.toString().substring(0, 8).toUpperCase())
				.param("n", "Plantilla sintetica " + prefix).param("class", docClass).param("u", owner).update();
		UUID file = UUID.randomUUID();
		jdbc.sql("""
				INSERT INTO stored_file (id, storage_key, original_name, content_type, size_bytes, sha256, category, uploaded_by)
				VALUES (:id, :k, 's.bin', 'application/octet-stream', 10, :h, 'CONSENT_TEMPLATE', :u)
				""").param("id", file).param("k", UUID.randomUUID()).param("h", HASH).param("u", owner).update();
		UUID version = UUID.randomUUID();
		jdbc.sql("""
				INSERT INTO document_template_version (id, template_id, version_no, original_file_id, original_sha256, content,
				                                       content_sha256, uploaded_by)
				VALUES (:id, :t, 1, :f, :h, '{"blocks":[]}'::jsonb, :h, :u)
				""").param("id", version).param("t", id).param("f", file).param("h", HASH).param("u", owner).update();
		if (withCurrent) {
			jdbc.sql("UPDATE document_template_version SET status = 'IN_REVIEW' WHERE id = :id").param("id", version).update();
			jdbc.sql("UPDATE document_template_version SET status = 'CURRENT', approved_by = :u, approved_at = now() WHERE id = :id")
					.param("u", owner).param("id", version).update();
		}
		return id;
	}

	private UUID patient(LocalDate birth) {
		UUID id = UUID.randomUUID();
		jdbc.sql("""
				INSERT INTO patient (id, document_type, document_number, document_number_norm, first_name, last_name,
				                     name_key, search_text, birth_date, phone, created_by)
				VALUES (:id, 'CC', :n, :n, 'Paciente', 'Sintetico', 'paciente|sintetico', 'paciente sintetico', :b, '3000000000', :u)
				""").param("id", id).param("n", "R" + id.toString().substring(0, 8)).param("b", birth).param("u", owner).update();
		return id;
	}

	/** Records an anamnesis whose systemic conditions are synthetic; only the yes/no result may ever surface. */
	private void anamnesis(UUID patient, String... conditions) {
		UUID record = UUID.randomUUID();
		jdbc.sql("INSERT INTO clinical_record (id, patient_id, opened_by) VALUES (:id, :p, :u)").param("id", record)
				.param("p", patient).param("u", owner).update();
		jdbc.sql("""
				INSERT INTO clinical_anamnesis (id, record_id, version, conditions, created_by)
				VALUES (:id, :r, 1, string_to_array(:c, ','), :u)
				""").param("id", UUID.randomUUID()).param("r", record).param("c", String.join(",", conditions))
				.param("u", owner).update();
	}

	private ApiClient dentist() throws Exception {
		return loggedIn(createUser("DENTIST"));
	}

	private static String rule(UUID service, UUID template, String level, String condition) throws Exception {
		java.util.Map<String, Object> m = new java.util.LinkedHashMap<>();
		m.put("serviceId", service);
		m.put("templateId", template);
		m.put("level", level);
		if (condition != null) {
			m.put("condition", condition);
		}
		return JSON.writeValueAsString(m);
	}

	private JsonNode create(ApiClient client, UUID service, UUID template, String level, String condition) throws Exception {
		String body = client.post("/api/document-rules", rule(service, template, level, condition))
				.andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
		return JSON.readTree(body);
	}

	private JsonNode resolve(ApiClient client, UUID patient, UUID... services) throws Exception {
		StringBuilder q = new StringBuilder("/api/document-rules/resolve?patientId=" + patient);
		for (UUID s : services) {
			q.append("&serviceIds=").append(s);
		}
		return JSON.readTree(client.get(q.toString()).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
	}

	private static JsonNode item(JsonNode set, UUID template) {
		for (JsonNode i : set.get("items")) {
			if (i.get("templateId").asString().equals(template.toString())) {
				return i;
			}
		}
		return null;
	}

	@Test
	void theMatrixIsManagedWithValidationDuplicatesAndAudit() throws Exception {
		ApiClient dentist = dentist();
		long auditBefore = jdbc.sql("SELECT count(*) FROM audit_event WHERE event_type = 'DOCUMENT_RULE_CHANGED'")
				.query(Long.class).single();
		JsonNode created = create(dentist, serviceA, consent, "REQUIRED", null);
		assertThat(created.get("condition").asString()).isEqualTo("ANY");
		assertThat(created.get("templateHasCurrentVersion").asBoolean()).isTrue();
		String id = created.get("id").asString();

		dentist.post("/api/document-rules", rule(serviceA, consent, "OPTIONAL", "ANY")).andExpect(status().isConflict());
		dentist.post("/api/document-rules", rule(serviceA, consent, "MANDATORY", null)).andExpect(status().isBadRequest());
		dentist.post("/api/document-rules", rule(serviceA, consent, "REQUIRED", "ELDERLY")).andExpect(status().isBadRequest());
		dentist.post("/api/document-rules", rule(serviceA, UUID.randomUUID(), "REQUIRED", null)).andExpect(status().isNotFound());
		dentist.post("/api/document-rules", rule(UUID.randomUUID(), consent, "REQUIRED", null)).andExpect(status().isNotFound());
		// A rule without a service applies to every service.
		assertThat(create(dentist, null, anesthesia, "RECOMMENDED", "ANY").get("serviceId").isNull()).isTrue();

		dentist.put("/api/document-rules/" + id, "{\"level\":\"RECOMMENDED\"}").andExpect(status().isOk())
				.andExpect(jsonPath("$.level").value("RECOMMENDED"));
		dentist.put("/api/document-rules/" + id, "{\"level\":\"NOPE\"}").andExpect(status().isBadRequest());
		dentist.post("/api/document-rules/" + id + "/deactivate", "{}").andExpect(status().isOk()).andExpect(jsonPath("$.active").value(false));
		dentist.post("/api/document-rules/" + id + "/activate", "{}").andExpect(status().isOk()).andExpect(jsonPath("$.active").value(true));
		dentist.get("/api/document-rules?serviceId=" + serviceA + "&onlyActive=true").andExpect(status().isOk())
				.andExpect(jsonPath("$.length()").value(1));

		// Inactive templates and services cannot be linked.
		jdbc.sql("UPDATE document_template SET active = false WHERE id = :id").param("id", chronic).update();
		dentist.post("/api/document-rules", rule(serviceA, chronic, "REQUIRED", null)).andExpect(status().isConflict());
		jdbc.sql("UPDATE service SET active = false WHERE id = :id").param("id", serviceB).update();
		dentist.post("/api/document-rules", rule(serviceB, consent, "REQUIRED", null)).andExpect(status().isConflict());

		// 2 creations + level change + deactivate + activate, every one audited with identifiers only.
		assertThat(jdbc.sql("SELECT count(*) FROM audit_event WHERE event_type = 'DOCUMENT_RULE_CHANGED'").query(Long.class).single())
				.isEqualTo(auditBefore + 5);
		String details = jdbc.sql("SELECT string_agg(details::text, ' ') FROM audit_event WHERE event_type = 'DOCUMENT_RULE_CHANGED'")
				.query(String.class).single();
		assertThat(details).contains("LEVEL_CHANGED", "DEACTIVATED").doesNotContain("Plantilla sintetica");
	}

	@Test
	void aProcedureConsentBelongsToOneServiceOnly() throws Exception {
		ApiClient dentist = dentist();
		dentist.post("/api/document-rules", rule(null, consent, "REQUIRED", null)).andExpect(status().isBadRequest());
		String first = create(dentist, serviceA, consent, "REQUIRED", null).get("id").asString();
		dentist.post("/api/document-rules", rule(serviceB, consent, "REQUIRED", null)).andExpect(status().isConflict());
		// The same service under another patient condition is still the same service.
		create(dentist, serviceA, consent, "REQUIRED", "MINOR");
		// Moving it is possible once the old association is retired, and the old one cannot come back beside it.
		jdbc.sql("UPDATE procedure_document_rule SET active = false WHERE template_id = :t").param("t", consent).update();
		create(dentist, serviceB, consent, "REQUIRED", null);
		dentist.post("/api/document-rules/" + first + "/activate", "{}").andExpect(status().isConflict());
	}

	@Test
	void onlyTheAuthorizedRolesReadOrChangeTheMatrix() throws Exception {
		ApiClient assistant = loggedIn(createUser("ASSISTANT"));
		assistant.get("/api/document-rules").andExpect(status().isForbidden());
		assistant.post("/api/document-rules", rule(serviceA, consent, "REQUIRED", null)).andExpect(status().isForbidden());
		assistant.get("/api/document-rules/resolve?patientId=" + UUID.randomUUID() + "&serviceIds=" + serviceA)
				.andExpect(status().isForbidden());

		ApiClient admin = loggedIn(createUser("ADMIN"));
		create(admin, serviceA, consent, "REQUIRED", null);
		admin.get("/api/document-rules").andExpect(status().isOk());
		// The administrator maintains the matrix but does not issue documents.
		admin.get("/api/document-rules/resolve?patientId=" + UUID.randomUUID() + "&serviceIds=" + serviceA)
				.andExpect(status().isForbidden());
	}

	@Test
	void theDocumentSetUnitesServicesKeepsTheStrongestLevelAndFlagsMissingVersions() throws Exception {
		ApiClient dentist = dentist();
		create(dentist, serviceA, consent, "REQUIRED", null);
		create(dentist, serviceA, anesthesia, "RECOMMENDED", null);
		create(dentist, null, anesthesia, "OPTIONAL", null);
		create(dentist, serviceA, draftOnly, "REQUIRED", null);
		create(dentist, serviceB, chronic, "OPTIONAL", null);
		UUID adult = patient(LocalDate.now().minusYears(40));

		JsonNode set = resolve(dentist, adult, serviceA);
		assertThat(set.get("minor").asBoolean()).isFalse();
		List<String> order = new ArrayList<>();
		set.get("items").forEach(i -> order.add(i.get("level").asString()));
		assertThat(order).containsExactly("REQUIRED", "REQUIRED", "RECOMMENDED");

		assertThat(item(set, anesthesia).get("level").asString()).isEqualTo("RECOMMENDED");
		assertThat(item(set, anesthesia).get("reasons").size()).isEqualTo(2);
		assertThat(item(set, consent).get("issuable").asBoolean()).isTrue();
		assertThat(item(set, consent).get("currentVersionNo").asInt()).isEqualTo(1);
		JsonNode blocked = item(set, draftOnly);
		assertThat(blocked.get("issuable").asBoolean()).isFalse();
		assertThat(blocked.get("currentVersionId").isNull()).isTrue();
		assertThat(blocked.get("blockedReason").asString()).isNotBlank();
		assertThat(item(set, chronic)).isNull();

		// Selecting both services adds the second service's documents to the same set.
		assertThat(item(resolve(dentist, adult, serviceA, serviceB), chronic)).isNotNull();
		// Deactivated rules and deactivated templates drop out.
		String ruleId = JSON.readTree(dentist.get("/api/document-rules?serviceId=" + serviceA + "&onlyActive=true").andReturn()
				.getResponse().getContentAsString()).get(0).get("id").asString();
		dentist.post("/api/document-rules/" + ruleId + "/deactivate", "{}").andExpect(status().isOk());
		jdbc.sql("UPDATE document_template SET active = false WHERE id = :id").param("id", consent).update();
		JsonNode after = resolve(dentist, adult, serviceA);
		assertThat(item(after, consent)).isNull();
	}

	@Test
	void patientProfileRulesDependOnAgeAndRecordedSystemicConditions() throws Exception {
		ApiClient dentist = dentist();
		create(dentist, null, pediatric, "REQUIRED", "MINOR");
		create(dentist, null, chronic, "REQUIRED", "SYSTEMIC_CONDITION");

		JsonNode minor = resolve(dentist, patient(LocalDate.now().minusYears(7)), serviceA);
		assertThat(minor.get("minor").asBoolean()).isTrue();
		assertThat(item(minor, pediatric)).isNotNull();

		// Nobody ever recorded an anamnesis: the rule cannot be evaluated, so it is offered and flagged, never silently dropped.
		JsonNode unknown = resolve(dentist, patient(LocalDate.now().minusYears(40)), serviceA);
		assertThat(unknown.get("minor").asBoolean()).isFalse();
		assertThat(unknown.get("systemicCondition").asString()).isEqualTo("UNKNOWN");
		assertThat(item(unknown, pediatric)).isNull();
		assertThat(item(unknown, chronic).get("needsConfirmation").asBoolean()).isTrue();

		UUID withCondition = patient(LocalDate.now().minusYears(50));
		anamnesis(withCondition, "SYNTHETIC-CONDITION");
		JsonNode yes = resolve(dentist, withCondition, serviceA);
		assertThat(yes.get("systemicCondition").asString()).isEqualTo("YES");
		assertThat(item(yes, chronic).get("needsConfirmation").asBoolean()).isFalse();
		// Only the yes/no leaves the clinical record.
		assertThat(yes.toString()).doesNotContain("SYNTHETIC-CONDITION");

		UUID without = patient(LocalDate.now().minusYears(50));
		anamnesis(without);
		JsonNode no = resolve(dentist, without, serviceA);
		assertThat(no.get("systemicCondition").asString()).isEqualTo("NO");
		assertThat(item(no, chronic)).isNull();
	}

	@Test
	void aVersionOutsideItsValidityIsListedButNotIssuable() throws Exception {
		ApiClient dentist = dentist();
		create(dentist, serviceA, consent, "REQUIRED", null);
		create(dentist, serviceA, anesthesia, "REQUIRED", null);
		UUID adult = patient(LocalDate.now().minusYears(30));
		assertThat(item(resolve(dentist, adult, serviceA), consent).get("issuable").asBoolean()).isTrue();

		jdbc.sql("UPDATE document_template_version SET valid_until = CURRENT_DATE - 1 WHERE template_id = :t AND status = 'CURRENT'")
				.param("t", consent).update();
		jdbc.sql("UPDATE document_template_version SET valid_from = CURRENT_DATE + 30 WHERE template_id = :t AND status = 'CURRENT'")
				.param("t", anesthesia).update();
		JsonNode set = resolve(dentist, adult, serviceA);
		assertThat(item(set, consent).get("issuable").asBoolean()).isFalse();
		assertThat(item(set, consent).get("blockedReason").asString()).contains("vigencia");
		assertThat(item(set, anesthesia).get("issuable").asBoolean()).isFalse();
	}

	@Test
	void resolvingValidatesItsInput() throws Exception {
		ApiClient dentist = dentist();
		UUID adult = patient(LocalDate.now().minusYears(30));
		dentist.get("/api/document-rules/resolve?patientId=" + UUID.randomUUID() + "&serviceIds=" + serviceA).andExpect(status().isNotFound());
		dentist.get("/api/document-rules/resolve?patientId=" + adult + "&serviceIds=" + UUID.randomUUID()).andExpect(status().isNotFound());
		dentist.get("/api/document-rules/resolve?patientId=" + adult).andExpect(status().isBadRequest());
	}
}
