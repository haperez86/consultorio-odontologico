package com.sonrisa.agenda;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import tools.jackson.databind.JsonNode;

import com.sonrisa.agenda.application.DashboardService;
import com.sonrisa.identity.domain.SonrisaUserDetails;
import com.sonrisa.support.ApiClient;

/** Operational panel. Counts are global to the shared test schema, so assertions compare before and after. */
class DashboardIntegrationTest extends AgendaTestSupport {

	private static final AtomicInteger TODAY_SLOTS = new AtomicInteger();

	@Autowired
	private DashboardService dashboard;

	private JsonNode panel(ApiClient client) throws Exception {
		return body(client.get("/api/dashboard").andExpect(status().isOk()));
	}

	private ZoneId zone(ApiClient client) throws Exception {
		return ZoneId.of(body(client.get("/api/clinic")).get("timezone").asString());
	}

	/** A 5-minute slot on the clinic's current day (early morning) or on the previous one, unique per call. */
	private Instant todaySlot(ZoneId zone, int dayOffset) {
		LocalDate today = LocalDate.now(zone);
		return today.plusDays(dayOffset).atStartOfDay(zone).toInstant()
				.plus(Duration.ofMinutes(10L * (1 + TODAY_SLOTS.incrementAndGet())));
	}

	@Test
	void shapeAndTodayIsTheClinicCalendarDay() throws Exception {
		ApiClient admin = admin();
		ApiClient assistant = assistant();
		ZoneId zone = zone(admin);
		String patient = createPatient(assistant, "Hoy");
		JsonNode before = panel(admin);

		assertThat(before.get("timezone").asString()).isEqualTo(zone.getId());
		// Guard against running exactly at midnight, when "today" may change between calls.
		assumeTrue(before.get("date").asString().equals(LocalDate.now(zone).toString()));
		assertThat(before.get("today").get("byStatus").size()).isEqualTo(9);

		String todayId = body(assistant.post("/api/appointments",
				appointmentBody(patient, todaySlot(zone, 0), 5)).andExpect(status().isCreated())).get("id").asString();
		createAppointment(assistant, patient, todaySlot(zone, -1).minusSeconds(0)); // yesterday: not counted

		JsonNode after = panel(admin);
		assumeTrue(after.get("date").asString().equals(before.get("date").asString()));
		assertThat(after.get("today").get("total").asLong()).isEqualTo(before.get("today").get("total").asLong() + 1);
		assertThat(after.get("today").get("byStatus").get("PROGRAMADA").asLong())
				.isEqualTo(before.get("today").get("byStatus").get("PROGRAMADA").asLong() + 1);
		JsonNode item = null;
		for (JsonNode candidate : after.get("today").get("appointments")) {
			if (candidate.get("id").asString().equals(todayId)) {
				item = candidate;
			}
		}
		assertThat(item).isNotNull();
		assertThat(item.get("patientName").asString()).isEqualTo("Hoy Prueba");
		assertThat(item.get("serviceName").asString()).isEqualTo("Control de prueba");
		assertThat(item.get("status").asString()).isEqualTo("PROGRAMADA");
		assertThat(item.get("reminderStatus").asString()).isEqualTo("SCHEDULED");
	}

	@Test
	void todayBoundariesFollowTheClinicZoneNotUtc() throws Exception {
		ApiClient admin = admin();
		ApiClient assistant = assistant();
		ZoneId zone = zone(admin);
		LocalDate today = LocalDate.now(zone);
		JsonNode before = panel(admin);
		assumeTrue(before.get("date").asString().equals(today.toString()));
		// One minute after local midnight and one minute before the next one: both are "today" in the clinic zone.
		Instant startOfDay = today.atStartOfDay(zone).toInstant();
		Instant endOfDay = today.plusDays(1).atStartOfDay(zone).toInstant();
		String patient = createPatient(assistant);
		assistant.post("/api/appointments", appointmentBody(patient, endOfDay.minus(Duration.ofMinutes(6 + 10 * TODAY_SLOTS.incrementAndGet())), 5))
				.andExpect(status().isCreated());
		// Just outside: the last minute of yesterday and the first of tomorrow are not.
		assistant.post("/api/appointments", appointmentBody(patient, startOfDay.minus(Duration.ofMinutes(6 + 10 * TODAY_SLOTS.incrementAndGet())), 5))
				.andExpect(status().isCreated());
		assistant.post("/api/appointments", appointmentBody(patient, endOfDay.plus(Duration.ofMinutes(1 + 10 * TODAY_SLOTS.incrementAndGet())), 5))
				.andExpect(status().isCreated());
		JsonNode after = panel(admin);
		assumeTrue(after.get("date").asString().equals(today.toString()));
		assertThat(after.get("today").get("total").asLong()).isEqualTo(before.get("today").get("total").asLong() + 1);
	}

	@Test
	void pendingConfirmationAndBlockedRemindersAreCounted() throws Exception {
		ApiClient admin = admin();
		ApiClient assistant = assistant();
		String patient = createPatient(assistant);
		JsonNode before = panel(admin);

		String id = createAppointment(assistant, patient, futureSlot());
		assistant.post("/api/appointments/" + id + "/transition", "{\"to\":\"PENDIENTE_CONFIRMACION\"}")
				.andExpect(status().isOk());
		String blocked = createAppointment(assistant, patient, futureSlot());
		assistant.post("/api/appointments/" + blocked + "/reminder/simulate", null).andExpect(status().isOk());

		JsonNode after = panel(admin);
		assertThat(after.get("pendingConfirmation").get("count").asLong())
				.isEqualTo(before.get("pendingConfirmation").get("count").asLong() + 1);
		assertThat(after.get("pendingConfirmation").get("items").size()).isLessThanOrEqualTo(10);
		assertThat(after.get("remindersBlocked").asLong()).isEqualTo(before.get("remindersBlocked").asLong() + 1);
	}

	@Test
	void minorsWithoutRepresentativeFollowsPatientReadPermission() throws Exception {
		ApiClient assistant = assistant();
		ApiClient dentist = dentist();
		long before = panel(dentist).get("minorsWithoutRepresentative").asLong();
		createPatient(assistant, "Menor", "birthDate", LocalDate.now().minusYears(8).toString());
		JsonNode after = panel(dentist);
		assertThat(after.get("minorsWithoutRepresentative").asLong()).isEqualTo(before + 1);

		// No stock role has dashboard:read without patient:read, so check the service with a synthetic principal.
		SonrisaUserDetails onlyDashboard = new SonrisaUserDetails(UUID.randomUUID(), "x@example.test", "Solo panel",
				null, true, false, Set.of(), Set.of("dashboard:read"));
		assertThat(dashboard.build(onlyDashboard).minorsWithoutRepresentative()).isNull();
		SonrisaUserDetails withPatients = new SonrisaUserDetails(UUID.randomUUID(), "y@example.test", "Con pacientes",
				null, true, false, Set.of(), Set.of("dashboard:read", "patient:read"));
		assertThat(dashboard.build(withPatients).minorsWithoutRepresentative()).isEqualTo(before + 1);
	}
}
