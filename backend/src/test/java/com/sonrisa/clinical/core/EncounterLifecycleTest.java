package com.sonrisa.clinical.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;

import tools.jackson.databind.JsonNode;

import com.sonrisa.support.ApiClient;

/** Encounter flow: open, edit, version conflicts, exam, procedures, close, immutability and addenda. */
class EncounterLifecycleTest extends ClinicalCoreTestSupport {

	private static final String STALE = "El registro cambió mientras lo editabas. Recarga e inténtalo de nuevo.";

	@Test
	void fullFlowFromOpeningToAddendum() throws Exception {
		ApiClient dentist = dentist();
		String patient = patientWithRecord(assistant(), dentist);
		String url = base(patient) + "/encounters";

		dentist.post(url, "{}").andExpect(status().isBadRequest());
		JsonNode opened = body(dentist.post(url, "{\"reason\":\"Dolor de prueba\"}").andExpect(status().isCreated())
				.andExpect(jsonPath("$.status").value("OPEN")).andExpect(jsonPath("$.version").value(1))
				.andExpect(jsonPath("$.professional.id").isNotEmpty()).andExpect(jsonPath("$.exam").isEmpty())
				.andExpect(jsonPath("$.procedures.length()").value(0)));
		String id = opened.get("id").asString();
		dentist.post(url, "{\"reason\":\"Otra\"}").andExpect(status().isConflict())
				.andExpect(jsonPath("$.detail").value("Ya hay una atención abierta para este paciente."));
		dentist.get(base(patient)).andExpect(jsonPath("$.openEncounter.id").value(id))
				.andExpect(jsonPath("$.counts.encounters").value(1));

		String put = "{\"reason\":\"Dolor de prueba\",\"findings\":\"Hallazgo uno\",\"version\":%d}";
		dentist.put(url + "/" + id, put.formatted(1)).andExpect(status().isOk())
				.andExpect(jsonPath("$.version").value(2)).andExpect(jsonPath("$.findings").value("Hallazgo uno"));
		dentist.put(url + "/" + id, put.formatted(1)).andExpect(status().isConflict())
				.andExpect(jsonPath("$.detail").value(STALE));
		dentist.put(url + "/" + id, "{\"reason\":\"\",\"version\":2}").andExpect(status().isBadRequest());

		dentist.put(url + "/" + id + "/exam", "{\"intraoral\":\"Examen uno\",\"tmj\":\"ATM normal\"}")
				.andExpect(status().isOk()).andExpect(jsonPath("$.intraoral").value("Examen uno"));
		dentist.put(url + "/" + id + "/exam", "{\"intraoral\":\"Examen dos\"}").andExpect(status().isOk())
				.andExpect(jsonPath("$.intraoral").value("Examen dos")).andExpect(jsonPath("$.tmj").isEmpty());
		assertThat(count("SELECT count(*) FROM clinical_exam WHERE encounter_id = :p1", UUID.fromString(id)))
				.isEqualTo(1);

		dentist.post(url + "/" + id + "/procedures", "{\"description\":\"Profilaxis\",\"toothCode\":16,\"surface\":\"O\"}")
				.andExpect(status().isCreated()).andExpect(jsonPath("$.toothCode").value(16))
				.andExpect(jsonPath("$.author.id").isNotEmpty());
		dentist.post(url + "/" + id + "/procedures", "{\"description\":\"x\",\"toothCode\":99}")
				.andExpect(status().isBadRequest());
		dentist.post(url + "/" + id + "/procedures", "{\"description\":\"x\",\"surface\":\"Z\"}")
				.andExpect(status().isBadRequest());
		dentist.post(url + "/" + id + "/procedures", "{\"description\":\"x\",\"completesItem\":true}")
				.andExpect(status().isBadRequest());

		dentist.get(url + "/" + id).andExpect(status().isOk()).andExpect(jsonPath("$.procedures.length()").value(1))
				.andExpect(jsonPath("$.exam.intraoral").value("Examen dos"))
				.andExpect(jsonPath("$.diagnoses.length()").value(0))
				.andExpect(jsonPath("$.toothFindings.length()").value(0));

		dentist.post(url + "/" + id + "/close", "{}").andExpect(status().isBadRequest());
		dentist.post(url + "/" + id + "/close", "{\"version\":1}").andExpect(status().isConflict())
				.andExpect(jsonPath("$.detail").value(STALE));
		dentist.post(url + "/" + id + "/close", "{\"version\":2}").andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("CLOSED")).andExpect(jsonPath("$.closedAt").isNotEmpty())
				.andExpect(jsonPath("$.closedBy.id").isNotEmpty()).andExpect(jsonPath("$.version").value(3));

