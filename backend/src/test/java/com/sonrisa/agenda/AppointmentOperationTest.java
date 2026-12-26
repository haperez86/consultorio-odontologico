package com.sonrisa.agenda;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import tools.jackson.databind.JsonNode;

import com.sonrisa.agenda.persistence.AppointmentOperationRepository;
import com.sonrisa.support.ApiClient;

/** Idempotent creation: a registered operation yields at most one appointment, or none for ever once abandoned. */
class AppointmentOperationTest extends AgendaTestSupport {

	@MockitoSpyBean
	private AppointmentOperationRepository operations;

	private static final String OPS = "/api/appointments/operations/";

	private record Attempt(ApiClient client, String email, String patient, Instant start, UUID key) {

		String path() {
			return OPS + key;
		}
	}

	private Attempt attempt() throws Exception {
		String email = createUser("ASSISTANT");
		ApiClient client = loggedIn(email);
		return new Attempt(client, email, createPatient(client), futureSlot(), UUID.randomUUID());
	}

	private String plain(Attempt a) {
		return appointmentBody(a.patient(), a.start(), 30);
	}

	private String keyed(Attempt a) {
		return appointmentBody(a.patient(), a.start(), 30, "idempotencyKey", a.key().toString());
	}

	private JsonNode register(Attempt a) throws Exception {
		return body(a.client().put(a.path(), plain(a)).andExpect(status().isCreated()));
	}

	private String create(Attempt a) throws Exception {
		return body(a.client().post("/api/appointments", keyed(a)).andExpect(status().isCreated())).get("id").asString();
	}

	private long appointmentsOf(String patient) {
		return count("SELECT count(*) FROM appointment WHERE patient_id = :p1", UUID.fromString(patient));
	}

	private String stateOf(Attempt a) {
		return jdbc.sql("SELECT state FROM appointment_operation WHERE idempotency_key = :k").param("k", a.key())
				.query(String.class).single();
	}

	private static <T> List<T> together(List<Callable<T>> actions) throws Exception {
		ExecutorService pool = Executors.newFixedThreadPool(actions.size());
		try {
			CyclicBarrier start = new CyclicBarrier(actions.size());
			List<Future<T>> running = actions.stream().map(action -> pool.submit(() -> {
				start.await();
				return action.call();
			})).toList();
			List<T> results = new ArrayList<>();
			for (Future<T> result : running) {
				results.add(result.get());
			}
			return results;
		}
		finally {
			pool.shutdownNow();
		}
	}

	@Test
	void aRegisteredOperationCreatesOnceAndRepeatsGiveTheSameAppointmentWithoutNewEffects() throws Exception {
		Attempt a = attempt();
		assertThat(register(a).get("state").asString()).isEqualTo("PENDING");
		assertThat(appointmentsOf(a.patient())).isZero();
		String id = create(a);

		a.client().post("/api/appointments", keyed(a)).andExpect(status().isOk()).andExpect(jsonPath("$.id").value(id));
		a.client().put(a.path(), plain(a)).andExpect(status().isOk()).andExpect(jsonPath("$.state").value("COMPLETED"));

		assertThat(appointmentsOf(a.patient())).isOne();
		UUID appointment = UUID.fromString(id);
		assertThat(count("SELECT count(*) FROM appointment_reminder WHERE appointment_id = :p1", appointment)).isOne();
		assertThat(count("SELECT count(*) FROM appointment_event WHERE appointment_id = :p1", appointment)).isOne();
		assertThat(auditCount("APPOINTMENT_CREATED", a.email())).isOne();
	}

	@Test
	void theResultIsRecoveredFromANewSessionAndLeavesTheListOnceAcknowledged() throws Exception {
		Attempt a = attempt();
		register(a);
		String id = create(a); // the response is "lost": the client keeps nothing but what the server has
		ApiClient again = loggedIn(a.email());

		JsonNode open = body(again.get("/api/appointments/operations").andExpect(status().isOk()));
		assertThat(open.size()).isOne();
		assertThat(open.get(0).get("state").asString()).isEqualTo("COMPLETED");
		assertThat(open.get(0).get("appointmentId").asString()).isEqualTo(id);
		assertThat(open.get(0).get("patientId").asString()).isEqualTo(a.patient());
		again.post("/api/appointments", keyed(a)).andExpect(status().isOk()).andExpect(jsonPath("$.id").value(id));

		again.post(a.path() + "/ack", null).andExpect(status().isNoContent());
		again.post(a.path() + "/ack", null).andExpect(status().isNoContent());
		assertThat(body(again.get("/api/appointments/operations")).size()).isZero();
		again.get(a.path()).andExpect(status().isOk()).andExpect(jsonPath("$.state").value("COMPLETED"));
	}

