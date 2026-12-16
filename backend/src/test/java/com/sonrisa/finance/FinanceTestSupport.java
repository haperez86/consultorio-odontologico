package com.sonrisa.finance;

import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.UUID;

import org.springframework.test.web.servlet.ResultActions;

import com.sonrisa.support.AbstractIntegrationTest;
import com.sonrisa.support.ApiClient;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Shared fixtures of the finance tests (F1). Everything is synthetic. */
public abstract class FinanceTestSupport extends AbstractIntegrationTest {

	protected static final JsonMapper JSON = JsonMapper.builder().build();

	protected record Actor(ApiClient client, UUID id, String email) {
	}

	protected Actor actor(String role) throws Exception {
		String email = createUser(role);
		return new Actor(loggedIn(email), users.findByEmail(email).orElseThrow().id(), email);
	}

	protected UUID patient() {
		UUID id = UUID.randomUUID();
		UUID owner = users.findByEmail(createUser("ADMIN")).orElseThrow().id();
		jdbc.sql("""
				INSERT INTO patient (id, document_type, document_number, document_number_norm, first_name, last_name,
				                     name_key, search_text, birth_date, phone, created_by)
				VALUES (:id, 'CC', :n, :n, 'Paciente', 'Sintetico', 'paciente|sintetico', 'paciente sintetico', DATE '1990-01-01', '3000000000', :u)
				""").param("id", id).param("n", "F" + id.toString().substring(0, 8)).param("u", owner).update();
		return id;
	}

	/** A service of the catalog (synthetic name) without any tariff. */
	protected UUID service() {
		UUID id = UUID.randomUUID();
		String name = "Servicio sintetico " + id.toString().substring(0, 8);
		jdbc.sql("INSERT INTO service (id, name, name_key) VALUES (:id, :n, :k)").param("id", id).param("n", name)
				.param("k", name.toLowerCase()).update();
		return id;
	}

	/** A service with a VALIDADA tariff in force. */
	protected UUID serviceWithTariff(Actor validator, String amount) throws Exception {
		UUID id = service();
		validator.client().post("/api/services/" + id + "/prices", tariffBody("FIXED", amount, null, "Tarifa sintetica", true))
				.andExpect(status().isCreated());
		return id;
	}

	protected static String tariffBody(String type, String amount, LocalDate validFrom, String reason, boolean validate) {
		return "{\"priceType\":\"" + type + "\",\"amount\":\"" + amount + "\"" + (validFrom == null ? "" : ",\"validFrom\":\"" + validFrom + "\"")
				+ ",\"reason\":\"" + reason + "\",\"validate\":" + validate + "}";
	}

	protected static String orderBody(UUID patient, UUID serviceId, String unit, String reason) {
		return "{\"patientId\":\"" + patient + "\",\"description\":\"Trabajo sintetico\",\"idempotencyKey\":\"k-" + UUID.randomUUID()
				+ "\",\"items\":[{" + (serviceId == null ? "" : "\"serviceId\":\"" + serviceId + "\",") + "\"description\":\"Item sintetico\","
				+ "\"quantity\":1,\"unitAmount\":\"" + unit + "\"" + (reason == null ? "" : ",\"reason\":\"" + reason + "\"") + "}]}";
	}

	protected JsonNode json(ResultActions result) throws Exception {
		return JSON.readTree(result.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
	}

	/** Creates an order of one catalog item at the tariff price (expects 201) and returns its view. */
	protected JsonNode createOrder(Actor writer, UUID patient, UUID serviceId, String unit) throws Exception {
		return json(writer.client().post("/api/finance/orders", orderBody(patient, serviceId, unit, null)).andExpect(status().isCreated()));
	}

	protected ResultActions transition(Actor writer, String orderId, String toStatus) throws Exception {
		return writer.client().post("/api/finance/orders/" + orderId + "/transition", "{\"toStatus\":\"" + toStatus + "\"}");
	}

	protected long count(String sql) {
		return jdbc.sql(sql).query(Long.class).single();
	}
}
