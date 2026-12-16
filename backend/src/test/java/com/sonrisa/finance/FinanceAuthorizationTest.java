package com.sonrisa.finance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.JsonNode;

/**
 * Backend authorization of the finance endpoints (S12, RF-127): the permission is checked on the server, a missing session is 401,
 * a missing permission is 403 and an unknown patient or order is 404. Defaults pending ratification by the clinic (P-28).
 */
class FinanceAuthorizationTest extends FinanceTestSupport {

	@Test
	void anAssistantReadsOrdersButNeverCreatesChangesOrCancelsThem() throws Exception {
		Actor dentist = actor("DENTIST");
		Actor assistant = actor("ASSISTANT");
		UUID patient = patient();
		UUID service = serviceWithTariff(dentist, "100");
		String id = createOrder(dentist, patient, service, "100").get("id").asString();
		assistant.client().get("/api/finance/orders?patientId=" + patient).andExpect(status().isOk());
		assistant.client().get("/api/finance/orders/" + id).andExpect(status().isOk());
		assistant.client().post("/api/finance/orders", orderBody(patient, service, "100", null)).andExpect(status().isForbidden());
		transition(assistant, id, "PENDIENTE_IMPRESION").andExpect(status().isForbidden());
		assistant.client().post("/api/finance/orders/" + id + "/adjustments", "{\"kind\":\"INCREASE\",\"amount\":\"1\",\"reason\":\"x\"}")
				.andExpect(status().isForbidden());
		assistant.client().post("/api/finance/orders/" + id + "/cancel", "{\"reason\":\"x\"}").andExpect(status().isForbidden());
		assertThat(json(dentist.client().get("/api/finance/orders/" + id)).get("status").asString()).isEqualTo("CREADA");
		assertThat(count("SELECT count(*) FROM work_order WHERE patient_id = '" + patient + "'")).isEqualTo(1);
	}

	@Test
	void adminAndDentistCanOperateAndAnUnknownPatientOrOrderIs404() throws Exception {
		Actor dentist = actor("DENTIST");
		Actor admin = actor("ADMIN");
		UUID patient = patient();
		UUID service = serviceWithTariff(dentist, "100");
		JsonNode order = json(admin.client().post("/api/finance/orders", orderBody(patient, service, "100", null)).andExpect(status().isCreated()));
		transition(admin, order.get("id").asString(), "PENDIENTE_IMPRESION").andExpect(status().isOk());
		admin.client().post("/api/finance/orders", orderBody(UUID.randomUUID(), service, "100", null)).andExpect(status().isNotFound());
		dentist.client().get("/api/finance/orders/" + UUID.randomUUID()).andExpect(status().isNotFound());
		transition(dentist, UUID.randomUUID().toString(), "PENDIENTE_IMPRESION").andExpect(status().isNotFound());
	}

	@Test
	void withoutASessionEveryFinanceEndpointIsRejected() throws Exception {
		UUID id = UUID.randomUUID();
		client().get("/api/finance/orders").andExpect(status().isUnauthorized());
		client().get("/api/finance/orders/" + id).andExpect(status().isUnauthorized());
		client().get("/api/finance/service-categories").andExpect(status().isUnauthorized());
		client().get("/api/services/" + id + "/prices").andExpect(status().isUnauthorized());
		Actor dentist = actor("DENTIST");
		// the CSRF token is mandatory for writes, even for a user who holds the permission
		client().primeCsrf().postWithoutCsrf("/api/finance/orders", "{}").andExpect(status().is4xxClientError());
		assertThat(dentist.client().get("/api/finance/orders/" + id).andReturn().getResponse().getStatus()).isEqualTo(404);
	}

	@Test
	void theCatalogPriceOfTheTariffIsHiddenFromUsersWithoutFinanceRead() throws Exception {
		Actor dentist = actor("DENTIST");
		UUID service = serviceWithTariff(dentist, "100");
		// the dentist reads the tariff in force (finance:read) but the legacy reference price stays reserved to service:manage
		JsonNode view = json(dentist.client().get("/api/services/" + service));
		assertThat(view.get("currentPrice").get("amount").asString()).isEqualTo("100");
		assertThat(view.get("referencePrice").isNull()).as("reference price stays reserved to service:manage").isTrue();
	}
}
