package com.sonrisa.finance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.JsonNode;

/** Work orders (RF-090..RF-098, CA-37, CA-38). Synthetic data only. */
class OrderApiTest extends FinanceTestSupport {

	@Test
	void creatingAnOrderSnapshotsTheTariffAndStartsInCreada() throws Exception {
		Actor dentist = actor("DENTIST");
		UUID patient = patient();
		UUID service = serviceWithTariff(dentist, "700000");
		JsonNode order = createOrder(dentist, patient, service, "700000");
		assertThat(order.get("number").asString()).matches("OT-\\d{6}");
		assertThat(order.get("status").asString()).isEqualTo("CREADA");
		assertThat(order.get("agreedAmount").asString()).isEqualTo("700000");
		assertThat(order.get("appliedAmount").asString()).isEqualTo("0");
		assertThat(order.get("outstandingAmount").asString()).isEqualTo("700000");
		JsonNode item = order.get("items").get(0);
		assertThat(item.get("priceSource").asString()).isEqualTo("CATALOG");
		assertThat(item.get("referenceAmount").asString()).isEqualTo("700000");
		assertThat(item.get("lineAmount").asString()).isEqualTo("700000");
		assertThat(order.get("events").get(0).get("kind").asString()).isEqualTo("CREATED");
		assertThat(order.get("events").get(0).get("actorName").asString()).isEqualTo("Usuario de prueba");
		assertThat(auditCount("FINANCE_ORDER_CREATED", dentist.email())).isEqualTo(1);
		// the audit trail carries ids and amounts, never the free text
		assertThat(jdbc.sql("SELECT details::text FROM audit_event WHERE event_type = 'FINANCE_ORDER_CREATED' AND actor_email = :e")
				.param("e", dentist.email()).query(String.class).single()).doesNotContain("Trabajo sintetico").contains(order.get("id").asString());
	}

	@Test
	void numbersAreConsecutiveAndAnIdempotencyKeyDoesNotDuplicateTheOrder() throws Exception {
		Actor dentist = actor("DENTIST");
		UUID patient = patient();
		UUID service = serviceWithTariff(dentist, "100");
		String body = orderBody(patient, service, "100", null);
		JsonNode first = json(dentist.client().post("/api/finance/orders", body).andExpect(status().isCreated()));
		JsonNode again = json(dentist.client().post("/api/finance/orders", body).andExpect(status().isOk()));
		assertThat(again.get("id").asString()).isEqualTo(first.get("id").asString());
		JsonNode second = createOrder(dentist, patient, service, "100");
		int a = Integer.parseInt(first.get("number").asString().substring(3));
		int b = Integer.parseInt(second.get("number").asString().substring(3));
		assertThat(b).isGreaterThan(a);
		assertThat(count("SELECT count(*) FROM work_order WHERE patient_id = '" + patient + "'")).isEqualTo(2);
	}

	@Test
	void aCustomPriceNeedsAReasonAndNeverChangesTheCatalogTariff() throws Exception {
		Actor dentist = actor("DENTIST");
		UUID patient = patient();
		UUID service = serviceWithTariff(dentist, "100000");
		dentist.client().post("/api/finance/orders", orderBody(patient, service, "80000", null)).andExpect(status().isUnprocessableEntity());
		JsonNode order = json(dentist.client().post("/api/finance/orders", orderBody(patient, service, "80000", "Descuento acordado"))
				.andExpect(status().isCreated()));
		JsonNode item = order.get("items").get(0);
		assertThat(item.get("priceSource").asString()).isEqualTo("CUSTOM");
		assertThat(item.get("customReason").asString()).isEqualTo("Descuento acordado");
		assertThat(item.get("unitAmount").asString()).isEqualTo("80000");
		assertThat(item.get("referenceAmount").asString()).isEqualTo("100000");
		assertThat(json(dentist.client().get("/api/services/" + service)).get("currentPrice").get("amount").asString()).isEqualTo("100000");
		// without a catalog service the price is custom by nature: it needs a reason too
		dentist.client().post("/api/finance/orders", orderBody(patient, null, "5000", null)).andExpect(status().isUnprocessableEntity());
		JsonNode free = json(dentist.client().post("/api/finance/orders", orderBody(patient, null, "1250.50", "Trabajo externo"))
				.andExpect(status().isCreated()));
		assertThat(free.get("agreedAmount").asString()).isEqualTo("1250.50");
	}

