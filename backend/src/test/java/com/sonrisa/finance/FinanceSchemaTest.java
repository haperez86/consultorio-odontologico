package com.sonrisa.finance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;

/**
 * Database guarantees of V21 and V22: tariffs are decided once and never rewritten, work orders move only through the table
 * 13.3.1 and freeze in a final state, items, adjustments and events are append-only, and nothing is truncated or deleted.
 * Everything is checked directly in SQL, behind the API. Synthetic data only.
 */
class FinanceSchemaTest extends FinanceTestSupport {

	private UUID user() {
		return users.findByEmail(createUser("ADMIN")).orElseThrow().id();
	}

	private UUID order(UUID patient, UUID user) {
		UUID id = UUID.randomUUID();
		jdbc.sql("INSERT INTO work_order (id, patient_id, description, idempotency_key, created_by) VALUES (:id, :p, 'Trabajo sintetico', :k, :u)")
				.param("id", id).param("p", patient).param("k", "k-" + id).param("u", user).update();
		return id;
	}

	private void item(UUID order, String amount) {
		jdbc.sql("""
				INSERT INTO work_order_item (id, order_id, seq, description, quantity, unit_amount, price_source, custom_reason)
				VALUES (:id, :o, 1, 'Item sintetico', 1, :a::numeric, 'CUSTOM', 'Precio sintetico')""")
				.param("id", UUID.randomUUID()).param("o", order).param("a", amount).update();
	}

	private void setStatus(UUID order, String status) {
		jdbc.sql("UPDATE work_order SET status = :s WHERE id = :id").param("s", status).param("id", order).update();
	}

	private void rejected(String sql, UUID id) {
		assertThatThrownBy(() -> jdbc.sql(sql).param("id", id).update()).isInstanceOf(DataAccessException.class);
	}

	// ---- tariffs -----------------------------------------------------------------------------------------------------

	@Test
	void aTariffIsDecidedOnceAndNeverRewrittenOrDeleted() {
		UUID user = user();
		UUID service = service();
		UUID id = UUID.randomUUID();
		jdbc.sql("INSERT INTO service_price (id, service_id, price_type, amount, valid_from, reason, proposed_by) VALUES (:id, :s, 'FIXED', 100, current_date, 'Propuesta', :u)")
				.param("id", id).param("s", service).param("u", user).update();
		// the proposal itself never changes
		rejected("UPDATE service_price SET amount = 1 WHERE id = :id", id);
		rejected("UPDATE service_price SET valid_from = current_date + 9 WHERE id = :id", id);
		rejected("DELETE FROM service_price WHERE id = :id", id);
		// a decision needs its author; without it the row stays pending
		rejected("UPDATE service_price SET status = 'VALIDADA' WHERE id = :id", id);
		rejected("UPDATE service_price SET status = 'RECHAZADA', decided_by = (SELECT id FROM app_user LIMIT 1), decided_at = now() WHERE id = :id", id);
		jdbc.sql("UPDATE service_price SET status = 'VALIDADA', decided_by = :u, decided_at = now() WHERE id = :id").param("u", user).param("id", id).update();
		// decided: final
		rejected("UPDATE service_price SET decision_reason = 'tarde' WHERE id = :id", id);
		rejected("UPDATE service_price SET status = 'PENDIENTE_VALIDACION', decided_by = NULL, decided_at = NULL WHERE id = :id", id);
		assertThatThrownBy(() -> jdbc.sql("TRUNCATE service_price").update()).isInstanceOf(DataAccessException.class);
		assertThat(count("SELECT count(*) FROM service_price WHERE id = '" + id + "' AND status = 'VALIDADA'")).isEqualTo(1);
	}

