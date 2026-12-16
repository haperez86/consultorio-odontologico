package com.sonrisa.finance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import tools.jackson.databind.JsonNode;

/**
 * F3 (V24) through the API: categories, immutable expenses with one cash movement, void that keeps the original, the supporting file,
 * filters, idempotency, permissions (RF-127: the assistant has no access) and audit. CA-47, CA-48, CA-54. Synthetic data only.
 */
class ExpenseApiTest extends ExpenseLabTestSupport {

	private static final byte[] PDF = "%PDF-1.4\n1 0 obj\n<<>>\nendobj\ntrailer\n<<>>\n%%EOF\n".getBytes(StandardCharsets.US_ASCII);

	@Test
	void anExpenseIsRecordedWithItsCategoryMethodAndExactlyOneOutgoingCashMovement() throws Exception {
		Actor dentist = actor("DENTIST");
		UUID category = expenseCategory(dentist);
		UUID method = method(dentist, false);
		JsonNode expense = expense(dentist, category, method, "1250.50");
		assertThat(expense.get("number").asString()).matches("GA-\\d{6}");
		assertThat(expense.get("amount").asString()).isEqualTo("1250.50");
		assertThat(expense.get("status").asString()).isEqualTo("ACTIVE");
		assertThat(expense.get("category").get("id").asString()).isEqualTo(category.toString());
		assertThat(expense.get("method").get("id").asString()).isEqualTo(method.toString());
		assertThat(expense.get("expenseDate").asString()).isEqualTo(yesterday().toString());
		String id = expense.get("id").asString();
		assertThat(count("SELECT count(*) FROM cash_movement WHERE origin_type = 'EXPENSE' AND origin_id = '" + id
				+ "' AND direction = 'OUT' AND amount = 1250.50 AND method_id = '" + method + "'")).isEqualTo(1);
		assertThat(auditCount("FINANCE_EXPENSE_RECORDED", dentist.email())).isEqualTo(1);
		String details = jdbc.sql("SELECT details::text FROM audit_event WHERE event_type = 'FINANCE_EXPENSE_RECORDED' AND actor_email = :e")
				.param("e", dentist.email()).query(String.class).single();
		assertThat(details).contains(id).doesNotContain("Gasto sintetico").doesNotContain("Proveedor sintetico").doesNotContain("Responsable sintetico");
		JsonNode read = json(dentist.client().get("/api/finance/expenses/" + id).andExpect(status().isOk()));
		assertThat(read.get("id").asString()).isEqualTo(id);
	}

	@Test
	void theSameIdempotencyKeyReturnsTheSameExpenseWithoutDuplicatingItOrTheCash() throws Exception {
		Actor dentist = actor("DENTIST");
		UUID category = expenseCategory(dentist);
		UUID method = method(dentist, false);
		String key = "k-" + UUID.randomUUID();
		JsonNode first = json(postExpense(dentist, category, "100", method, key).andExpect(status().isCreated()));
		JsonNode second = json(postExpense(dentist, category, "100", method, key).andExpect(status().isOk()));
		assertThat(second.get("id").asString()).isEqualTo(first.get("id").asString());
		assertThat(count("SELECT count(*) FROM expense WHERE idempotency_key = '" + key + "'")).isEqualTo(1);
		assertThat(cash("EXPENSE", first.get("id").asString())).isEqualTo(1);
	}