	@Test
	void aTariffChangeNeverAltersAnExistingOrder() throws Exception {
		Actor dentist = actor("DENTIST");
		UUID patient = patient();
		UUID service = serviceWithTariff(dentist, "100000");
		JsonNode before = createOrder(dentist, patient, service, "100000");
		dentist.client().post("/api/services/" + service + "/prices", tariffBody("FIXED", "150000", null, "Aumento", true)).andExpect(status().isCreated());
		JsonNode after = json(dentist.client().get("/api/finance/orders/" + before.get("id").asString()));
		assertThat(after.get("agreedAmount").asString()).isEqualTo("100000");
		assertThat(after.get("items").get(0).get("referenceAmount").asString()).isEqualTo("100000");
		// the new tariff applies to the next order
		JsonNode next = createOrder(dentist, patient, service, "150000");
		assertThat(next.get("items").get(0).get("priceSource").asString()).isEqualTo("CATALOG");
	}

	@Test
	void creationRejectsWhatCa37Forbids() throws Exception {
		Actor dentist = actor("DENTIST");
		UUID patient = patient();
		UUID noTariff = service();
		UUID service = serviceWithTariff(dentist, "100");
		// a service whose tariff is only pending cannot be used (RF-088)
		dentist.client().post("/api/services/" + noTariff + "/prices", tariffBody("FIXED", "100", null, "Pendiente", false));
		dentist.client().post("/api/finance/orders", orderBody(patient, noTariff, "100", null)).andExpect(status().isUnprocessableEntity())
				.andExpect(jsonPath("$.code").value("TARIFF_NOT_VALIDATED"));
		dentist.client().post("/api/finance/orders", orderBody(UUID.randomUUID(), service, "100", null)).andExpect(status().isNotFound());
		dentist.client().post("/api/finance/orders", "{\"idempotencyKey\":\"abc\",\"description\":\"x\",\"items\":[]}").andExpect(status().isUnprocessableEntity());
		dentist.client().post("/api/finance/orders", "{\"patientId\":\"" + patient + "\",\"idempotencyKey\":\"abc\",\"description\":\"x\",\"items\":[]}")
				.andExpect(status().isUnprocessableEntity());
		for (String bad : new String[] { "0", "-1", "10.123", "abc" }) {
			dentist.client().post("/api/finance/orders", orderBody(patient, service, bad, "motivo")).andExpect(status().isUnprocessableEntity());
		}
		dentist.client().post("/api/finance/orders", orderBody(patient, UUID.randomUUID(), "100", "motivo")).andExpect(status().isNotFound());
		assertThat(count("SELECT count(*) FROM work_order WHERE patient_id = '" + patient + "'")).isZero();
	}

	@Test
	void adjustmentsAreAppendOnlyWithReasonAndNeverOverwriteTheValue() throws Exception {
		Actor dentist = actor("DENTIST");
		UUID patient = patient();
		UUID service = serviceWithTariff(dentist, "100000");
		String id = createOrder(dentist, patient, service, "100000").get("id").asString();
		String url = "/api/finance/orders/" + id + "/adjustments";
		dentist.client().post(url, "{\"kind\":\"INCREASE\",\"amount\":\"5000.50\",\"reason\":\"Trabajo adicional\"}").andExpect(status().isOk())
				.andExpect(jsonPath("$.agreedAmount").value("105000.50")).andExpect(jsonPath("$.adjustments[0].reason").value("Trabajo adicional"));
		dentist.client().post(url, "{\"kind\":\"DECREASE\",\"amount\":\"10000\",\"reason\":\"Cortesia\"}").andExpect(status().isOk())
				.andExpect(jsonPath("$.agreedAmount").value("95000.50"));
		dentist.client().post(url, "{\"kind\":\"DECREASE\",\"amount\":\"10000\",\"reason\":\" \"}").andExpect(status().isUnprocessableEntity());
		dentist.client().post(url, "{\"kind\":\"DECREASE\",\"amount\":\"900000\",\"reason\":\"Demasiado\"}").andExpect(status().isUnprocessableEntity());
		dentist.client().post(url, "{\"kind\":\"OTHER\",\"amount\":\"1\",\"reason\":\"x\"}").andExpect(status().isUnprocessableEntity());
		JsonNode order = json(dentist.client().get("/api/finance/orders/" + id));
		assertThat(order.get("adjustments")).hasSize(2);
		assertThat(order.get("items").get(0).get("unitAmount").asString()).isEqualTo("100000");
		assertThat(order.get("events").findValuesAsString("kind")).containsExactly("CREATED", "ADJUSTED", "ADJUSTED");
		assertThat(auditCount("FINANCE_ORDER_ADJUSTED", dentist.email())).isEqualTo(2);
	}