	@Test
	void tariffAmountsAndCategoriesAreConstrained() {
		UUID user = user();
		UUID service = service();
		assertThatThrownBy(() -> jdbc.sql("INSERT INTO service_price (id, service_id, price_type, amount, valid_from, reason, proposed_by) VALUES (:id, :s, 'FIXED', -1, current_date, 'x', :u)")
				.param("id", UUID.randomUUID()).param("s", service).param("u", user).update()).isInstanceOf(DataAccessException.class);
		assertThatThrownBy(() -> jdbc.sql("INSERT INTO service_price (id, service_id, price_type, amount, valid_from, reason, proposed_by) VALUES (:id, :s, 'FIXED', 1, current_date, ' ', :u)")
				.param("id", UUID.randomUUID()).param("s", service).param("u", user).update()).isInstanceOf(DataAccessException.class);
		assertThatThrownBy(() -> jdbc.sql("INSERT INTO service_category (id, code, label, created_by) VALUES (:id, 'x', 'Etiqueta', :u)")
				.param("id", UUID.randomUUID()).param("u", user).update()).isInstanceOf(DataAccessException.class);
		assertThatThrownBy(() -> jdbc.sql("UPDATE service SET parent_service_id = id WHERE id = :id").param("id", service).update())
				.isInstanceOf(DataAccessException.class);
	}

	// ---- work orders ---------------------------------------------------------------------------------------------------

	@Test
	void aWorkOrderGetsItsReadableNumberAndOnlyItsStateAndDatesCanChange() {
		UUID user = user();
		UUID patient = patient();
		UUID order = order(patient, user);
		String number = jdbc.sql("SELECT number FROM work_order WHERE id = :id").param("id", order).query(String.class).single();
		assertThat(number).matches("OT-\\d{6}");
		rejected("UPDATE work_order SET description = 'otra' WHERE id = :id", order);
		rejected("UPDATE work_order SET number = 'OT-999999' WHERE id = :id", order);
		rejected("UPDATE work_order SET patient_id = (SELECT id FROM patient WHERE id <> patient_id LIMIT 1) WHERE id = :id", order);
		rejected("DELETE FROM work_order WHERE id = :id", order);
		assertThatThrownBy(() -> jdbc.sql("TRUNCATE work_order").update()).isInstanceOf(DataAccessException.class);
		// it is always born in CREADA
		assertThatThrownBy(() -> jdbc.sql("INSERT INTO work_order (id, patient_id, description, status, idempotency_key, created_by) VALUES (:id, :p, 'x', 'ENTREGADA', 'k', :u)")
				.param("id", UUID.randomUUID()).param("p", patient).param("u", user).update()).isInstanceOf(DataAccessException.class);
		// the same idempotency key of the same patient cannot repeat
		assertThatThrownBy(() -> jdbc.sql("INSERT INTO work_order (id, patient_id, description, idempotency_key, created_by) VALUES (:id, :p, 'x', :k, :u)")
				.param("id", UUID.randomUUID()).param("p", patient).param("k", "k-" + order).param("u", user).update()).isInstanceOf(DataAccessException.class);
	}

	@Test
	void everyTransitionOfTable1331IsEnforcedByTheDatabaseToo() {
		UUID user = user();
		UUID patient = patient();
		UUID order = order(patient, user);
		// CA-38: CREADA -> ENTREGADA and the other jumps
		for (String bad : new String[] { "ENTREGADA", "EN_LABORATORIO", "RECIBIDA_LABORATORIO", "IMPRESION_REALIZADA" }) {
			assertThatThrownBy(() -> setStatus(order, bad)).as(bad).isInstanceOf(DataAccessException.class);
		}
		setStatus(order, "PENDIENTE_IMPRESION");
		// the laboratory states require their dates
		jdbc.sql("UPDATE work_order SET status = 'IMPRESION_REALIZADA', impression_taken_at = now() WHERE id = :id").param("id", order).update();
		assertThatThrownBy(() -> setStatus(order, "EN_LABORATORIO")).isInstanceOf(DataAccessException.class);
		jdbc.sql("UPDATE work_order SET status = 'EN_LABORATORIO', sent_to_lab_at = now() WHERE id = :id").param("id", order).update();
		assertThatThrownBy(() -> setStatus(order, "RECIBIDA_LABORATORIO")).isInstanceOf(DataAccessException.class);
		jdbc.sql("UPDATE work_order SET status = 'RECIBIDA_LABORATORIO', received_from_lab_at = now() WHERE id = :id").param("id", order).update();
		setStatus(order, "EN_LABORATORIO");
		jdbc.sql("UPDATE work_order SET status = 'RECIBIDA_LABORATORIO', received_from_lab_at = now() WHERE id = :id").param("id", order).update();
		setStatus(order, "LISTA_PARA_ENTREGA");
		// delivery needs the date and both names
		assertThatThrownBy(() -> setStatus(order, "ENTREGADA")).isInstanceOf(DataAccessException.class);
		jdbc.sql("UPDATE work_order SET status = 'ENTREGADA', delivered_at = now(), delivered_by_name = 'Quien entrega', received_by_name = 'Quien recibe' WHERE id = :id")
				.param("id", order).update();
		// final: frozen
		assertThatThrownBy(() -> setStatus(order, "CANCELADA")).isInstanceOf(DataAccessException.class);
		rejected("UPDATE work_order SET expected_delivery_on = current_date WHERE id = :id", order);
	}

