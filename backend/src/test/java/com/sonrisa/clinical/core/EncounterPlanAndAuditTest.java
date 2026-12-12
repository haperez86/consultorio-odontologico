package com.sonrisa.clinical.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.sonrisa.support.ApiClient;

/** Procedures linked to treatment plan items, read-only views of diagnoses/findings, addenda targets and audit. */
class EncounterPlanAndAuditTest extends ClinicalCoreTestSupport {

	private UUID seedPlan(String patient, UUID dentistId, int items) {
		UUID record = UUID.fromString(recordId(patient));
		UUID plan = UUID.randomUUID();
		jdbc.sql("INSERT INTO treatment_plan (id, record_id, title, created_by) VALUES (:id, :r, 'Plan de prueba', :u)")
				.param("id", plan).param("r", record).param("u", dentistId).update();
		for (int seq = 1; seq <= items; seq++) {
			jdbc.sql("""
					INSERT INTO treatment_item (id, plan_id, record_id, seq, description)
					VALUES (:id, :p, :r, :seq, 'Ítem de prueba')""")
					.param("id", UUID.randomUUID()).param("p", plan).param("r", record).param("seq", seq).update();
		}
		return plan;
	}

	private UUID item(UUID plan, int seq) {
		return jdbc.sql("SELECT id FROM treatment_item WHERE plan_id = :p AND seq = :s").param("p", plan)
				.param("s", seq).query(UUID.class).single();
	}

	private String itemStatus(UUID item) {
		return jdbc.sql("SELECT status FROM treatment_item WHERE id = :id").param("id", item).query(String.class)
				.single();
	}

	private String planStatus(UUID plan) {
		return jdbc.sql("SELECT status FROM treatment_plan WHERE id = :id").param("id", plan).query(String.class)
				.single();
	}

	private UUID userId(String email) {
		return jdbc.sql("SELECT id FROM app_user WHERE email = :e").param("e", email).query(UUID.class).single();
	}