	@Test
	void theWholeLifecycleFollowsTable1331AndRecordsEveryDateAndEvent() throws Exception {
		Actor dentist = actor("DENTIST");
		UUID patient = patient();
		UUID service = serviceWithTariff(dentist, "100000");
		String id = createOrder(dentist, patient, service, "100000").get("id").asString();
		for (String next : new String[] { "PENDIENTE_IMPRESION", "IMPRESION_REALIZADA", "EN_LABORATORIO", "RECIBIDA_LABORATORIO" }) {
			transition(dentist, id, next).andExpect(status().isOk()).andExpect(jsonPath("$.status").value(next));
		}
		// resending for an adjustment is allowed but needs a reason
		transition(dentist, id, "EN_LABORATORIO").andExpect(status().isUnprocessableEntity());
		dentist.client().post("/api/finance/orders/" + id + "/transition", "{\"toStatus\":\"EN_LABORATORIO\",\"reason\":\"Ajuste de color\"}")
				.andExpect(status().isOk());
		transition(dentist, id, "RECIBIDA_LABORATORIO").andExpect(status().isOk());
		transition(dentist, id, "LISTA_PARA_ENTREGA").andExpect(status().isOk());
		JsonNode before = json(dentist.client().get("/api/finance/orders/" + id));
		assertThat(before.get("dates").get("impressionTakenAt").isNull()).isFalse();
		assertThat(before.get("dates").get("sentToLabAt").isNull()).isFalse();
		assertThat(before.get("dates").get("receivedFromLabAt").isNull()).isFalse();
		assertThat(before.get("dates").get("deliveredAt").isNull()).isTrue();
		// delivery needs who receives
		dentist.client().post("/api/finance/orders/" + id + "/transition", "{\"toStatus\":\"ENTREGADA\",\"confirmDeliveryWithBalance\":true}")
				.andExpect(status().isUnprocessableEntity());
		dentist.client().post("/api/finance/orders/" + id + "/transition",
				"{\"toStatus\":\"ENTREGADA\",\"receivedByName\":\"Paciente Sintetico\",\"confirmDeliveryWithBalance\":true}")
				.andExpect(status().isOk()).andExpect(jsonPath("$.status").value("ENTREGADA"))
				.andExpect(jsonPath("$.dates.receivedByName").value("Paciente Sintetico"))
				.andExpect(jsonPath("$.dates.deliveredByName").value("Usuario de prueba"));
		JsonNode done = json(dentist.client().get("/api/finance/orders/" + id));
		assertThat(done.get("dates").get("deliveredAt").isNull()).isFalse();
		assertThat(done.get("events")).hasSize(9);
		assertThat(auditCount("FINANCE_ORDER_TRANSITIONED", dentist.email())).isEqualTo(8);
		// a final state accepts nothing more: no transition, no adjustment, no cancellation
		transition(dentist, id, "LISTA_PARA_ENTREGA").andExpect(status().isUnprocessableEntity());
		dentist.client().post("/api/finance/orders/" + id + "/adjustments", "{\"kind\":\"INCREASE\",\"amount\":\"1\",\"reason\":\"x\"}")
				.andExpect(status().isConflict());
		dentist.client().post("/api/finance/orders/" + id + "/cancel", "{\"reason\":\"tarde\"}").andExpect(status().isUnprocessableEntity());
	}