	@Test
	void itemsAdjustmentsAndEventsAreAppendOnlyAndWrittenOnlyInTheRightState() {
		UUID user = user();
		UUID order = order(patient(), user);
		item(order, "100");
		UUID adjustment = UUID.randomUUID();
		jdbc.sql("INSERT INTO work_order_adjustment (id, order_id, kind, amount, reason, actor) VALUES (:id, :o, 'INCREASE', 10, 'Adicional', :u)")
				.param("id", adjustment).param("o", order).param("u", user).update();
		UUID event = UUID.randomUUID();
		jdbc.sql("INSERT INTO work_order_event (id, order_id, kind, actor) VALUES (:id, :o, 'CREATED', :u)").param("id", event).param("o", order)
				.param("u", user).update();
		UUID item = jdbc.sql("SELECT id FROM work_order_item WHERE order_id = :o").param("o", order).query(UUID.class).single();
		rejected("UPDATE work_order_item SET quantity = 9 WHERE id = :id", item);
		rejected("DELETE FROM work_order_item WHERE id = :id", item);
		rejected("UPDATE work_order_adjustment SET amount = 1 WHERE id = :id", adjustment);
		rejected("DELETE FROM work_order_adjustment WHERE id = :id", adjustment);
		rejected("UPDATE work_order_event SET reason = 'x' WHERE id = :id", event);
		rejected("DELETE FROM work_order_event WHERE id = :id", event);
		for (String table : List.of("work_order_item", "work_order_adjustment", "work_order_event")) {
			assertThatThrownBy(() -> jdbc.sql("TRUNCATE " + table).update()).as(table).isInstanceOf(DataAccessException.class);
		}
		// the agreed value is derived (items plus or minus adjustments), never stored
		assertThat(jdbc.sql("SELECT agreed_amount FROM work_order_value_v WHERE order_id = :o").param("o", order).query(java.math.BigDecimal.class).single())
				.isEqualByComparingTo("110");
		// items only while the order is being created, adjustments only while it is not final
		setStatus(order, "PENDIENTE_IMPRESION");
		assertThatThrownBy(() -> item(order, "5")).isInstanceOf(DataAccessException.class);
		jdbc.sql("INSERT INTO work_order_adjustment (id, order_id, kind, amount, reason, actor) VALUES (:id, :o, 'DECREASE', 5, 'Rebaja', :u)")
				.param("id", UUID.randomUUID()).param("o", order).param("u", user).update();
		setStatus(order, "CANCELADA");
		assertThatThrownBy(() -> jdbc.sql("INSERT INTO work_order_adjustment (id, order_id, kind, amount, reason, actor) VALUES (:id, :o, 'INCREASE', 5, 'Tarde', :u)")
				.param("id", UUID.randomUUID()).param("o", order).param("u", user).update()).isInstanceOf(DataAccessException.class);
	}