	@Test
	void procedureAdvancesItemAndPlanAndRecordsEvents() throws Exception {
		String email = createUser("DENTIST");
		ApiClient dentist = loggedIn(email);
		String patient = patientWithRecord(assistant(), dentist);
		UUID plan = seedPlan(patient, userId(email), 2);
		UUID first = item(plan, 1);
		UUID second = item(plan, 2);

		String e1 = openEncounter(dentist, patient, "Primera sesión");
		String procedures = base(patient) + "/encounters/" + e1 + "/procedures";
		dentist.post(procedures, "{\"description\":\"Sesión parcial\",\"treatmentItemId\":\"" + first + "\"}")
				.andExpect(status().isCreated()).andExpect(jsonPath("$.treatmentItemId").value(first.toString()));
		assertThat(itemStatus(first)).isEqualTo("EN_CURSO");
		assertThat(planStatus(plan)).isEqualTo("EN_CURSO");

		dentist.post(procedures, "{\"description\":\"Termina\",\"treatmentItemId\":\"" + first + "\",\"completesItem\":true}")
				.andExpect(status().isCreated());
		assertThat(itemStatus(first)).isEqualTo("REALIZADO");
		assertThat(planStatus(plan)).isEqualTo("EN_CURSO");
		dentist.post(procedures, "{\"description\":\"Otra\",\"treatmentItemId\":\"" + first + "\"}")
				.andExpect(status().isConflict());
		dentist.post(procedures, "{\"description\":\"x\",\"treatmentItemId\":\"" + UUID.randomUUID() + "\"}")
				.andExpect(status().isNotFound());
		dentist.put(base(patient) + "/encounters/" + e1, "{\"reason\":\"Primera sesión\",\"proceduresSummary\":\"Hecho\",\"version\":1}")
				.andExpect(status().isOk());
		dentist.post(base(patient) + "/encounters/" + e1 + "/close", "{\"version\":2}").andExpect(status().isOk());

		String e2 = openEncounter(dentist, patient, "Segunda sesión");
		dentist.post(base(patient) + "/encounters/" + e2 + "/procedures",
				"{\"description\":\"Último\",\"treatmentItemId\":\"" + second + "\",\"completesItem\":true}")
				.andExpect(status().isCreated());
		assertThat(itemStatus(second)).isEqualTo("REALIZADO");
		assertThat(planStatus(plan)).isEqualTo("COMPLETADO");

		List<String> events = jdbc.sql("SELECT event_type || ':' || coalesce(from_status, '-') || '>' || to_status FROM treatment_event WHERE plan_id = :p ORDER BY seq")
				.param("p", plan).query(String.class).list();
		assertThat(events).containsExactly("ITEM_STATUS:PENDIENTE>EN_CURSO", "PLAN_STATUS:PROPUESTO>EN_CURSO",
				"ITEM_STATUS:EN_CURSO>REALIZADO", "ITEM_STATUS:PENDIENTE>REALIZADO", "PLAN_STATUS:EN_CURSO>COMPLETADO");

		// A finished plan accepts no more procedures; an item of another record is not reachable.
		dentist.put(base(patient) + "/encounters/" + e2, "{\"reason\":\"Segunda sesión\",\"proceduresSummary\":\"Hecho\",\"version\":1}")
				.andExpect(status().isOk());
		dentist.post(base(patient) + "/encounters/" + e2 + "/close", "{\"version\":2}").andExpect(status().isOk());
		String e3 = openEncounter(dentist, patient, "Tercera");
		dentist.post(base(patient) + "/encounters/" + e3 + "/procedures",
				"{\"description\":\"x\",\"treatmentItemId\":\"" + second + "\"}").andExpect(status().isConflict());
		String otherPatient = patientWithRecord(assistant(), dentist);
		String o1 = openEncounter(dentist, otherPatient, "Otra persona");
		dentist.post(base(otherPatient) + "/encounters/" + o1 + "/procedures",
				"{\"description\":\"x\",\"treatmentItemId\":\"" + item(seedPlan(patient, userId(email), 1), 1) + "\"}")
				.andExpect(status().isNotFound());
	}