		// Immutable once closed: every write is a 409 in Spanish, validated before the database trigger.
		String closed = "La atención ya está cerrada: usa una adenda para aclarar o corregir.";
		dentist.put(url + "/" + id, put.formatted(3)).andExpect(status().isConflict())
				.andExpect(jsonPath("$.detail").value(closed));
		dentist.put(url + "/" + id + "/exam", "{\"intraoral\":\"Cambio\"}").andExpect(status().isConflict());
		dentist.post(url + "/" + id + "/procedures", "{\"description\":\"Tardío\"}").andExpect(status().isConflict());
		dentist.post(url + "/" + id + "/close", "{\"version\":3}").andExpect(status().isConflict());
		dentist.post(base(patient) + "/anamnesis", "{\"chiefComplaint\":\"x\",\"encounterId\":\"" + id + "\"}")
				.andExpect(status().isConflict());

		String addenda = base(patient) + "/addenda";
		String addendum = "{\"targetType\":\"ENCOUNTER\",\"targetId\":\"" + id
				+ "\",\"reason\":\"Aclaración de prueba\",\"content\":\"Contenido de la adenda\"}";
		dentist.post(addenda, addendum.replace("Aclaración de prueba", "abc")).andExpect(status().isBadRequest());
		dentist.post(addenda, addendum.replace("ENCOUNTER", "OTRO")).andExpect(status().isBadRequest());
		dentist.post(addenda, addendum).andExpect(status().isCreated()).andExpect(jsonPath("$.targetType").value("ENCOUNTER"))
				.andExpect(jsonPath("$.author.id").isNotEmpty());
		dentist.get(addenda + "?targetType=ENCOUNTER&targetId=" + id).andExpect(jsonPath("$.length()").value(1))
				.andExpect(jsonPath("$[0].content").value("Contenido de la adenda"));
		dentist.get(addenda + "?targetType=ANAMNESIS").andExpect(jsonPath("$.length()").value(0));
		dentist.get(url + "/" + id).andExpect(jsonPath("$.addenda.length()").value(1))
				.andExpect(jsonPath("$.procedures.length()").value(1));
		dentist.get(url).andExpect(jsonPath("$.items.length()").value(1)).andExpect(jsonPath("$.items[0].status").value("CLOSED"));

