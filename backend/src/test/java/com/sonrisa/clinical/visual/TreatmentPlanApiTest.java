package com.sonrisa.clinical.visual;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.JsonNode;

class TreatmentPlanApiTest extends VisualTestSupport {

	private static Map<String, Object> item(String description, Object... extra) {
		Map<String, Object> m = map("description", description);
		for (int i = 0; i < extra.length; i += 2) {
			m.put((String) extra[i], extra[i + 1]);
		}
		return m;
	}

	private JsonNode createPlan(Scenario s, String title, List<Map<String, Object>> items) throws Exception {
		return body(s.dentist().client().post(s.base() + "/treatment-plans",
				toJson(map("title", title, "objective", "Objetivo de prueba", "alternatives", "Alternativa",
						"risks", "Riesgo", "items", items)))
				.andExpect(status().isCreated()));
	}

	@Test
	void createsAPlanWithItemsServiceNamesAndEvents() throws Exception {
		Scenario s = scenario();
		String service = createService("Resina");
		JsonNode plan = createPlan(s, "Rehabilitación", List.of(
				item("Resina pieza 16", "serviceId", service, "toothCode", 16, "surface", "O", "plannedSessions", 2),
				item("Limpieza")));
		assertThat(plan.get("status").asString()).isEqualTo("PROPUESTO");
		assertThat(plan.get("version").asInt()).isEqualTo(1);
		assertThat(plan.get("author").get("id").asString()).isEqualTo(s.dentist().id().toString());
		assertThat(plan.get("itemCounts").get("total").asInt()).isEqualTo(2);
		assertThat(plan.get("itemCounts").get("pending").asInt()).isEqualTo(2);
		JsonNode first = plan.get("items").get(0);
		assertThat(first.get("seq").asInt()).isEqualTo(1);
		assertThat(first.get("serviceName").asString()).startsWith("Resina");
		assertThat(first.get("toothCode").asInt()).isEqualTo(16);
		assertThat(first.get("surface").asString()).isEqualTo("O");
		assertThat(first.get("plannedSessions").asInt()).isEqualTo(2);
		assertThat(first.get("doneSessions").asInt()).isZero();
		assertThat(first.get("status").asString()).isEqualTo("PENDIENTE");
		assertThat(plan.get("items").get(1).get("seq").asInt()).isEqualTo(2);
		assertThat(plan.get("items").get(1).get("plannedSessions").asInt()).isEqualTo(1);
		assertThat(plan.get("events").get(0).get("eventType").asString()).isEqualTo("PLAN_CREATED");
		assertThat(plan.get("events").size()).isEqualTo(3);

		String id = plan.get("id").asString();
		s.dentist().client().get(s.base() + "/treatment-plans/" + id).andExpect(status().isOk())
				.andExpect(jsonPath("$.items.length()").value(2));
		s.dentist().client().get(s.base() + "/treatment-plans").andExpect(status().isOk())
				.andExpect(jsonPath("$[0].id").value(id)).andExpect(jsonPath("$[0].itemCounts.total").value(2));
		s.dentist().client().get(s.base() + "/treatment-plans?status=PROPUESTO")
				.andExpect(jsonPath("$.length()").value(1));
		s.dentist().client().get(s.base() + "/treatment-plans?status=CANCELADO")
				.andExpect(jsonPath("$.length()").value(0));
		s.dentist().client().get(s.base() + "/treatment-plans?status=OTRO").andExpect(status().isBadRequest());
	}

	@Test
	void rejectsInvalidInactiveOrUnknownServicesAndTeeth() throws Exception {
		Scenario s = scenario();
		String service = createService("Servicio inactivo");
		admin().post("/api/services/" + service + "/deactivate", null).andExpect(status().isOk());
		String body = toJson(map("title", "Plan", "items", List.of(item("Ítem", "serviceId", service))));
		s.dentist().client().post(s.base() + "/treatment-plans", body).andExpect(status().isConflict());
		s.dentist().client().post(s.base() + "/treatment-plans", toJson(map("title", "Plan", "items",
				List.of(item("Ítem", "serviceId", UUID.randomUUID().toString())))))
				.andExpect(status().isNotFound());
		s.dentist().client().post(s.base() + "/treatment-plans", toJson(map("title", "Plan", "items",
				List.of(item("Ítem", "toothCode", 19))))).andExpect(status().isBadRequest());
		s.dentist().client().post(s.base() + "/treatment-plans", toJson(map("title", "Plan", "items",
				List.of(item("Ítem", "surface", "O"))))).andExpect(status().isBadRequest());
		s.dentist().client().post(s.base() + "/treatment-plans", toJson(map("title", "Plan", "items",
				List.of(item("Ítem", "plannedSessions", 51))))).andExpect(status().isBadRequest());
		s.dentist().client().post(s.base() + "/treatment-plans", toJson(map("title", " "))).andExpect(status().isBadRequest());
		// Nothing was persisted by the rejected requests.
		s.dentist().client().get(s.base() + "/treatment-plans").andExpect(jsonPath("$.length()").value(0));
	}