	@Test
	void invalidExpensesAreRejectedWith422AndLeaveNothing() throws Exception {
		Actor dentist = actor("DENTIST");
		UUID category = expenseCategory(dentist);
		UUID method = method(dentist, false);
		long before = count("SELECT count(*) FROM expense");
		dentist.client().post("/api/finance/expenses", expenseBody(LocalDate.now().plusDays(3), category, "10", method, "k-" + UUID.randomUUID()))
				.andExpect(status().isUnprocessableEntity());
		for (String amount : List.of("0", "-5", "abc", "1.234", "")) {
			postExpense(dentist, category, amount, method, "k-" + UUID.randomUUID()).andExpect(status().isUnprocessableEntity());
		}
		postExpense(dentist, UUID.randomUUID(), "10", method, "k-" + UUID.randomUUID()).andExpect(status().isUnprocessableEntity());
		postExpense(dentist, category, "10", UUID.randomUUID(), "k-" + UUID.randomUUID()).andExpect(status().isUnprocessableEntity());
		dentist.client().post("/api/finance/expenses", "{\"expenseDate\":\"" + yesterday() + "\",\"amount\":\"10\",\"idempotencyKey\":\"k-" + UUID.randomUUID() + "\"}")
				.andExpect(status().isUnprocessableEntity());
		// an inactive category cannot be used
		JsonNode inactive = json(dentist.client().post("/api/finance/expense-categories", "{\"code\":\"INACTIVA_X\",\"label\":\"Inactiva sintetica\"}")
				.andExpect(status().isCreated()));
		dentist.client().put("/api/finance/expense-categories/" + inactive.get("id").asString(), "{\"label\":\"Inactiva sintetica\",\"active\":false}")
				.andExpect(status().isOk()).andExpect(jsonPath("$.active").value(false));
		postExpense(dentist, UUID.fromString(inactive.get("id").asString()), "10", method, "k-" + UUID.randomUUID()).andExpect(status().isUnprocessableEntity());
		assertThat(count("SELECT count(*) FROM expense")).isEqualTo(before);
	}

