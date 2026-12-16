package com.sonrisa.finance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.JsonNode;

/** Tariffs with history and validation (RF-083..RF-088, S7). Synthetic data only. */
class TariffApiTest extends FinanceTestSupport {

	private String prices(UUID service) {
		return "/api/services/" + service + "/prices";
	}

	@Test
	void aProposedTariffIsBornPendingAndDoesNotChangeTheCatalogPrice() throws Exception {
		Actor dentist = actor("DENTIST");
		UUID service = service();
		JsonNode created = json(dentist.client().post(prices(service), tariffBody("FIXED", "700000", null, "Carga inicial", false))
				.andExpect(status().isCreated()).andExpect(jsonPath("$.status").value("PENDIENTE_VALIDACION"))
				.andExpect(jsonPath("$.amount").value("700000")).andExpect(jsonPath("$.priceType").value("FIXED")));
		assertThat(created.get("decidedByName").isNull()).isTrue();
		JsonNode listed = json(dentist.client().get("/api/services/" + service).andExpect(status().isOk()));
		assertThat(listed.get("currentPrice").isNull()).as("a pending tariff is not in force").isTrue();
		assertThat(listed.get("pendingPrices").asInt()).isEqualTo(1);
		assertThat(jdbc.sql("SELECT reference_price FROM service WHERE id = :id").param("id", service).query(java.math.BigDecimal.class)
				.optional()).isEmpty();
		assertThat(auditCount("FINANCE_TARIFF_PROPOSED", dentist.email())).isEqualTo(1);
	}