	@Test
	void updateChecksTheVersion() throws Exception {
		Scenario s = scenario();
		JsonNode plan = createPlan(s, "Original", List.of());
		String id = plan.get("id").asString();
		JsonNode updated = body(s.dentist().client().put(s.base() + "/treatment-plans/" + id,
				toJson(map("title", "Editado", "objective", "Nuevo", "version", 1))).andExpect(status().isOk()));
		assertThat(updated.get("title").asString()).isEqualTo("Editado");
		assertThat(updated.get("version").asInt()).isEqualTo(2);
		assertThat(updated.get("alternatives").isNull()).isTrue();
		s.dentist().client().put(s.base() + "/treatment-plans/" + id,
				toJson(map("title", "Desfasado", "version", 1))).andExpect(status().isConflict())
				.andExpect(jsonPath("$.detail").value("El registro cambió mientras lo editabas. Recarga e inténtalo de nuevo."));
	}

	@Test
	void itemsCanBeAddedEditedAndCancelled() throws Exception {
		Scenario s = scenario();
		JsonNode plan = createPlan(s, "Plan", List.of(item("Primero")));
		String planId = plan.get("id").asString();
		String url = s.base() + "/treatment-plans/" + planId + "/items";

		JsonNode added = body(s.dentist().client().post(url, toJson(item("Segundo", "toothCode", 26)))
				.andExpect(status().isCreated()));
		assertThat(added.get("seq").asInt()).isEqualTo(2);
		String itemId = added.get("id").asString();

		JsonNode edited = body(s.dentist().client().put(url + "/" + itemId,
				toJson(item("Segundo editado", "plannedSessions", 3, "version", 1))).andExpect(status().isOk()));
		assertThat(edited.get("description").asString()).isEqualTo("Segundo editado");
		assertThat(edited.get("toothCode").isNull()).isTrue();
		assertThat(edited.get("plannedSessions").asInt()).isEqualTo(3);
		assertThat(edited.get("version").asInt()).isEqualTo(2);
		s.dentist().client().put(url + "/" + itemId, toJson(item("Desfasado", "version", 1)))
				.andExpect(status().isConflict());

		JsonNode cancelled = body(s.dentist().client().post(url + "/" + itemId + "/cancel", "{\"reason\":\"No procede\"}")
				.andExpect(status().isOk()));
		assertThat(cancelled.get("status").asString()).isEqualTo("CANCELADO");
		s.dentist().client().post(url + "/" + itemId + "/cancel", null).andExpect(status().isConflict());
		s.dentist().client().put(url + "/" + itemId, toJson(item("Tarde", "version", 3)))
				.andExpect(status().isConflict());

		JsonNode detail = body(s.dentist().client().get(s.base() + "/treatment-plans/" + planId));
		assertThat(detail.get("status").asString()).isEqualTo("PROPUESTO");
		assertThat(detail.get("itemCounts").get("pending").asInt()).isEqualTo(1);
		assertThat(detail.get("itemCounts").get("cancelled").asInt()).isEqualTo(1);
		assertThat(detail.get("events").size()).isEqualTo(5); // created, item added x2, item updated, item status
	}

