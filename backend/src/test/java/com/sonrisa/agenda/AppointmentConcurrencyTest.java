package com.sonrisa.agenda;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;

import com.sonrisa.support.ApiClient;

/** The slot guarantee lives in the database: concurrent reservations of one slot yield exactly one appointment. */
class AppointmentConcurrencyTest extends AgendaTestSupport {

	private static final int THREADS = 6;

	private List<ApiClient> assistants() throws Exception {
		List<ApiClient> clients = new ArrayList<>();
		for (int i = 0; i < THREADS; i++) {
			clients.add(assistant());
		}
		return clients;
	}

	@Test
	void concurrentReservationsOfTheSameSlotCreateExactlyOneAppointment() throws Exception {
		String patient = createPatient(assistant());
		Instant start = futureSlot();
		List<Integer> statuses = runTogether(assistants(), client -> client
				.post("/api/appointments", appointmentBody(patient, start, 30)).andReturn().getResponse().getStatus());

		assertThat(statuses.stream().filter(s -> s == 201).count()).isEqualTo(1);
		assertThat(statuses.stream().filter(s -> s == 409).count()).isEqualTo(THREADS - 1);
		OffsetDateTime at = OffsetDateTime.ofInstant(start, ZoneOffset.UTC);
		assertThat(count("SELECT count(*) FROM appointment WHERE starts_at = :p1", at)).isEqualTo(1);
		// Every loser rolled back completely: only the winner has a reminder.
		assertThat(count("""
				SELECT count(*) FROM appointment_reminder r JOIN appointment a ON a.id = r.appointment_id
				WHERE a.starts_at = :p1""", at)).isEqualTo(1);
	}

	@Test
	void concurrentReservationsOfOverlappingSlotsAllowOnlyOne() throws Exception {
		String patient = createPatient(assistant());
		Instant start = futureSlot();
		AtomicInteger n = new AtomicInteger();
		List<Integer> statuses = runTogether(assistants(), client -> client.post("/api/appointments",
				appointmentBody(patient, start.plus(Duration.ofMinutes(5L * n.getAndIncrement())), 60))
				.andReturn().getResponse().getStatus());
		assertThat(statuses.stream().filter(s -> s == 201).count()).isEqualTo(1);
		assertThat(statuses.stream().filter(s -> s == 409).count()).isEqualTo(THREADS - 1);
	}

	@Test
	void concurrentReservationsOfContiguousSlotsAllSucceed() throws Exception {
		String patient = createPatient(assistant());
		Instant start = futureSlot();
		AtomicInteger n = new AtomicInteger();
		List<Integer> statuses = runTogether(assistants(), client -> client.post("/api/appointments",
				appointmentBody(patient, start.plus(Duration.ofMinutes(20L * n.getAndIncrement())), 20))
				.andReturn().getResponse().getStatus());
		assertThat(statuses).allMatch(s -> s == 201);
	}

	@Test
	void concurrentTransitionsOfTheSameAppointmentApplyOnce() throws Exception {
		ApiClient assistant = assistant();
		String id = createAppointment(assistant, createPatient(assistant), futureSlot());
		List<Integer> statuses = runTogether(assistants(), client -> client.post(
				"/api/appointments/" + id + "/transition", "{\"to\":\"CANCELADA\",\"reason\":\"Motivo de prueba\"}")
				.andReturn().getResponse().getStatus());
		assertThat(statuses.stream().filter(s -> s == 200).count()).isEqualTo(1);
		assertThat(statuses.stream().filter(s -> s == 409).count()).isEqualTo(THREADS - 1);
		assertThat(count("SELECT count(*) FROM appointment_event WHERE appointment_id = :p1 AND to_status = 'CANCELADA'",
				UUID.fromString(id))).isEqualTo(1);
	}

	private static List<Integer> runTogether(List<ApiClient> clients, Action action) throws Exception {
		ExecutorService pool = Executors.newFixedThreadPool(clients.size());
		try {
			CountDownLatch ready = new CountDownLatch(clients.size());
			CountDownLatch go = new CountDownLatch(1);
			List<Future<Integer>> futures = new ArrayList<>();
			for (ApiClient client : clients) {
				Callable<Integer> task = () -> {
					ready.countDown();
					go.await();
					return action.run(client);
				};
				futures.add(pool.submit(task));
			}
			ready.await();
			go.countDown();
			List<Integer> statuses = new ArrayList<>();
			for (Future<Integer> future : futures) {
				statuses.add(future.get(60, TimeUnit.SECONDS));
			}
			return statuses;
		}
		finally {
			pool.shutdownNow();
		}
	}

	@FunctionalInterface
	private interface Action {
		int run(ApiClient client) throws Exception;
	}
}