	@Test
	void anItemIsEitherTheCatalogTariffOrACustomPriceWithItsReason() {
		UUID user = user();
		UUID order = order(patient(), user);
		UUID service = service();
		// CATALOG: the unit amount is the reference amount
		assertThatThrownBy(() -> jdbc.sql("""
				INSERT INTO work_order_item (id, order_id, seq, service_id, description, quantity, unit_amount, reference_amount, price_source)
				VALUES (:id, :o, 1, :s, 'x', 1, 50, 100, 'CATALOG')""").param("id", UUID.randomUUID()).param("o", order).param("s", service).update())
				.isInstanceOf(DataAccessException.class);
		// CUSTOM without a reason, zero amount, zero quantity
		assertThatThrownBy(() -> jdbc.sql("""
				INSERT INTO work_order_item (id, order_id, seq, description, quantity, unit_amount, price_source) VALUES (:id, :o, 1, 'x', 1, 50, 'CUSTOM')""")
				.param("id", UUID.randomUUID()).param("o", order).update()).isInstanceOf(DataAccessException.class);
		assertThatThrownBy(() -> jdbc.sql("""
				INSERT INTO work_order_item (id, order_id, seq, description, quantity, unit_amount, price_source, custom_reason) VALUES (:id, :o, 1, 'x', 1, 0, 'CUSTOM', 'm')""")
				.param("id", UUID.randomUUID()).param("o", order).update()).isInstanceOf(DataAccessException.class);
		assertThatThrownBy(() -> jdbc.sql("""
				INSERT INTO work_order_item (id, order_id, seq, description, quantity, unit_amount, price_source, custom_reason) VALUES (:id, :o, 1, 'x', 0, 5, 'CUSTOM', 'm')""")
				.param("id", UUID.randomUUID()).param("o", order).update()).isInstanceOf(DataAccessException.class);
	}

	@Test
	void aTreatmentItemCanOnlyBeLinkedThroughTheClinicalRecordOfTheSamePatient() {
		UUID user = user();
		UUID patient = patient();
		UUID other = patient();
		UUID record = UUID.randomUUID();
		jdbc.sql("INSERT INTO clinical_record (id, patient_id, opened_by) VALUES (:id, :p, :u)").param("id", record).param("p", patient).param("u", user).update();
		UUID plan = UUID.randomUUID();
		jdbc.sql("INSERT INTO treatment_plan (id, record_id, title, created_by) VALUES (:id, :r, 'Plan', :u)").param("id", plan).param("r", record).param("u", user).update();
		UUID item = UUID.randomUUID();
		jdbc.sql("INSERT INTO treatment_item (id, plan_id, record_id, seq, description) VALUES (:id, :p, :r, 1, 'Item')").param("id", item).param("p", plan).param("r", record).update();
		String insert = """
				INSERT INTO work_order (id, patient_id, record_id, treatment_plan_id, treatment_item_id, description, idempotency_key, created_by)
				VALUES (:id, :patient, :r, :plan, :item, 'x', :k, :u)""";
		jdbc.sql(insert).param("id", UUID.randomUUID()).param("patient", patient).param("r", record).param("plan", plan).param("item", item)
				.param("k", "a").param("u", user).update();
		assertThatThrownBy(() -> jdbc.sql(insert).param("id", UUID.randomUUID()).param("patient", other).param("r", record).param("plan", plan)
				.param("item", item).param("k", "b").param("u", user).update()).isInstanceOf(DataAccessException.class);
	}

	// ---- permissions (S12) ---------------------------------------------------------------------------------------------

	@Test
	void theDefaultGrantsFollowS12AndAreSeededByTheMigration() {
		List<String> all = List.of("finance:config:manage", "finance:expense:read", "finance:expense:void", "finance:expense:write",
				"finance:lab:pay", "finance:lab:read", "finance:lab:void", "finance:lab:write", "finance:order:write", "finance:payment:void",
				"finance:payment:write", "finance:read", "finance:refund", "finance:report:export", "finance:report:read", "finance:report:receivables",
				"finance:tariff:propose", "finance:tariff:validate");
		assertThat(jdbc.sql("SELECT code FROM app_permission WHERE code LIKE 'finance:%' ORDER BY code").query(String.class).list()).containsExactlyElementsOf(all);
		for (String role : List.of("ADMIN", "DENTIST")) {
			assertThat(jdbc.sql("SELECT permission_code FROM app_role_permission WHERE role_code = :r AND permission_code LIKE 'finance:%' ORDER BY 1")
					.param("r", role).query(String.class).list()).as(role).containsExactlyElementsOf(all);
		}
		assertThat(jdbc.sql("SELECT permission_code FROM app_role_permission WHERE role_code = 'ASSISTANT' AND permission_code LIKE 'finance:%' ORDER BY 1")
				.query(String.class).list()).containsExactly("finance:payment:write", "finance:read");
	}
}