	@Test
	void itemsInProgressCannotBeEditedAndDoneSessionsComeFromProcedures() throws Exception {
		Scenario s = scenario();
		JsonNode plan = createPlan(s, "Plan", List.of(item("Endodoncia"), item("Corona")));
		String planId = plan.get("id").asString();
		UUID first = UUID.fromString(plan.get("items").get(0).get("id").asString());
		UUID second = UUID.fromString(plan.get("items").get(1).get("id").asString());
		for (int i = 0; i < 2; i++) {
			jdbc.sql("""
					INSERT INTO encounter_procedure (id, record_id, encounter_id, treatment_item_id, description, created_by)
					VALUES (:id, :r, :e, :i, 'Sesión de prueba', :u)""").param("id", UUID.randomUUID())
					.param("r", s.recordId()).param("e", s.encounterId()).param("i", first)
					.param("u", s.dentist().id()).update();
		}
		jdbc.sql("UPDATE treatment_item SET status = 'EN_CURSO' WHERE id = :id").param("id", first).update();
		jdbc.sql("UPDATE treatment_item SET status = 'REALIZADO' WHERE id = :id").param("id", second).update();

		JsonNode detail = body(s.dentist().client().get(s.base() + "/treatment-plans/" + planId));
		assertThat(detail.get("items").get(0).get("doneSessions").asInt()).isEqualTo(2);
		assertThat(detail.get("items").get(1).get("doneSessions").asInt()).isZero();
		assertThat(detail.get("itemCounts").get("inProgress").asInt()).isEqualTo(1);
		assertThat(detail.get("itemCounts").get("done").asInt()).isEqualTo(1);

		String url = s.base() + "/treatment-plans/" + planId + "/items/";
		s.dentist().client().put(url + first, toJson(item("Cambio", "version", 1))).andExpect(status().isConflict());
		s.dentist().client().post(url + second + "/cancel", null).andExpect(status().isConflict());
		// Cancelling the item in progress leaves only a done item: the plan is completed.
		s.dentist().client().post(url + first + "/cancel", null).andExpect(status().isOk());
		s.dentist().client().get(s.base() + "/treatment-plans/" + planId).andExpect(jsonPath("$.status").value("COMPLETADO"));
		s.dentist().client().post(s.base() + "/treatment-plans/" + planId + "/items", toJson(item("Nuevo")))
				.andExpect(status().isConflict());
	}

	@Test
	void cancellingThePlanCancelsItsOpenItemsAndClosesIt() throws Exception {
		Scenario s = scenario();
		JsonNode plan = createPlan(s, "Plan", List.of(item("A"), item("B"), item("C")));
		String id = plan.get("id").asString();
		UUID done = UUID.fromString(plan.get("items").get(2).get("id").asString());
		jdbc.sql("UPDATE treatment_item SET status = 'REALIZADO' WHERE id = :id").param("id", done).update();

		String url = s.base() + "/treatment-plans/" + id;
		s.dentist().client().post(url + "/status", "{\"to\":\"EN_CURSO\"}").andExpect(status().isBadRequest());
		s.dentist().client().post(url + "/status", "{\"to\":\"COMPLETADO\"}").andExpect(status().isBadRequest());
		JsonNode cancelled = body(s.dentist().client().post(url + "/status", "{\"to\":\"CANCELADO\",\"reason\":\"Paciente desiste\"}")
				.andExpect(status().isOk()));
		assertThat(cancelled.get("status").asString()).isEqualTo("CANCELADO");
		assertThat(cancelled.get("itemCounts").get("cancelled").asInt()).isEqualTo(2);
		assertThat(cancelled.get("itemCounts").get("done").asInt()).isEqualTo(1);
		assertThat(cancelled.get("events").get(cancelled.get("events").size() - 1).get("toStatus").asString())
				.isEqualTo("CANCELADO");

		s.dentist().client().post(url + "/status", "{\"to\":\"CANCELADO\"}").andExpect(status().isConflict());
		s.dentist().client().put(url, toJson(map("title", "Tarde", "version", 99))).andExpect(status().isConflict());
		s.dentist().client().post(url + "/items", toJson(item("Tarde"))).andExpect(status().isConflict());
		s.dentist().client().post(url + "/items/" + done + "/cancel", null).andExpect(status().isConflict());
	}

	@Test
	void storesTheCancellationReasonAndReturnsItLater() throws Exception {
		Scenario s = scenario();
		JsonNode plan = createPlan(s, "Plan", List.of(item("A"), item("B")));
		String id = plan.get("id").asString();
		String url = s.base() + "/treatment-plans/" + id;
		String first = plan.get("items").get(0).get("id").asString();

		s.dentist().client().post(url + "/items/" + first + "/cancel", "{\"reason\":\"  Motivo del item  \"}")
				.andExpect(status().isOk());
		s.dentist().client().post(url + "/status", "{\"to\":\"CANCELADO\",\"reason\":\"Motivo del plan\"}")
				.andExpect(status().isOk());

		JsonNode events = body(s.dentist().client().get(url).andExpect(status().isOk())).get("events");
		assertThat(reasons(events)).containsExactly(
				"ITEM_STATUS:Motivo del item", "PLAN_STATUS:Motivo del plan");
		assertThat(jdbc.sql("SELECT reason FROM treatment_event WHERE plan_id = :p AND reason IS NOT NULL ORDER BY seq")
				.param("p", UUID.fromString(id)).query(String.class).list())
				.containsExactly("Motivo del item", "Motivo del plan");
	}