	@Test
	void anotherUserCanNeitherSeeNorUseTheOperation() throws Exception {
		Attempt a = attempt();
		register(a);
		ApiClient other = assistant();

		assertThat(body(other.get("/api/appointments/operations")).size()).isZero();
		other.get(a.path()).andExpect(status().isNotFound());
		other.post(a.path() + "/abandon", null).andExpect(status().isNotFound());
		other.post(a.path() + "/ack", null).andExpect(status().isNotFound());
		other.post("/api/appointments", keyed(a)).andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("OPERATION_UNKNOWN"));
		assertThat(appointmentsOf(a.patient())).isZero();
		assertThat(stateOf(a)).isEqualTo("PENDING");
	}

	@Test
	void operationsNeedWritePermission() throws Exception {
		Attempt a = attempt();
		ApiClient none = nobody();
		none.put(a.path(), plain(a)).andExpect(status().isForbidden());
		none.get("/api/appointments/operations").andExpect(status().isForbidden());
		none.get(a.path()).andExpect(status().isForbidden());
		none.post(a.path() + "/abandon", null).andExpect(status().isForbidden());
		none.post(a.path() + "/ack", null).andExpect(status().isForbidden());
		client().get("/api/appointments/operations").andExpect(status().isUnauthorized());
		a.client().postWithoutCsrf(a.path() + "/abandon", null).andExpect(status().isForbidden());
	}

	@Test
	void anUnregisteredKeyCreatesNothing() throws Exception {
		Attempt a = attempt();
		a.client().post("/api/appointments", keyed(a)).andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("OPERATION_UNKNOWN"));
		assertThat(appointmentsOf(a.patient())).isZero();
	}

	@Test
	void anAbandonedOperationCanNeverCreateAnything() throws Exception {
		Attempt a = attempt();
		register(a);
		a.client().post(a.path() + "/abandon", null).andExpect(status().isOk())
				.andExpect(jsonPath("$.state").value("ABANDONED"));

		a.client().post("/api/appointments", keyed(a)).andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("OPERATION_ABANDONED"));
		a.client().put(a.path(), plain(a)).andExpect(status().isOk()).andExpect(jsonPath("$.state").value("ABANDONED"));
		assertThat(appointmentsOf(a.patient())).isZero();
		assertThatThrownBy(() -> jdbc.sql("UPDATE appointment_operation SET state = 'PENDING', resolved_at = NULL "
				+ "WHERE idempotency_key = :k").param("k", a.key()).update()).isInstanceOf(DataAccessException.class);
	}

	@Test
	void abandoningACompletedOperationReportsTheAppointmentAndKeepsIt() throws Exception {
		Attempt a = attempt();
		register(a);
		String id = create(a);
		a.client().post(a.path() + "/abandon", null).andExpect(status().isOk())
				.andExpect(jsonPath("$.state").value("COMPLETED")).andExpect(jsonPath("$.appointmentId").value(id));
		assertThat(statusOf(id)).isEqualTo("PROGRAMADA");
	}

	@Test
	void theSameKeyWithDifferentDataIsRefusedAndAudited() throws Exception {
		Attempt a = attempt();
		register(a);
		String other = appointmentBody(a.patient(), a.start(), 45);
		a.client().put(a.path(), other).andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("IDEMPOTENCY_MISMATCH"));
		String id = create(a);
		a.client().post("/api/appointments",
				appointmentBody(createPatient(a.client()), a.start(), 30, "idempotencyKey", a.key().toString()))
				.andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("IDEMPOTENCY_MISMATCH"));

		assertThat(appointmentsOf(a.patient())).isOne();
		assertThat(statusOf(id)).isEqualTo("PROGRAMADA");
		assertThat(auditCount("APPOINTMENT_CREATED", a.email())).isEqualTo(3); // one success, two refusals
	}

	@Test
	void onlyOneUnresolvedOperationPerUserAndPatient() throws Exception {
		Attempt a = attempt();
		register(a);
		UUID second = UUID.randomUUID();
		String later = appointmentBody(a.patient(), futureSlot(), 30);
		a.client().put(OPS + second, later).andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("OPERATION_PENDING"));
		a.client().post(a.path() + "/abandon", null).andExpect(status().isOk());
		a.client().put(OPS + second, later).andExpect(status().isCreated());
	}

	@Test
	void aRefusalBeforeSavingLeavesTheOperationPendingAndNothingWritten() throws Exception {
		Attempt a = attempt();
		register(a);
		String taken = createAppointment(a.client(), createPatient(a.client()), a.start());

		a.client().post("/api/appointments", keyed(a)).andExpect(status().isConflict());
		assertThat(appointmentsOf(a.patient())).isZero();
		assertThat(stateOf(a)).isEqualTo("PENDING");

		forceStatus(taken, "CANCELADA");
		create(a); // the same key still works: nothing had been decided
		assertThat(stateOf(a)).isEqualTo("COMPLETED");
	}

	@Test
	void aFailureInTheMiddleOfTheTransactionLeavesNeitherAppointmentNorResult() throws Exception {
		Attempt a = attempt();
		register(a);
		doThrow(new IllegalStateException("synthetic failure")).when(operations).complete(any(), any(), any());
		a.client().post("/api/appointments", keyed(a)).andExpect(status().isInternalServerError());
		org.mockito.Mockito.reset(operations);

		assertThat(appointmentsOf(a.patient())).isZero();
		assertThat(stateOf(a)).isEqualTo("PENDING");
		assertThat(auditCount("APPOINTMENT_CREATED", a.email())).isZero();
		create(a);
		assertThat(appointmentsOf(a.patient())).isOne();
	}

	@Test
	void aPreviousCancelledAppointmentDoesNotStandForTheNewOperation() throws Exception {
		Attempt a = attempt();
		String old = createAppointment(a.client(), a.patient(), a.start());
		forceStatus(old, "CANCELADA");
		register(a);
		a.client().get(a.path()).andExpect(jsonPath("$.state").value("PENDING"));
		String id = create(a);
		assertThat(id).isNotEqualTo(old);
		assertThat(statusOf(old)).isEqualTo("CANCELADA");
	}

	@Test
	void cancelledAndMissedAppointmentsStayCompletedWithTheirPresentStatus() throws Exception {
		for (String present : List.of("CANCELADA", "NO_ASISTIO")) {
			Attempt a = attempt();
			register(a);
			String id = create(a);
			forceStatus(id, present);

			a.client().get(a.path()).andExpect(jsonPath("$.state").value("COMPLETED"))
					.andExpect(jsonPath("$.appointmentStatus").value(present));
			a.client().post("/api/appointments", keyed(a)).andExpect(status().isOk())
					.andExpect(jsonPath("$.id").value(id)).andExpect(jsonPath("$.status").value(present));
			assertThat(appointmentsOf(a.patient())).isOne();
		}
	}

	@Test
	void aRescheduledAppointmentIsStillTheResultOfItsOperation() throws Exception {
		Attempt a = attempt();
		register(a);
		String id = create(a);
		for (String to : List.of("PENDIENTE_CONFIRMACION", "CONFIRMADA")) {
			a.client().post("/api/appointments/" + id + "/transition", "{\"to\":\"" + to + "\"}")
					.andExpect(status().isOk());
		}
		Instant later = futureSlot();
		a.client().post("/api/appointments/" + id + "/reschedule",
				"{\"startsAt\":\"" + later + "\",\"reason\":\"Cambio de prueba\"}")
				.andExpect(status().isOk());

		a.client().get(a.path()).andExpect(jsonPath("$.appointmentId").value(id))
				.andExpect(jsonPath("$.appointmentStatus").value("REPROGRAMADA"));
		a.client().post("/api/appointments", keyed(a)).andExpect(status().isOk()).andExpect(jsonPath("$.id").value(id));
		assertThat(appointmentsOf(a.patient())).isEqualTo(2); // the original and its replacement, nothing else
	}

	@Test
	void simultaneousRequestsWithOneKeyCreateExactlyOneAppointment() throws Exception {
		Attempt a = attempt();
		register(a);
		List<Callable<String>> requests = new ArrayList<>();
		for (int i = 0; i < 6; i++) {
			ApiClient session = loggedIn(a.email());
			requests.add(() -> {
				var result = session.post("/api/appointments", keyed(a));
				return result.andReturn().getResponse().getStatus() + " " + body(result).get("id").asString();
			});
		}
		List<String> results = together(requests);

		assertThat(results).filteredOn(r -> r.startsWith("201")).hasSize(1);
		assertThat(results).filteredOn(r -> r.startsWith("200")).hasSize(5);
		assertThat(results.stream().map(r -> r.substring(4)).distinct()).hasSize(1);
		assertThat(appointmentsOf(a.patient())).isOne();
	}

	@Test
	void simultaneousRegistrationsOfTwoTabsLeaveOnePendingOperation() throws Exception {
		Attempt a = attempt();
		List<Callable<Integer>> tabs = new ArrayList<>();
		for (int i = 0; i < 6; i++) {
			ApiClient session = loggedIn(a.email());
			String path = OPS + UUID.randomUUID();
			tabs.add(() -> session.put(path, plain(a)).andReturn().getResponse().getStatus());
		}
		List<Integer> statuses = together(tabs);

		assertThat(statuses).filteredOn(s -> s == 201).hasSize(1);
		assertThat(statuses).filteredOn(s -> s == 409).hasSize(5);
	}

	@Test
	void abandoningWhileCreatingEndsInOneOfTheTwoNeverBoth() throws Exception {
		for (int round = 0; round < 8; round++) {
			Attempt a = attempt();
			register(a);
			ApiClient other = loggedIn(a.email());
			together(List.<Callable<Integer>>of(
					() -> a.client().post("/api/appointments", keyed(a)).andReturn().getResponse().getStatus(),
					() -> other.post(a.path() + "/abandon", null).andReturn().getResponse().getStatus()));

			String state = stateOf(a);
			assertThat(state).isIn("COMPLETED", "ABANDONED");
			assertThat(appointmentsOf(a.patient())).isEqualTo(state.equals("COMPLETED") ? 1 : 0);
		}
	}

	@Test
	void aClientWithoutKeyKeepsThePreviousBehaviour() throws Exception {
		Attempt a = attempt();
		createAppointment(a.client(), a.patient(), a.start());
		assertThat(count("SELECT count(*) FROM appointment_operation WHERE patient_id = :p1",
				UUID.fromString(a.patient()))).isZero();
	}

	@Test
	void aReplayStillAnswersOnceThePatientIsNoLongerActive() throws Exception {
		Attempt a = attempt();
		register(a);
		String id = create(a);
		admin().post("/api/patients/" + a.patient() + "/deactivate", "{\"reason\":\"Motivo de prueba\"}")
				.andExpect(status().isOk());

		a.client().post("/api/appointments", keyed(a)).andExpect(status().isOk()).andExpect(jsonPath("$.id").value(id));
	}

	@Test
	void aResolvedOperationCannotChangeItsResult() throws Exception {
		Attempt a = attempt();
		register(a);
		create(a);
		assertThatThrownBy(() -> jdbc.sql("UPDATE appointment_operation SET state = 'ABANDONED', appointment_id = NULL "
				+ "WHERE idempotency_key = :k").param("k", a.key()).update()).isInstanceOf(DataAccessException.class);
		assertThat(stateOf(a)).isEqualTo("COMPLETED");
	}

	@Test
	void theApplicationCannotDeleteAKeyUnderRetention() throws Exception {
		Attempt a = attempt();
		register(a);
		assertThatThrownBy(() -> jdbc.sql("DELETE FROM appointment_operation WHERE idempotency_key = :k")
				.param("k", a.key()).update()).isInstanceOf(DataAccessException.class);
		assertThat(stateOf(a)).isEqualTo("PENDING");
	}
}