	@Test
	void detailAggregatesDiagnosesAndFindingsAndAddendaTargetsAreChecked() throws Exception {
		String email = createUser("DENTIST");
		ApiClient dentist = loggedIn(email);
		UUID user = userId(email);
		String patient = patientWithRecord(assistant(), dentist);
		UUID record = UUID.fromString(recordId(patient));
		String id = openEncounter(dentist, patient, "Con hallazgos");
		UUID encounter = UUID.fromString(id);
		UUID diagnosis = UUID.randomUUID();
		jdbc.sql("""
				INSERT INTO clinical_diagnosis (id, record_id, encounter_id, tooth_code, description, created_by)
				VALUES (:id, :r, :e, 16, 'Diagnóstico de prueba', :u)""").param("id", diagnosis).param("r", record)
				.param("e", encounter).param("u", user).update();
		jdbc.sql("""
				INSERT INTO tooth_finding (id, record_id, encounter_id, tooth_code, surface, condition_code, created_by)
				VALUES (:id, :r, :e, 16, 'O', 'CARIES', :u)""").param("id", UUID.randomUUID()).param("r", record)
				.param("e", encounter).param("u", user).update();
		UUID plan = seedPlan(patient, user, 1);

		dentist.get(base(patient) + "/encounters/" + id).andExpect(status().isOk())
				.andExpect(jsonPath("$.diagnoses.length()").value(1))
				.andExpect(jsonPath("$.diagnoses[0].description").value("Diagnóstico de prueba"))
				.andExpect(jsonPath("$.toothFindings.length()").value(1))
				.andExpect(jsonPath("$.toothFindings[0].conditionCode").value("CARIES"))
				.andExpect(jsonPath("$.toothFindings[0].conditionName").value("Caries"));
		dentist.get(base(patient)).andExpect(jsonPath("$.counts.activeDiagnoses").value(1))
				.andExpect(jsonPath("$.counts.openTreatmentItems").value(1));

		String addenda = base(patient) + "/addenda";
		String template = "{\"targetType\":\"%s\",\"targetId\":\"%s\",\"reason\":\"Aclaración válida\",\"content\":\"Contenido\"}";
		dentist.post(addenda, template.formatted("DIAGNOSIS", diagnosis)).andExpect(status().isCreated());
		dentist.post(addenda, template.formatted("TREATMENT_PLAN", plan)).andExpect(status().isCreated());
		dentist.post(addenda, template.formatted("DIAGNOSIS", UUID.randomUUID())).andExpect(status().isNotFound());
		dentist.post(addenda, template.formatted("ANAMNESIS", UUID.randomUUID())).andExpect(status().isNotFound());
		dentist.post(addenda, template.formatted("ENCOUNTER", id)).andExpect(status().isConflict());
		// Target of the right type but of another patient's record.
		String other = patientWithRecord(assistant(), dentist);
		dentist.post(base(other) + "/addenda", template.formatted("DIAGNOSIS", diagnosis))
				.andExpect(status().isNotFound());
		dentist.post(base(other) + "/addenda", template.formatted("TREATMENT_PLAN", plan))
				.andExpect(status().isNotFound());
		String anamnesis = body(dentist.post(base(patient) + "/anamnesis", "{\"chiefComplaint\":\"x\"}")
				.andExpect(status().isCreated())).get("id").asString();
		dentist.post(addenda, template.formatted("ANAMNESIS", anamnesis)).andExpect(status().isCreated());
		dentist.get(addenda).andExpect(jsonPath("$.length()").value(3));
		assertThat(auditCount("CLINICAL_ADDENDUM_CREATED", email)).isEqualTo(3);
	}

	@Test
	void auditNeverContainsClinicalText() throws Exception {
		String email = createUser("DENTIST");
		ApiClient dentist = loggedIn(email);
		String patient = patientWithRecord(assistant(), dentist);
		String id = openEncounter(dentist, patient, "MARCADOR-MOTIVO");
		String url = base(patient) + "/encounters/" + id;
		dentist.put(url, "{\"reason\":\"MARCADOR-MOTIVO\",\"findings\":\"MARCADOR-HALLAZGO\",\"proceduresSummary\":\"MARCADOR-PROC\",\"version\":1}")
				.andExpect(status().isOk());
		dentist.put(url + "/exam", "{\"intraoral\":\"MARCADOR-EXAMEN\"}").andExpect(status().isOk());
		dentist.post(url + "/procedures", "{\"description\":\"MARCADOR-PROCEDIMIENTO\",\"notes\":\"MARCADOR-NOTA\"}")
				.andExpect(status().isCreated());
		dentist.get(url).andExpect(status().isOk());
		dentist.post(url + "/close", "{\"version\":2}").andExpect(status().isOk());
		dentist.post(base(patient) + "/addenda", "{\"targetType\":\"ENCOUNTER\",\"targetId\":\"" + id
				+ "\",\"reason\":\"MARCADOR-RAZON\",\"content\":\"MARCADOR-ADENDA\"}").andExpect(status().isCreated());

		assertThat(auditCount("CLINICAL_ENCOUNTER_CLOSED", email)).isEqualTo(1);
		assertThat(auditCount("CLINICAL_ADDENDUM_CREATED", email)).isEqualTo(1);
		assertThat(auditCount("CLINICAL_ENTRY_CREATED", email)).isGreaterThanOrEqualTo(3);
		assertThat(auditCount("CLINICAL_RECORD_VIEWED", email)).isEqualTo(1);
		List<String> details = jdbc.sql("SELECT details::text FROM audit_event WHERE actor_email = :e")
				.param("e", email).query(String.class).list();
		assertThat(details).isNotEmpty().noneMatch(d -> d.contains("MARCADOR"));
	}
}