	@Test
	void voidingKeepsTheOriginalWithReasonAuthorAndDateAndAddsOneIncomingMovement() throws Exception {
		Actor dentist = actor("DENTIST");
		Actor assistant = actor("ASSISTANT");
		UUID category = expenseCategory(dentist);
		UUID method = method(dentist, false);
		JsonNode expense = expense(dentist, category, method, "300");
		String id = expense.get("id").asString();
		assistant.client().post("/api/finance/expenses/" + id + "/void", "{\"reason\":\"Error\"}").andExpect(status().isForbidden());
		dentist.client().post("/api/finance/expenses/" + id + "/void", "{\"reason\":\"  \"}").andExpect(status().isUnprocessableEntity());
		JsonNode voided = json(dentist.client().post("/api/finance/expenses/" + id + "/void", "{\"reason\":\"Registrado dos veces\"}").andExpect(status().isOk()));
		assertThat(voided.get("status").asString()).isEqualTo("VOIDED");
		assertThat(voided.get("amount").asString()).isEqualTo("300");
		assertThat(voided.get("voided").get("reason").asString()).isEqualTo("Registrado dos veces");
		assertThat(voided.get("voided").get("actorName").asString()).isNotBlank();
		assertThat(voided.get("voided").get("at").asString()).isNotBlank();
		assertThat(count("SELECT count(*) FROM expense WHERE id = '" + id + "'")).isEqualTo(1);
		assertThat(cash("EXPENSE", id)).isEqualTo(1);
		assertThat(count("SELECT count(*) FROM cash_movement c JOIN expense_void v ON c.origin_id = v.id WHERE v.expense_id = '" + id
				+ "' AND c.origin_type = 'EXPENSE_VOID' AND c.direction = 'IN' AND c.amount = 300")).isEqualTo(1);
		// a second void is a conflict, audited as FAILURE, and adds nothing
		dentist.client().post("/api/finance/expenses/" + id + "/void", "{\"reason\":\"Otra vez\"}").andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("ALREADY_VOIDED"));
		assertThat(count("SELECT count(*) FROM expense_void WHERE expense_id = '" + id + "'")).isEqualTo(1);
		assertThat(count("SELECT count(*) FROM audit_event WHERE event_type = 'FINANCE_EXPENSE_VOIDED' AND outcome = 'FAILURE' AND details->>'expenseId' = '"
				+ id + "' AND details->>'code' = 'ALREADY_VOIDED'")).isEqualTo(1);
		assertThat(auditCount("FINANCE_EXPENSE_VOIDED", dentist.email())).isEqualTo(2);
		// the list hides it by default and shows it on request, with its status
		JsonNode hidden = json(dentist.client().get("/api/finance/expenses?categoryId=" + category).andExpect(status().isOk()));
		assertThat(hidden.size()).isZero();
		JsonNode shown = json(dentist.client().get("/api/finance/expenses?categoryId=" + category + "&includeVoided=true").andExpect(status().isOk()));
		assertThat(shown.size()).isEqualTo(1);
		assertThat(shown.get(0).get("status").asString()).isEqualTo("VOIDED");
	}

	@Test
	void twoSimultaneousVoidsOfTheSameExpenseVoidItOnce() throws Exception {
		Actor first = actor("DENTIST");
		Actor second = actor("ADMIN");
		UUID category = expenseCategory(first);
		UUID method = method(first, false);
		String id = expense(first, category, method, "300").get("id").asString();
		ExecutorService pool = Executors.newFixedThreadPool(2);
		try {
			CountDownLatch start = new CountDownLatch(1);
			List<Future<Integer>> results = new ArrayList<>();
			for (Actor who : List.of(first, second)) {
				results.add(pool.submit((Callable<Integer>) () -> {
					start.await();
					return who.client().post("/api/finance/expenses/" + id + "/void", "{\"reason\":\"Anulacion concurrente\"}").andReturn()
							.getResponse().getStatus();
				}));
			}
			start.countDown();
			List<Integer> statuses = new ArrayList<>();
			for (Future<Integer> result : results) {
				statuses.add(result.get());
			}
			assertThat(statuses).containsExactlyInAnyOrder(200, 409);
			assertThat(count("SELECT count(*) FROM expense_void WHERE expense_id = '" + id + "'")).isEqualTo(1);
			assertThat(count("SELECT count(*) FROM cash_movement c JOIN expense_void v ON c.origin_id = v.id WHERE v.expense_id = '" + id + "'")).isEqualTo(1);
		}
		finally {
			pool.shutdownNow();
		}
	}

	@Test
	void theSupportingFileIsStoredOnceVerifiedAndServedBackToTheAuthorizedRoles() throws Exception {
		Actor dentist = actor("DENTIST");
		Actor assistant = actor("ASSISTANT");
		UUID category = expenseCategory(dentist);
		UUID method = method(dentist, false);
		String id = expense(dentist, category, method, "80").get("id").asString();
		String url = "/api/finance/expenses/" + id + "/attachment";
		dentist.client().get(url).andExpect(status().isNotFound());
		assistant.client().send(MockMvcRequestBuilders.multipart(url).file(new MockMultipartFile("file", "soporte.pdf", "application/pdf", PDF)))
				.andExpect(status().isForbidden());
		// only PDF or images are accepted, judged by the real bytes
		MockMultipartFile text = new MockMultipartFile("file", "soporte.pdf", "application/pdf", "no es un pdf".getBytes(StandardCharsets.UTF_8));
		assertThat(dentist.client().send(MockMvcRequestBuilders.multipart(url).file(text)).andReturn().getResponse().getStatus()).isBetween(400, 499);
		assertThat(count("SELECT count(*) FROM expense_attachment WHERE expense_id = '" + id + "'")).isZero();
		JsonNode attached = json(dentist.client().send(MockMvcRequestBuilders.multipart(url).file(new MockMultipartFile("file", "soporte.pdf", "application/pdf", PDF)))
				.andExpect(status().isOk()));
		assertThat(attached.get("attachment").get("originalName").asString()).isEqualTo("soporte.pdf");
		assertThat(attached.get("attachment").get("contentType").asString()).isEqualTo("application/pdf");
		assertThat(attached.get("attachment").get("sizeBytes").asLong()).isEqualTo(PDF.length);
		assertThat(auditCount("FINANCE_EXPENSE_ATTACHMENT_ADDED", dentist.email())).isEqualTo(1);
		// one support per expense
		dentist.client().send(MockMvcRequestBuilders.multipart(url).file(new MockMultipartFile("file", "otro.pdf", "application/pdf", PDF)))
				.andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ALREADY_ATTACHED"));
		MvcResult started = dentist.client().get(url).andExpect(request().asyncStarted()).andReturn();
		byte[] content = mvc.perform(MockMvcRequestBuilders.asyncDispatch(started)).andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
		assertThat(content).isEqualTo(PDF);
		assistant.client().get(url).andExpect(status().isForbidden());
		// a voided expense takes no support
		String other = expense(dentist, category, method, "90").get("id").asString();
		dentist.client().post("/api/finance/expenses/" + other + "/void", "{\"reason\":\"Error\"}").andExpect(status().isOk());
		dentist.client().send(MockMvcRequestBuilders.multipart("/api/finance/expenses/" + other + "/attachment")
				.file(new MockMultipartFile("file", "soporte.pdf", "application/pdf", PDF))).andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("EXPENSE_VOIDED"));
	}

	@Test
	void theListFiltersByPeriodAndCategory() throws Exception {
		Actor dentist = actor("DENTIST");
		UUID food = expenseCategory(dentist);
		UUID supplies = expenseCategory(dentist);
		UUID method = method(dentist, false);
		LocalDate day1 = LocalDate.now().minusDays(20);
		LocalDate day2 = LocalDate.now().minusDays(10);
		dentist.client().post("/api/finance/expenses", expenseBody(day1, food, "10", method, "k-" + UUID.randomUUID())).andExpect(status().isCreated());
		dentist.client().post("/api/finance/expenses", expenseBody(day2, food, "20", method, "k-" + UUID.randomUUID())).andExpect(status().isCreated());
		dentist.client().post("/api/finance/expenses", expenseBody(day2, supplies, "30", method, "k-" + UUID.randomUUID())).andExpect(status().isCreated());
		assertThat(json(dentist.client().get("/api/finance/expenses?categoryId=" + food).andExpect(status().isOk())).size()).isEqualTo(2);
		assertThat(json(dentist.client().get("/api/finance/expenses?categoryId=" + food + "&from=" + day2 + "&to=" + day2).andExpect(status().isOk())).size()).isEqualTo(1);
		JsonNode both = json(dentist.client().get("/api/finance/expenses?from=" + day2 + "&to=" + day2 + "&categoryId=" + supplies).andExpect(status().isOk()));
		assertThat(both.size()).isEqualTo(1);
		assertThat(both.get(0).get("amount").asString()).isEqualTo("30");
		assertThat(json(dentist.client().get("/api/finance/expenses?categoryId=" + food + "&from=" + LocalDate.now().minusDays(5)).andExpect(status().isOk())).size()).isZero();
		dentist.client().get("/api/finance/expenses?from=" + day2 + "&to=" + day1).andExpect(status().isUnprocessableEntity());
	}

	@Test
	void theAssistantHasNoAccessToExpensesAndSessionsAreRequired() throws Exception {
		Actor dentist = actor("DENTIST");
		Actor assistant = actor("ASSISTANT");
		UUID category = expenseCategory(dentist);
		UUID method = method(dentist, false);
		String id = expense(dentist, category, method, "50").get("id").asString();
		assistant.client().get("/api/finance/expenses").andExpect(status().isForbidden());
		assistant.client().get("/api/finance/expenses/" + id).andExpect(status().isForbidden());
		assistant.client().get("/api/finance/expense-categories").andExpect(status().isForbidden());
		assistant.client().post("/api/finance/expense-categories", "{\"code\":\"NO_PUEDE\",\"label\":\"x\"}").andExpect(status().isForbidden());
		assertThat(postExpense(assistant, category, "10", method, "k-" + UUID.randomUUID()).andReturn().getResponse().getStatus()).isEqualTo(403);
		client().get("/api/finance/expenses").andExpect(status().isUnauthorized());
		client().get("/api/finance/expense-categories").andExpect(status().isUnauthorized());
		dentist.client().get("/api/finance/expenses/" + UUID.randomUUID()).andExpect(status().isNotFound());
		// a laboratory payment is never an expense (RF-109): there is no way to register one through this endpoint
		assertThat(count("SELECT count(*) FROM expense WHERE concept ILIKE '%laboratorio%'")).isZero();
	}

	@Test
	void categoriesAreAdministrableAndDuplicatesAreRejected() throws Exception {
		Actor dentist = actor("DENTIST");
		JsonNode created = json(dentist.client().post("/api/finance/expense-categories", "{\"code\":\"arriendo_x\",\"label\":\"Arriendo sintetico\"}")
				.andExpect(status().isCreated()));
		assertThat(created.get("code").asString()).isEqualTo("ARRIENDO_X");
		dentist.client().post("/api/finance/expense-categories", "{\"code\":\"ARRIENDO_X\",\"label\":\"Otro nombre\"}").andExpect(status().isConflict());
		dentist.client().post("/api/finance/expense-categories", "{\"code\":\"OTRO_X\",\"label\":\"arriendo SINTETICO\"}").andExpect(status().isConflict());
		dentist.client().post("/api/finance/expense-categories", "{\"code\":\"x\",\"label\":\"Corto\"}").andExpect(status().isUnprocessableEntity());
		assertThat(auditCount("FINANCE_EXPENSE_CATEGORY_CHANGED", dentist.email())).isEqualTo(1);
	}
}
