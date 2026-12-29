package com.sonrisa.finance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import tools.jackson.databind.JsonNode;

/**
 * The cash book and the summary hide the outgoing money of expenses and of laboratory payments (and their voids) from who holds only
 * {@code finance:report:read}: each outflow needs its own permission ({@code finance:expense:read}, {@code finance:lab:read}). Synthetic data.
 */
class ReportOutflowPermissionsTest extends ExpenseLabTestSupport {

	private static final String R = "/api/finance/reports/";
	private static final String ROLE_PREFIX = "ZZ_RPT_";

	@AfterEach
	void dropRoles() {
		jdbc.sql("DELETE FROM app_user_role WHERE role_code LIKE '" + ROLE_PREFIX + "%'").update();
		jdbc.sql("DELETE FROM app_role_permission WHERE role_code LIKE '" + ROLE_PREFIX + "%'").update();
		jdbc.sql("DELETE FROM app_role WHERE code LIKE '" + ROLE_PREFIX + "%'").update();
	}

	/** A user whose only role grants exactly the given permissions. */
	private Actor limited(String suffix, String... permissions) throws Exception {
		String role = ROLE_PREFIX + suffix + "_" + UUID.randomUUID().toString().substring(0, 6).toUpperCase();
		jdbc.sql("INSERT INTO app_role (code, name) VALUES (:c, :n)").param("c", role).param("n", "Rol sintetico " + role).update();
		for (String permission : permissions) {
			jdbc.sql("INSERT INTO app_role_permission (role_code, permission_code) VALUES (:r, :p)").param("r", role).param("p", permission).update();
		}
		String email = "u-" + UUID.randomUUID().toString().replace("-", "");
		UUID id = UUID.randomUUID();
		users.insert(id, email, email, "Usuario de prueba", passwordEncoder.encode(PASSWORD), false);
		users.replaceRoles(id, Set.of(role));
		return new Actor(loggedIn(email), id, email);
	}

	@Test
	void aReportReaderWithoutExpenseOrLabPermissionDoesNotSeeTheirOutflows() throws Exception {
		Actor admin = actor("ADMIN");
		UUID method = method(admin, false);
		UUID patient = patient();
		UUID order = order(admin, patient, "1000");
		pay(admin, patient, "400", method, alloc(order, "400"));
		JsonNode expense = expense(admin, expenseCategory(admin), method, "70");
		UUID laboratory = laboratory(admin);
		String job = labOrder(admin, order(admin, patient(), "900"), laboratory, "300").get("id").asString();
		JsonNode labPayment = labPayment(admin, laboratory, "30", method, labAlloc(job, "30"));
		// the voids go back to the ledger as incoming movements of the same origin family
		admin.client().post("/api/finance/expenses/" + expense.get("id").asString() + "/void", "{\"reason\":\"Motivo sintetico\"}").andExpect(status().isOk());
		admin.client().post("/api/finance/lab-payments/" + labPayment.get("id").asString() + "/void", "{\"reason\":\"Motivo sintetico\"}").andExpect(status().isOk());
		expense(admin, expenseCategory(admin), method, "5");

		String book = "cash-movements?from=2001-01-01&method=" + method;
		Actor reportOnly = limited("ONLY", "finance:report:read");
		JsonNode hidden = json(reportOnly.client().get(R + book).andExpect(status().isOk()));
		assertThat(hidden.get("totals").get("in").asString()).isEqualTo("400");
		assertThat(hidden.get("totals").get("out").asString()).isEqualTo("0");

		Actor withExpenses = limited("EXP", "finance:report:read", "finance:expense:read");
		JsonNode expensesOnly = json(withExpenses.client().get(R + book).andExpect(status().isOk()));
		// 70 expense out, 70 void in, 5 live expense out; lab payment and its void stay hidden
		assertThat(expensesOnly.get("totals").get("in").asString()).isEqualTo("470");
		assertThat(expensesOnly.get("totals").get("out").asString()).isEqualTo("75");

		Actor withLabs = limited("LAB", "finance:report:read", "finance:lab:read");
		JsonNode labsOnly = json(withLabs.client().get(R + book).andExpect(status().isOk()));
		assertThat(labsOnly.get("totals").get("in").asString()).isEqualTo("430");
		assertThat(labsOnly.get("totals").get("out").asString()).isEqualTo("30");

		JsonNode full = json(admin.client().get(R + book).andExpect(status().isOk()));
		assertThat(full.get("totals").get("in").asString()).isEqualTo("500");
		assertThat(full.get("totals").get("out").asString()).isEqualTo("105");

		// the filter by direction cannot be used to reveal the hidden outflows either
		JsonNode hiddenOut = json(reportOnly.client().get(R + book + "&direction=OUT").andExpect(status().isOk()));
		assertThat(hiddenOut.get("totals").get("out").asString()).isEqualTo("0");
	}

	@Test
	void theSummaryOmitsExpensesAndCashResultWithoutTheirPermissions() throws Exception {
		Actor admin = actor("ADMIN");
		Actor reportOnly = limited("SUM", "finance:report:read");
		JsonNode hidden = json(reportOnly.client().get(R + "summary").andExpect(status().isOk()));
		assertThat(present(hidden.get("cash"), "expenses")).isFalse();
		assertThat(present(hidden.get("cash"), "labPayments")).isFalse();
		assertThat(present(hidden.get("cash"), "cashResult")).isFalse();
		assertThat(hidden.get("labSection").asBoolean()).isFalse();
		assertThat(present(hidden.get("cash"), "received")).isTrue();

		Actor expensesOnly = limited("SUMEXP", "finance:report:read", "finance:expense:read");
		JsonNode partial = json(expensesOnly.client().get(R + "summary").andExpect(status().isOk()));
		assertThat(present(partial.get("cash"), "expenses")).isTrue();
		assertThat(present(partial.get("cash"), "labPayments")).isFalse();
		assertThat(present(partial.get("cash"), "cashResult")).as("the cash result needs both outflows").isFalse();

		JsonNode full = json(admin.client().get(R + "summary").andExpect(status().isOk()));
		assertThat(present(full.get("cash"), "expenses")).isTrue();
		assertThat(present(full.get("cash"), "labPayments")).isTrue();
		assertThat(present(full.get("cash"), "cashResult")).isTrue();
	}

	private static boolean present(JsonNode node, String field) {
		return node.has(field) && !node.get(field).isNull();
	}
}