	@Test
	void cancellingWithoutAReasonStillWorksAndATooLongOneChangesNothing() throws Exception {
		Scenario s = scenario();
		JsonNode plan = createPlan(s, "Plan", List.of(item("A"), item("B")));
		String url = s.base() + "/treatment-plans/" + plan.get("id").asString();
		String first = plan.get("items").get(0).get("id").asString();

		s.dentist().client().post(url + "/items/" + first + "/cancel", "{\"reason\":\"" + "x".repeat(301) + "\"}")
				.andExpect(status().isBadRequest());
		s.dentist().client().get(url).andExpect(jsonPath("$.items[0].status").value("PENDIENTE"));
		s.dentist().client().post(url + "/items/" + first + "/cancel", "{\"reason\":\"   \"}")
				.andExpect(status().isOk());
		s.dentist().client().post(url + "/status", "{\"to\":\"CANCELADO\"}").andExpect(status().isOk());

		assertThat(reasons(body(s.dentist().client().get(url)).get("events"))).isEmpty();
	}

	private static List<String> reasons(JsonNode events) {
		return events.valueStream().filter(e -> e.hasNonNull("reason"))
				.map(e -> e.get("eventType").asString() + ":" + e.get("reason").asString()).toList();
	}

	@Test
	void cancellingEveryItemCancelsThePlan() throws Exception {
		Scenario s = scenario();
		JsonNode plan = createPlan(s, "Plan", List.of(item("A")));
		String id = plan.get("id").asString();
		s.dentist().client().post(s.base() + "/treatment-plans/" + id + "/items/"
				+ plan.get("items").get(0).get("id").asString() + "/cancel", null).andExpect(status().isOk());
		s.dentist().client().get(s.base() + "/treatment-plans/" + id).andExpect(jsonPath("$.status").value("CANCELADO"));
	}

	@Test
	void plansAreResolvedThroughThePatientOfTheUrlAndInactivePatientsAreReadOnly() throws Exception {
		Scenario a = scenario();
		JsonNode plan = createPlan(a, "Plan de A", List.of(item("A")));
		String planId = plan.get("id").asString();
		String itemId = plan.get("items").get(0).get("id").asString();
		String patientB = createPatient();
		openRecord(patientB, a.dentist().id());
		String baseB = "/api/patients/" + patientB + "/clinical-record/treatment-plans";
		a.dentist().client().get(baseB).andExpect(jsonPath("$.length()").value(0));
		a.dentist().client().get(baseB + "/" + planId).andExpect(status().isNotFound());
		a.dentist().client().put(baseB + "/" + planId, toJson(map("title", "X", "version", 1)))
				.andExpect(status().isNotFound());
		a.dentist().client().post(baseB + "/" + planId + "/status", "{\"to\":\"CANCELADO\"}")
				.andExpect(status().isNotFound());
		a.dentist().client().post(baseB + "/" + planId + "/items", toJson(item("X"))).andExpect(status().isNotFound());
		a.dentist().client().put(baseB + "/" + planId + "/items/" + itemId, toJson(item("X", "version", 1)))
				.andExpect(status().isNotFound());
		a.dentist().client().post(baseB + "/" + planId + "/items/" + itemId + "/cancel", null)
				.andExpect(status().isNotFound());
		a.dentist().client().get("/api/patients/" + UUID.randomUUID() + "/clinical-record/treatment-plans")
				.andExpect(status().isNotFound());

		deactivatePatient(a.patientId());
		String base = a.base() + "/treatment-plans";
		a.dentist().client().get(base + "/" + planId).andExpect(status().isOk());
		a.dentist().client().post(base, toJson(map("title", "Nuevo"))).andExpect(status().isConflict());
		a.dentist().client().post(base + "/" + planId + "/status", "{\"to\":\"CANCELADO\"}")
				.andExpect(status().isConflict());
		a.dentist().client().post(base + "/" + planId + "/items", toJson(item("X"))).andExpect(status().isConflict());
	}

	@Test
	void auditRecordsIdsAndKindsButNeverPlanText() throws Exception {
		Scenario s = scenario();
		String secret = "PLAN-SECRETO-" + uniqueToken();
		JsonNode plan = body(s.dentist().client().post(s.base() + "/treatment-plans",
				toJson(map("title", secret, "objective", secret, "items", List.of(item(secret)))))
				.andExpect(status().isCreated()));
		s.dentist().client().post(s.base() + "/treatment-plans/" + plan.get("id").asString() + "/items",
				toJson(item(secret))).andExpect(status().isCreated());
		assertThat(auditCount("CLINICAL_ENTRY_CREATED", s.dentist().email())).isEqualTo(3); // plan + two items
		assertThat(auditDetailsContaining(secret)).isZero();
		assertThat(jdbc.sql("""
				SELECT count(*) FROM audit_event WHERE actor_email = :e AND CAST(details AS text) LIKE '%PLAN_ITEM%'""")
				.param("e", s.dentist().email()).query(Long.class).single()).isEqualTo(2);
	}
}