		// A new encounter can now be opened.
		dentist.post(url, "{\"reason\":\"Segunda atención\"}").andExpect(status().isCreated());
		dentist.get(url + "?size=1").andExpect(jsonPath("$.items.length()").value(1))
				.andExpect(jsonPath("$.totalElements").value(2)).andExpect(jsonPath("$.totalPages").value(2))
				.andExpect(jsonPath("$.items[0].reason").value("Segunda atención"));
	}

	@Test
	void closingRequiresProceduresOrFindings() throws Exception {
		ApiClient dentist = dentist();
		String patient = patientWithRecord(assistant(), dentist);
		String id = openEncounter(dentist, patient, "Control");
		dentist.post(base(patient) + "/encounters/" + id + "/close", "{\"version\":1}").andExpect(status().isConflict())
				.andExpect(jsonPath("$.detail").value("Completa al menos los procedimientos o los hallazgos antes de cerrar."));
		dentist.put(base(patient) + "/encounters/" + id, "{\"reason\":\"Control\",\"proceduresSummary\":\"Hecho\",\"version\":1}")
				.andExpect(status().isOk());
		dentist.post(base(patient) + "/encounters/" + id + "/close", "{\"version\":2}").andExpect(status().isOk());
	}

	@Test
	void onlyTheAuthoringDentistOperatesAnOpenEncounter() throws Exception {
		ApiClient author = dentist();
		ApiClient other = dentist();
		String patient = patientWithRecord(assistant(), author);
		String id = openEncounter(author, patient, "Control");
		String url = base(patient) + "/encounters/" + id;
		other.get(url).andExpect(status().isOk());
		other.put(url, "{\"reason\":\"x\",\"version\":1}").andExpect(status().isForbidden());
		other.put(url + "/exam", "{}").andExpect(status().isForbidden());
		other.post(url + "/procedures", "{\"description\":\"x\"}").andExpect(status().isForbidden());
		other.post(url + "/close", "{\"version\":1}").andExpect(status().isForbidden());
	}

	@Test
	void appointmentLinkIsValidated() throws Exception {
		ApiClient assistant = assistant();
		ApiClient dentist = dentist();
		String patient = patientWithRecord(assistant, dentist);
		String other = createPatient(assistant);
		String url = base(patient) + "/encounters";

		String foreign = appointment(assistant, other);
		dentist.post(url, "{\"reason\":\"x\",\"appointmentId\":\"" + foreign + "\"}").andExpect(status().isNotFound());
		dentist.post(url, "{\"reason\":\"x\",\"appointmentId\":\"" + UUID.randomUUID() + "\"}")
				.andExpect(status().isNotFound());
		String cancelled = appointment(assistant, patient);
		jdbc.sql("UPDATE appointment SET status = 'CANCELADA', cancelled_at = now(), cancellation_reason = 'prueba' WHERE id = :id")
				.param("id", UUID.fromString(cancelled)).update();
		dentist.post(url, "{\"reason\":\"x\",\"appointmentId\":\"" + cancelled + "\"}").andExpect(status().isConflict());

		String ok = appointment(assistant, patient);
		String id = body(dentist.post(url, "{\"reason\":\"Cita de prueba\",\"appointmentId\":\"" + ok + "\"}")
				.andExpect(status().isCreated()).andExpect(jsonPath("$.appointmentId").value(ok))).get("id").asString();
		dentist.put(url + "/" + id, "{\"reason\":\"Cita de prueba\",\"findings\":\"h\",\"version\":1}")
				.andExpect(status().isOk());
		dentist.post(url + "/" + id + "/close", "{\"version\":2}").andExpect(status().isOk());
		dentist.post(url, "{\"reason\":\"Otra\",\"appointmentId\":\"" + ok + "\"}").andExpect(status().isConflict());
	}

	@Test
	void databaseRejectsChangesToClosedRows() throws Exception {
		ApiClient dentist = dentist();
		String patient = patientWithRecord(assistant(), dentist);
		String id = openEncounter(dentist, patient, "Control");
		String url = base(patient) + "/encounters/" + id;
		dentist.put(url + "/exam", "{\"intraoral\":\"x\"}").andExpect(status().isOk());
		dentist.post(url + "/procedures", "{\"description\":\"Procedimiento\"}").andExpect(status().isCreated());
		dentist.put(url, "{\"reason\":\"Control\",\"findings\":\"h\",\"version\":1}").andExpect(status().isOk());
		dentist.post(url + "/close", "{\"version\":2}").andExpect(status().isOk());

		UUID encounter = UUID.fromString(id);
		UUID record = UUID.fromString(recordId(patient));
		UUID user = jdbc.sql("SELECT professional_id FROM clinical_encounter WHERE id = :id").param("id", encounter)
				.query(UUID.class).single();
		assertThatThrownBy(() -> jdbc.sql("UPDATE clinical_encounter SET reason = 'cambio' WHERE id = :id")
				.param("id", encounter).update()).isInstanceOf(DataAccessException.class);
		assertThatThrownBy(() -> jdbc.sql("DELETE FROM clinical_encounter WHERE id = :id").param("id", encounter)
				.update()).isInstanceOf(DataAccessException.class);
		assertThatThrownBy(() -> jdbc.sql("UPDATE clinical_exam SET intraoral = 'cambio' WHERE encounter_id = :id")
				.param("id", encounter).update()).isInstanceOf(DataAccessException.class);
		assertThatThrownBy(() -> jdbc.sql("UPDATE encounter_procedure SET description = 'cambio' WHERE encounter_id = :id")
				.param("id", encounter).update()).isInstanceOf(DataAccessException.class);
		assertThatThrownBy(() -> jdbc.sql("""
				INSERT INTO encounter_procedure (id, record_id, encounter_id, description, created_by)
				VALUES (:id, :r, :e, 'tardío', :u)""").param("id", UUID.randomUUID()).param("r", record)
				.param("e", encounter).param("u", user).update()).isInstanceOf(DataAccessException.class);
		assertThat(jdbc.sql("SELECT reason FROM clinical_encounter WHERE id = :id").param("id", encounter)
				.query(String.class).single()).isEqualTo("Control");
	}

	private String appointment(ApiClient assistant, String patientId) throws Exception {
		Instant start = slot();
		return body(assistant.post("/api/appointments", toJson(java.util.Map.of("patientId", patientId, "reason",
				"Cita de prueba", "startsAt", start.toString(), "durationMinutes", 30)))
				.andExpect(status().isCreated())).get("id").asString();
	}
}