	@Test
	void aTransitionNotListedIsRejectedWithItsCodeAndLeavesAFailureAudit() throws Exception {
		Actor dentist = actor("DENTIST");
		UUID service = serviceWithTariff(dentist, "100");
		String id = createOrder(dentist, patient(), service, "100").get("id").asString();
		// CA-38: CREADA -> ENTREGADA (and the other jumps) are not allowed
		for (String bad : new String[] { "ENTREGADA", "EN_LABORATORIO", "RECIBIDA_LABORATORIO", "IMPRESION_REALIZADA", "CREADA" }) {
			transition(dentist, id, bad).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("INVALID_TRANSITION"));
		}
		transition(dentist, id, "INEXISTENTE").andExpect(status().isUnprocessableEntity());
		transition(dentist, id, "CANCELADA").andExpect(status().isUnprocessableEntity());
		assertThat(json(dentist.client().get("/api/finance/orders/" + id)).get("status").asString()).isEqualTo("CREADA");
		assertThat(count("SELECT count(*) FROM audit_event WHERE event_type = 'FINANCE_ORDER_TRANSITIONED' AND outcome = 'FAILURE' AND actor_email = '"
				+ dentist.email() + "'")).isEqualTo(5);
		// a job without laboratory can go straight to LISTA_PARA_ENTREGA
		transition(dentist, id, "LISTA_PARA_ENTREGA").andExpect(status().isOk());
	}

	@Test
	void deliveringWithAnOutstandingBalanceWarnsUntilExplicitlyConfirmed() throws Exception {
		Actor dentist = actor("DENTIST");
		UUID service = serviceWithTariff(dentist, "100");
		String id = createOrder(dentist, patient(), service, "100").get("id").asString();
		transition(dentist, id, "LISTA_PARA_ENTREGA").andExpect(status().isOk());
		String deliver = "{\"toStatus\":\"ENTREGADA\",\"receivedByName\":\"Acudiente Sintetico\"}";
		dentist.client().post("/api/finance/orders/" + id + "/transition", deliver).andExpect(status().isUnprocessableEntity())
				.andExpect(jsonPath("$.code").value("BALANCE_PENDING"));
		assertThat(json(dentist.client().get("/api/finance/orders/" + id)).get("status").asString()).isEqualTo("LISTA_PARA_ENTREGA");
		assertThat(count("SELECT count(*) FROM audit_event WHERE event_type = 'FINANCE_ORDER_TRANSITIONED' AND outcome = 'FAILURE' AND actor_email = '"
				+ dentist.email() + "' AND details->>'code' = 'BALANCE_PENDING'")).isEqualTo(1);
		dentist.client().post("/api/finance/orders/" + id + "/transition", deliver.replace("}", ",\"confirmDeliveryWithBalance\":true}"))
				.andExpect(status().isOk());
	}

	@Test
	void cancellingNeedsAReasonKeepsTheHistoryAndIsFinal() throws Exception {
		Actor dentist = actor("DENTIST");
		UUID service = serviceWithTariff(dentist, "100");
		String id = createOrder(dentist, patient(), service, "100").get("id").asString();
		String url = "/api/finance/orders/" + id + "/cancel";
		dentist.client().post(url, "{\"reason\":\" \"}").andExpect(status().isUnprocessableEntity());
		dentist.client().post(url, "{\"reason\":\"Ya no lo requiere\",\"paymentsDisposition\":\"NADA\"}").andExpect(status().isUnprocessableEntity());
		dentist.client().post(url, "{\"reason\":\"Ya no lo requiere\"}").andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CANCELADA"));
		JsonNode order = json(dentist.client().get("/api/finance/orders/" + id));
		JsonNode last = order.get("events").get(order.get("events").size() - 1);
		assertThat(last.get("kind").asString()).isEqualTo("CANCELLED");
		assertThat(last.get("reason").asString()).isEqualTo("Ya no lo requiere");
		assertThat(auditCount("FINANCE_ORDER_CANCELLED", dentist.email())).isEqualTo(1);
		transition(dentist, id, "PENDIENTE_IMPRESION").andExpect(status().isUnprocessableEntity());
		dentist.client().post(url, "{\"reason\":\"otra vez\"}").andExpect(status().isUnprocessableEntity());
	}

	@Test
	void twoConcurrentTransitionsOfTheSameOrderApplyExactlyOne() throws Exception {
		Actor dentist = actor("DENTIST");
		Actor other = actor("DENTIST");
		UUID service = serviceWithTariff(dentist, "100");
		String id = createOrder(dentist, patient(), service, "100").get("id").asString();
		ExecutorService pool = Executors.newFixedThreadPool(2);
		try {
			List<Callable<Integer>> calls = new ArrayList<>();
			for (Actor actor : List.of(dentist, other)) {
				calls.add(() -> transition(actor, id, "PENDIENTE_IMPRESION").andReturn().getResponse().getStatus());
			}
			List<Integer> statuses = new ArrayList<>();
			for (Future<Integer> f : pool.invokeAll(calls)) {
				statuses.add(f.get());
			}
			assertThat(statuses).containsExactlyInAnyOrder(200, 422);
		}
		finally {
			pool.shutdownNow();
		}
		assertThat(count("SELECT count(*) FROM work_order_event WHERE order_id = '" + id + "' AND kind = 'TRANSITION'")).isEqualTo(1);
	}

	@Test
	void anOrderLinksOnlyToATreatmentItemOfTheSamePatient() throws Exception {
		Actor dentist = actor("DENTIST");
		UUID patient = patient();
		UUID other = patient();
		UUID service = serviceWithTariff(dentist, "100");
		UUID item = treatmentItem(patient, dentist.id());
		String link = "\"treatmentItemId\":\"" + item + "\",\"description\":\"Trabajo";
		JsonNode order = json(dentist.client().post("/api/finance/orders",
				orderBody(patient, service, "100", null).replace("\"description\":\"Trabajo", link)).andExpect(status().isCreated()));
		assertThat(order.get("treatmentItemId").asString()).isEqualTo(item.toString());
		assertThat(order.get("treatmentPlanId").isNull()).isFalse();
		// read-only label of the plan item, also in the detail and the listing
		assertThat(order.get("treatmentItemName").asString()).isEqualTo("Item sintetico");
		JsonNode detail = json(dentist.client().get("/api/finance/orders/" + order.get("id").asString()).andExpect(status().isOk()));
		assertThat(detail.get("treatmentItemId").asString()).isEqualTo(item.toString());
		assertThat(detail.get("treatmentItemName").asString()).isEqualTo("Item sintetico");
		assertThat(json(dentist.client().get("/api/finance/orders?patientId=" + patient)).get(0).get("treatmentItemName").asString())
				.isEqualTo("Item sintetico");
		// an order without a link carries no label
		assertThat(createOrder(dentist, patient, service, "100").get("treatmentItemName").isNull()).isTrue();
		dentist.client().post("/api/finance/orders", orderBody(other, service, "100", null).replace("\"description\":\"Trabajo", link))
				.andExpect(status().isNotFound());
		// an item that does not exist is a controlled 404, not a 500, and creates nothing
		long orders = count("SELECT count(*) FROM work_order WHERE patient_id = '" + patient + "'");
		String missing = "\"treatmentItemId\":\"" + UUID.randomUUID() + "\",\"description\":\"Trabajo";
		dentist.client().post("/api/finance/orders", orderBody(patient, service, "100", null).replace("\"description\":\"Trabajo", missing))
				.andExpect(status().isNotFound());
		assertThat(count("SELECT count(*) FROM work_order WHERE patient_id = '" + patient + "'")).isEqualTo(orders);
	}

	@Test
	void listingFiltersByPatientAndStatus() throws Exception {
		Actor dentist = actor("DENTIST");
		UUID patient = patient();
		UUID service = serviceWithTariff(dentist, "100");
		String a = createOrder(dentist, patient, service, "100").get("id").asString();
		createOrder(dentist, patient, service, "100");
		createOrder(dentist, patient(), service, "100");
		transition(dentist, a, "LISTA_PARA_ENTREGA").andExpect(status().isOk());
		assertThat(json(dentist.client().get("/api/finance/orders?patientId=" + patient))).hasSize(2);
		JsonNode ready = json(dentist.client().get("/api/finance/orders?patientId=" + patient + "&status=LISTA_PARA_ENTREGA"));
		assertThat(ready).hasSize(1);
		assertThat(ready.get(0).get("id").asString()).isEqualTo(a);
		dentist.client().get("/api/finance/orders?status=NOPE").andExpect(status().isUnprocessableEntity());
		dentist.client().get("/api/finance/orders?patientId=" + UUID.randomUUID()).andExpect(status().isNotFound());
		dentist.client().get("/api/finance/orders/" + UUID.randomUUID()).andExpect(status().isNotFound());
		assertThat(new BigDecimal(json(dentist.client().get("/api/finance/orders/" + a)).get("agreedAmount").asString())).isEqualByComparingTo("100");
	}

	/** A treatment item of the patient's own clinical record (synthetic). */
	private UUID treatmentItem(UUID patient, UUID user) {
		UUID record = UUID.randomUUID();
		jdbc.sql("INSERT INTO clinical_record (id, patient_id, opened_by) VALUES (:id, :p, :u)").param("id", record).param("p", patient).param("u", user).update();
		UUID plan = UUID.randomUUID();
		jdbc.sql("INSERT INTO treatment_plan (id, record_id, title, created_by) VALUES (:id, :r, 'Plan sintetico', :u)").param("id", plan).param("r", record)
				.param("u", user).update();
		UUID item = UUID.randomUUID();
		jdbc.sql("INSERT INTO treatment_item (id, plan_id, record_id, seq, description) VALUES (:id, :p, :r, 1, 'Item sintetico')").param("id", item)
				.param("p", plan).param("r", record).update();
		return item;
	}
}
