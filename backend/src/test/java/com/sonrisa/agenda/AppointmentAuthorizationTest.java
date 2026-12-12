package com.sonrisa.agenda;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.sonrisa.support.ApiClient;

/** 401 / 403 / allowed-role matrix of the agenda endpoints. */
class AppointmentAuthorizationTest extends AgendaTestSupport {

	private static String range(Instant from, Instant to) {
		return "/api/appointments?from=" + from + "&to=" + to;
	}

	@Test
	void anonymousIs401OnEveryEndpoint() throws Exception {
		String id = UUID.randomUUID().toString();
		Instant t = futureSlot();
		ApiClient anonymous = client().primeCsrf();
		anonymous.get(range(t, t.plusSeconds(60))).andExpect(status().isUnauthorized());
		anonymous.get("/api/appointments/" + id).andExpect(status().isUnauthorized());
		anonymous.post("/api/appointments", "{}").andExpect(status().isUnauthorized());
		anonymous.put("/api/appointments/" + id, "{}").andExpect(status().isUnauthorized());
		anonymous.post("/api/appointments/" + id + "/transition", "{}").andExpect(status().isUnauthorized());
		anonymous.post("/api/appointments/" + id + "/reschedule", "{}").andExpect(status().isUnauthorized());
		anonymous.post("/api/appointments/" + id + "/reminder/simulate", null).andExpect(status().isUnauthorized());
		anonymous.get("/api/dashboard").andExpect(status().isUnauthorized());
	}

	@Test
	void userWithoutPermissionsIs403OnEveryEndpoint() throws Exception {
		String id = UUID.randomUUID().toString();
		Instant t = futureSlot();
		ApiClient nobody = nobody();
		// Bodies are valid: argument validation runs before the method security check.
		nobody.get(range(t, t.plusSeconds(60))).andExpect(status().isForbidden());
		nobody.get("/api/appointments/" + id).andExpect(status().isForbidden());
		nobody.post("/api/appointments", appointmentBody(id, t, 30)).andExpect(status().isForbidden());
		nobody.put("/api/appointments/" + id, "{\"reason\":\"x\"}").andExpect(status().isForbidden());
		nobody.post("/api/appointments/" + id + "/transition", "{\"to\":\"CANCELADA\"}")
				.andExpect(status().isForbidden());
		nobody.post("/api/appointments/" + id + "/reschedule",
				"{\"startsAt\":\"" + t + "\",\"reason\":\"Motivo de prueba\"}").andExpect(status().isForbidden());
		nobody.post("/api/appointments/" + id + "/reminder/simulate", null).andExpect(status().isForbidden());
		nobody.get("/api/dashboard").andExpect(status().isForbidden());
	}

	@Test
	void dentistReadsAndAttendsButCannotScheduleCancelRescheduleOrRemind() throws Exception {
		ApiClient assistant = assistant();
		ApiClient dentist = dentist();
		String patient = createPatient(assistant);
		Instant start = futureSlot();
		String id = createAppointment(assistant, patient, start);

		dentist.get(range(start, start.plusSeconds(3600))).andExpect(status().isOk())
				.andExpect(jsonPath("$[0].id").value(id));
		dentist.get("/api/appointments/" + id).andExpect(status().isOk());
		dentist.post("/api/appointments", appointmentBody(patient, futureSlot(), 30))
				.andExpect(status().isForbidden());
		dentist.put("/api/appointments/" + id, "{\"reason\":\"x\"}").andExpect(status().isForbidden());
		dentist.post("/api/appointments/" + id + "/transition", "{\"to\":\"PENDIENTE_CONFIRMACION\"}")
				.andExpect(status().isForbidden());
		dentist.post("/api/appointments/" + id + "/transition",
				"{\"to\":\"CANCELADA\",\"reason\":\"Motivo de prueba\"}").andExpect(status().isForbidden());
		dentist.post("/api/appointments/" + id + "/reschedule",
				"{\"startsAt\":\"" + futureSlot() + "\",\"reason\":\"Motivo de prueba\"}")
				.andExpect(status().isForbidden());
		dentist.post("/api/appointments/" + id + "/reminder/simulate", null).andExpect(status().isForbidden());
		assertThat(statusOf(id)).isEqualTo("PROGRAMADA");

		forceStatus(id, "EN_RECEPCION");
		dentist.post("/api/appointments/" + id + "/transition", "{\"to\":\"EN_ATENCION\"}")
				.andExpect(status().isOk()).andExpect(jsonPath("$.status").value("EN_ATENCION"))
				.andExpect(jsonPath("$.startedAt").isNotEmpty());
		dentist.post("/api/appointments/" + id + "/transition", "{\"to\":\"COMPLETADA\"}")
				.andExpect(status().isOk()).andExpect(jsonPath("$.completedAt").isNotEmpty());
	}

	@Test
	void assistantCannotAttend() throws Exception {
		ApiClient assistant = assistant();
		String id = createAppointment(assistant, createPatient(assistant), futureSlot());
		forceStatus(id, "EN_RECEPCION");
		assistant.post("/api/appointments/" + id + "/transition", "{\"to\":\"EN_ATENCION\"}")
				.andExpect(status().isForbidden());
		forceStatus(id, "EN_ATENCION");
		assistant.post("/api/appointments/" + id + "/transition", "{\"to\":\"COMPLETADA\"}")
				.andExpect(status().isForbidden());
		assertThat(statusOf(id)).isEqualTo("EN_ATENCION");
	}

	@Test
	void adminSchedulesButCannotAttend() throws Exception {
		ApiClient admin = admin();
		String id = createAppointment(admin, createPatient(assistant()), futureSlot());
		forceStatus(id, "EN_RECEPCION");
		admin.post("/api/appointments/" + id + "/transition", "{\"to\":\"EN_ATENCION\"}")
				.andExpect(status().isForbidden());
		admin.get("/api/dashboard").andExpect(status().isOk());
	}
}