	@Test
	void validatingMakesItTheTariffInForceAndKeepsTheCatalogColumnsInSync() throws Exception {
		Actor dentist = actor("DENTIST");
		UUID service = service();
		String id = json(dentist.client().post(prices(service), tariffBody("FROM", "1250.50", null, "Carga", false))).get("id").asString();
		dentist.client().post(prices(service) + "/" + id + "/validate", "{}").andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("VALIDADA")).andExpect(jsonPath("$.decidedByName").value("Usuario de prueba"));
		JsonNode view = json(dentist.client().get("/api/services/" + service));
		assertThat(view.get("currentPrice").get("amount").asString()).isEqualTo("1250.50");
		assertThat(view.get("currentPrice").get("priceType").asString()).isEqualTo("FROM");
		assertThat(view.get("pendingPrices").asInt()).isZero();
		assertThat(jdbc.sql("SELECT reference_price FROM service WHERE id = :id").param("id", service).query(java.math.BigDecimal.class).single())
				.isEqualByComparingTo("1250.50");
		assertThat(auditCount("FINANCE_TARIFF_VALIDATED", dentist.email())).isEqualTo(1);
		// a decision is final
		dentist.client().post(prices(service) + "/" + id + "/validate", "{}").andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("ALREADY_DECIDED"));
		dentist.client().post(prices(service) + "/" + id + "/reject", "{\"reason\":\"Tarde\"}").andExpect(status().isConflict());
	}

	@Test
	void rejectingNeedsAReasonAndLeavesTheTariffOutOfForce() throws Exception {
		Actor dentist = actor("DENTIST");
		UUID service = service();
		String id = json(dentist.client().post(prices(service), tariffBody("FIXED", "50000", null, "Carga", false))).get("id").asString();
		dentist.client().post(prices(service) + "/" + id + "/reject", "{\"reason\":\" \"}").andExpect(status().isUnprocessableEntity());
		dentist.client().post(prices(service) + "/" + id + "/reject", "{\"reason\":\"Valor dudoso\"}").andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("RECHAZADA")).andExpect(jsonPath("$.decisionReason").value("Valor dudoso"));
		assertThat(json(dentist.client().get("/api/services/" + service)).get("currentPrice").isNull()).isTrue();
		assertThat(auditCount("FINANCE_TARIFF_REJECTED", dentist.email())).isEqualTo(1);
	}

	@Test
	void historyKeepsEveryTariffAndTheLatestStartedOneIsInForce() throws Exception {
		Actor dentist = actor("DENTIST");
		UUID service = service();
		dentist.client().post(prices(service), tariffBody("FIXED", "100000", null, "Primera", true)).andExpect(status().isCreated());
		dentist.client().post(prices(service), tariffBody("FIXED", "120000", null, "Segunda", true)).andExpect(status().isCreated());
		// valid from tomorrow: validated but not in force yet
		dentist.client().post(prices(service), tariffBody("FIXED", "999000", LocalDate.now().plusDays(2), "Futura", true))
				.andExpect(status().isCreated());
		JsonNode history = json(dentist.client().get(prices(service)).andExpect(status().isOk()));
		assertThat(history).hasSize(3);
		assertThat(json(dentist.client().get("/api/services/" + service)).get("currentPrice").get("amount").asString()).isEqualTo("120000");
		// a start date in the past is not accepted (history is never rewritten)
		dentist.client().post(prices(service), tariffBody("FIXED", "1", LocalDate.now().minusDays(3), "Vieja", false))
				.andExpect(status().isUnprocessableEntity());
	}

	@Test
	void amountsAreValidatedAsDecimalStrings() throws Exception {
		Actor dentist = actor("DENTIST");
		UUID service = service();
		for (String bad : new String[] { "abc", "-5", "0", "10.123", "", "1e3", "1,5" }) {
			dentist.client().post(prices(service), tariffBody("FIXED", bad, null, "Prueba", false)).andExpect(status().isUnprocessableEntity());
		}
		dentist.client().post(prices(service), tariffBody("NOPE", "10", null, "Prueba", false)).andExpect(status().isUnprocessableEntity());
		dentist.client().post(prices(service), tariffBody("FIXED", "10", null, "  ", false)).andExpect(status().isUnprocessableEntity());
		dentist.client().post(prices(UUID.randomUUID()), tariffBody("FIXED", "10", null, "Prueba", false)).andExpect(status().isNotFound());
	}

	@Test
	void aDirectCatalogUpdateNeverSkipsTheHistoryAndUnchangedPricesLeaveNoRow() throws Exception {
		Actor admin = actor("ADMIN");
		UUID service = service();
		String body = "{\"name\":\"Servicio directo " + service.toString().substring(0, 6) + "\",\"priceType\":\"FIXED\",\"referencePrice\":300000.00}";
		admin.client().put("/api/services/" + service, body).andExpect(status().isOk()).andExpect(jsonPath("$.referencePrice").value(300000.00));
		JsonNode history = json(admin.client().get(prices(service)));
		assertThat(history).hasSize(1);
		assertThat(history.get(0).get("status").asString()).isEqualTo("VALIDADA");
		assertThat(history.get(0).get("reason").asString()).isEqualTo("Actualización directa del catálogo");
		assertThat(history.get(0).get("amount").asString()).isEqualTo("300000");
		// same price again: no new row
		admin.client().put("/api/services/" + service, body).andExpect(status().isOk());
		assertThat(json(admin.client().get(prices(service)))).hasSize(1);
		// a new price: a second row, and the tariff in force follows
		admin.client().put("/api/services/" + service, body.replace("300000.00", "350000.00")).andExpect(status().isOk());
		assertThat(json(admin.client().get(prices(service)))).hasSize(2);
		assertThat(json(admin.client().get("/api/services/" + service)).get("currentPrice").get("amount").asString()).isEqualTo("350000");
	}

	@Test
	void anAssistantReadsTariffsButNeverProposesOrValidates() throws Exception {
		Actor dentist = actor("DENTIST");
		Actor assistant = actor("ASSISTANT");
		UUID service = serviceWithTariff(dentist, "80000");
		assistant.client().get(prices(service)).andExpect(status().isOk());
		assistant.client().post(prices(service), tariffBody("FIXED", "1", null, "x", false)).andExpect(status().isForbidden());
		String pending = json(dentist.client().post(prices(service), tariffBody("FIXED", "90000", null, "Nueva", false))).get("id").asString();
		assistant.client().post(prices(service) + "/" + pending + "/validate", "{}").andExpect(status().isForbidden());
		assistant.client().post(prices(service) + "/" + pending + "/reject", "{\"reason\":\"x\"}").andExpect(status().isForbidden());
		// proposing is not validating: a proposer without validate permission cannot ask for validate:true
		assertThat(count("SELECT count(*) FROM service_price WHERE service_id = '" + service + "'")).isEqualTo(2);
		client().get(prices(service)).andExpect(status().isUnauthorized());
	}

	@Test
	void categoriesAreAdministrableAndClassificationKeepsOneLevelOfParents() throws Exception {
		Actor admin = actor("ADMIN");
		Actor assistant = actor("ASSISTANT");
		String code = "CAT_" + UUID.randomUUID().toString().substring(0, 6).toUpperCase().replace("-", "");
		assistant.client().get("/api/finance/service-categories").andExpect(status().isForbidden());
		assistant.client().post("/api/finance/service-categories", "{\"code\":\"" + code + "\",\"label\":\"x\"}").andExpect(status().isForbidden());
		String label = "Categoria " + code;
		String id = json(admin.client().post("/api/finance/service-categories", "{\"code\":\"" + code + "\",\"label\":\"" + label + "\"}")
				.andExpect(status().isCreated()).andExpect(jsonPath("$.code").value(code))).get("id").asString();
		admin.client().post("/api/finance/service-categories", "{\"code\":\"" + code + "\",\"label\":\"Otra\"}").andExpect(status().isConflict());
		admin.client().post("/api/finance/service-categories", "{\"code\":\"bad code\",\"label\":\"Otra\"}").andExpect(status().isUnprocessableEntity());
		admin.client().put("/api/finance/service-categories/" + id, "{\"label\":\"" + label + " editada\",\"active\":true}").andExpect(status().isOk());

		UUID parent = service();
		UUID child = service();
		admin.client().put("/api/services/" + parent + "/classification", "{\"categoryCode\":\"" + code + "\"}").andExpect(status().isOk())
				.andExpect(jsonPath("$.categoryCode").value(code));
		admin.client().put("/api/services/" + child + "/classification", "{\"parentServiceId\":\"" + parent + "\"}").andExpect(status().isOk())
				.andExpect(jsonPath("$.parentServiceId").value(parent.toString()));
		// one level only: the parent cannot get a parent, the child cannot be a parent, nobody is its own parent
		admin.client().put("/api/services/" + parent + "/classification", "{\"parentServiceId\":\"" + child + "\"}").andExpect(status().isUnprocessableEntity());
		admin.client().put("/api/services/" + UUID.randomUUID() + "/classification", "{\"parentServiceId\":\"" + child + "\"}").andExpect(status().isNotFound());
		admin.client().put("/api/services/" + parent + "/classification", "{\"parentServiceId\":\"" + parent + "\"}").andExpect(status().isUnprocessableEntity());
		admin.client().put("/api/services/" + child + "/classification", "{\"categoryCode\":\"NO_EXISTE\"}").andExpect(status().isNotFound());
		assertThat(auditCount("FINANCE_CONFIG_CHANGED", admin.email())).isGreaterThanOrEqualTo(3);
	}
}
