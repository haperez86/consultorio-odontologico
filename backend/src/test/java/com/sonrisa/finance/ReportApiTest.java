package com.sonrisa.finance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.util.AopTestUtils;
import org.springframework.test.util.ReflectionTestUtils;

import com.sonrisa.finance.reports.application.ReportService;
import com.sonrisa.support.ApiClient;

import tools.jackson.databind.JsonNode;

/**
 * F5 (V26) through the API: management reports computed from the cash ledger and the balance views, Excel export, permissions (RF-127:
 * the assistant has no access) and audit. CA-52, CA-53, CA-57. Everything is synthetic. The database is shared by the tests of the class,
 * so exact figures are asserted either on a patient/order scope or as the difference of two reads.
 */
class ReportApiTest extends ExpenseLabTestSupport {

	private static final String R = "/api/finance/reports/";
	private static final String[] REPORTS = { "summary", "cash-movements", "receivables", "expenses-by-category", "laboratories", "orders" };

	@Autowired
	private ReportService reportService;

	private static BigDecimal n(JsonNode node) {
		return node == null || node.isNull() ? null : new BigDecimal(node.asString());
	}

	private JsonNode get(Actor who, String url) throws Exception {
		return json(who.client().get(url).andExpect(status().isOk()));
	}

	/** A user with a custom role that holds only the given permissions. */
	private Actor customActor(String... permissions) throws Exception {
		String role = "RPT_" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
		jdbc.sql("INSERT INTO app_role (code, name) VALUES (:c, :n)").param("c", role).param("n", "Rol sintetico " + role).update();
		for (String permission : permissions) {
			jdbc.sql("INSERT INTO app_role_permission (role_code, permission_code) VALUES (:r, :p)").param("r", role).param("p", permission).update();
		}
		return actor(role);
	}

	private static byte[] bytes(ApiClient client, String url) throws Exception {
		return client.get(url).andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
	}

	private static String sheetOf(byte[] xlsx) throws Exception {
		try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(xlsx))) {
			for (ZipEntry e = zip.getNextEntry(); e != null; e = zip.getNextEntry()) {
				if (e.getName().equals("xl/worksheets/sheet1.xml")) {
					return new String(zip.readAllBytes(), StandardCharsets.UTF_8);
				}
			}
		}
		throw new AssertionError("the package has no sheet");
	}

	/**
	 * One patient with order A (500) and order B (200): a payment of 700 covers both, B's allocation is released and 50 of the freed money is
	 * refunded; a second payment of 100 goes to B and is reversed. Returns {patient, orderA, orderB}.
	 */
	private UUID[] scenario(Actor dentist, UUID method) throws Exception {
		UUID patient = patient();
		UUID a = order(dentist, patient, "500");
		UUID b = order(dentist, patient, "200");
		JsonNode first = pay(dentist, patient, "700", method, alloc(a, "500") + "," + alloc(b, "200"));
		String firstId = first.get("id").asString();
		String allocationOfB = null;
		for (JsonNode allocation : first.get("allocations")) {
			if (allocation.get("orderId").asString().equals(b.toString())) {
				allocationOfB = allocation.get("id").asString();
			}
		}
		dentist.client().post("/api/finance/payments/" + firstId + "/allocations/" + allocationOfB + "/release", "{\"reason\":\"Cambio de plan\"}")
				.andExpect(status().isOk());
		dentist.client().post("/api/finance/refunds", "{\"paymentId\":\"" + firstId + "\",\"amount\":\"50\",\"methodId\":\"" + method
				+ "\",\"reason\":\"Devolucion sintetica\"}").andExpect(status().isCreated());
		JsonNode second = pay(dentist, patient, "100", method, alloc(b, "100"));
		dentist.client().post("/api/finance/payments/" + second.get("id").asString() + "/reverse", "{\"reason\":\"Error de digitacion\"}")
				.andExpect(status().isOk());
		return new UUID[] { patient, a, b };
	}

	// ---- summary: accrued is not cash ---------------------------------------------------------------------------------

	@Test
	void theSummaryKeepsAccruedValueApartFromCashAndReversalsAndRefundsSubtract() throws Exception {
		Actor dentist = actor("DENTIST");
		UUID[] s = scenario(dentist, method(dentist, false));

		JsonNode summary = get(dentist, R + "summary?patientId=" + s[0]);
		assertThat(summary.get("accrued").get("agreedValue").asString()).isEqualTo("700");
		assertThat(summary.get("accrued").get("ordersCount").asLong()).isEqualTo(2);
		JsonNode cash = summary.get("cash");
		assertThat(cash.get("received").asString()).isEqualTo("800");
		assertThat(cash.get("reversals").asString()).isEqualTo("100");
		assertThat(cash.get("refunds").asString()).isEqualTo("50");
		assertThat(cash.get("netReceived").asString()).isEqualTo("650");
		// expenses and laboratories do not apply to a patient scope; the result of cash is not offered either
		assertThat(cash.get("expenses").isNull()).isTrue();
		assertThat(cash.get("labPayments").isNull()).isTrue();
		assertThat(cash.get("cashResult").isNull()).isTrue();
		assertThat(summary.get("labSection").asBoolean()).isFalse();
		assertThat(summary.get("balances").get("receivable").asString()).isEqualTo("200");
		assertThat(summary.get("balances").get("credit").asString()).isEqualTo("150");
		assertThat(summary.get("balances").get("labPayable").isNull()).isTrue();
		assertThat(summary.get("completeness").get("netProfitAvailable").asBoolean()).isFalse();
		assertThat(summary.get("completeness").get("note").asString()).contains("Utilidad neta no disponible");
		assertThat(summary.toString()).doesNotContain("netProfit\":");
		assertThat(summary.has("netProfit")).isFalse();
		assertThat(summary.get("period").get("from").asString()).isNotBlank();

		// one order: only the allocations that were not released count; refunds and credit do not apply
		JsonNode orderA = get(dentist, R + "summary?orderId=" + s[1]).get("cash");
		assertThat(orderA.get("received").asString()).isEqualTo("500");
		assertThat(orderA.get("refunds").isNull()).isTrue();
		assertThat(orderA.get("netReceived").asString()).isEqualTo("500");
		JsonNode orderB = get(dentist, R + "summary?orderId=" + s[2]);
		assertThat(orderB.get("cash").get("received").asString()).isEqualTo("100");
		assertThat(orderB.get("cash").get("reversals").asString()).isEqualTo("100");
		assertThat(orderB.get("cash").get("netReceived").asString()).isEqualTo("0");
		assertThat(orderB.get("balances").get("receivable").asString()).isEqualTo("200");
		assertThat(orderB.get("balances").get("credit").isNull()).isTrue();
	}

	@Test
	void anOrderIsNeverIncomeAndAnExpenseAndALabPaymentLeaveTheCash() throws Exception {
		Actor dentist = actor("DENTIST");
		UUID method = method(dentist, false);
		JsonNode before = get(dentist, R + "summary");
		assertThat(before.get("labSection").asBoolean()).isTrue();

		// an order alone: accrued grows, cash does not
		UUID patient = patient();
		UUID order = order(dentist, patient, "1000");
		JsonNode afterOrder = get(dentist, R + "summary");
		assertThat(n(afterOrder.get("accrued").get("agreedValue")).subtract(n(before.get("accrued").get("agreedValue")))).isEqualByComparingTo("1000");
		assertThat(n(afterOrder.get("cash").get("received"))).isEqualByComparingTo(n(before.get("cash").get("received")));
		assertThat(n(afterOrder.get("balances").get("receivable")).subtract(n(before.get("balances").get("receivable")))).isEqualByComparingTo("1000");

		// an expense of 250 (a second one of 75 is voided) and a lab payment of 100 (a second of 40 is voided)
		UUID category = expenseCategory(dentist);
		expense(dentist, category, method, "250");
		String voided = expense(dentist, category, method, "75").get("id").asString();
		dentist.client().post("/api/finance/expenses/" + voided + "/void", "{\"reason\":\"Error sintetico\"}").andExpect(status().isOk());
		UUID lab = laboratory(dentist);
		String job = labOrder(dentist, order, lab, "300").get("id").asString();
		labPayment(dentist, lab, "100", method, labAlloc(job, "100"));
		String lp2 = labPayment(dentist, lab, "40", method, labAlloc(job, "40")).get("id").asString();
		dentist.client().post("/api/finance/lab-payments/" + lp2 + "/void", "{\"reason\":\"Error sintetico\"}").andExpect(status().isOk());

		JsonNode after = get(dentist, R + "summary");
		assertThat(n(after.get("cash").get("expenses")).subtract(n(afterOrder.get("cash").get("expenses")))).isEqualByComparingTo("250");
		assertThat(n(after.get("cash").get("labPayments")).subtract(n(afterOrder.get("cash").get("labPayments")))).isEqualByComparingTo("100");
		assertThat(n(after.get("cash").get("cashResult")).subtract(n(afterOrder.get("cash").get("cashResult")))).isEqualByComparingTo("-350");
		assertThat(n(after.get("balances").get("labPayable")).subtract(n(afterOrder.get("balances").get("labPayable")))).isEqualByComparingTo("200");
		assertThat(after.get("completeness").get("netProfitAvailable").asBoolean()).isFalse();

		// CA-52: the figures of the summary equal the cash ledger of the same period
		JsonNode ledger = get(dentist, R + "cash-movements");
		assertThat(n(ledger.get("totals").get("net"))).isEqualByComparingTo(n(after.get("cash").get("cashResult")));
		BigDecimal sumIn = BigDecimal.ZERO;
		BigDecimal sumOut = BigDecimal.ZERO;
		for (JsonNode row : ledger.get("rows")) {
			sumIn = sumIn.add(n(row.get("in")));
			sumOut = sumOut.add(n(row.get("out")));
			assertThat(n(row.get("net"))).isEqualByComparingTo(n(row.get("in")).subtract(n(row.get("out"))));
		}
		assertThat(sumIn).isEqualByComparingTo(n(ledger.get("totals").get("in")));
		assertThat(sumOut).isEqualByComparingTo(n(ledger.get("totals").get("out")));
	}

	// ---- cash ledger by day and method --------------------------------------------------------------------------------

	@Test
	void theCashLedgerReportGroupsByDayAndMethodAndFiltersByDirection() throws Exception {
		Actor dentist = actor("DENTIST");
		UUID method = method(dentist, false);
		UUID patient = patient();
		UUID order = order(dentist, patient, "400");
		pay(dentist, patient, "400", method, alloc(order, "400"));
		UUID category = expenseCategory(dentist);
		expense(dentist, category, method, "30");
		String today = LocalDate.now().toString();

		JsonNode all = get(dentist, R + "cash-movements?method=" + method + "&from=" + today.substring(0, 8) + "01");
		assertThat(all.get("rows")).isNotEmpty();
		JsonNode totals = all.get("totals");
		assertThat(totals.get("in").asString()).isEqualTo("400");
		assertThat(totals.get("out").asString()).isEqualTo("30");
		assertThat(totals.get("net").asString()).isEqualTo("370");
		JsonNode onlyOut = get(dentist, R + "cash-movements?direction=OUT&method=" + method + "&from=" + today.substring(0, 8) + "01");
		assertThat(onlyOut.get("totals").get("in").asString()).isEqualTo("0");
		assertThat(onlyOut.get("totals").get("out").asString()).isEqualTo("30");
		dentist.client().get(R + "cash-movements?direction=SIDEWAYS").andExpect(status().isUnprocessableEntity());
		dentist.client().get(R + "cash-movements?from=2026-12-10&to=2026-12-01").andExpect(status().isUnprocessableEntity());
		// a period without movements is empty, not an error
		JsonNode empty = get(dentist, R + "cash-movements?from=2001-01-01&to=2001-01-31");
		assertThat(empty.get("rows")).isEmpty();
		assertThat(empty.get("totals").get("net").asString()).isEqualTo("0");
	}

	// ---- receivables ---------------------------------------------------------------------------------------------------

	@Test
	void receivablesAgeTheOutstandingBalanceAndListTheCreditBalances() throws Exception {
		Actor dentist = actor("DENTIST");
		UUID[] s = scenario(dentist, method(dentist, false));

		JsonNode today = get(dentist, R + "receivables");
		JsonNode row = rowOf(today, s[2]);
		assertThat(row.get("outstanding").asString()).isEqualTo("200");
		assertThat(row.get("agreedAmount").asString()).isEqualTo("200");
		assertThat(row.get("appliedAmount").asString()).isEqualTo("0");
		assertThat(row.get("ageDays").asLong()).isZero();
		assertThat(row.get("bucket").asString()).isEqualTo("0-30");
		assertThat(row.get("patientName").asString()).contains("Paciente");
		// a fully paid order is not receivable
		assertThat(rowOf(today, s[1])).isNull();
		assertThat(today.get("buckets")).hasSize(4);
		boolean credit = false;
		for (JsonNode c : today.get("creditBalances")) {
			if (c.get("patientId").asString().equals(s[0].toString())) {
				credit = true;
				assertThat(c.get("credit").asString()).isEqualTo("150");
			}
		}
		assertThat(credit).isTrue();

		assertThat(rowOf(get(dentist, R + "receivables?asOf=" + LocalDate.now().plusDays(45)), s[2]).get("bucket").asString()).isEqualTo("31-60");
		JsonNode old = get(dentist, R + "receivables?asOf=" + LocalDate.now().plusDays(75));
		assertThat(rowOf(old, s[2]).get("bucket").asString()).isEqualTo("61-90");
		assertThat(rowOf(get(dentist, R + "receivables?asOf=" + LocalDate.now().plusDays(120)), s[2]).get("bucket").asString()).isEqualTo("90+");
		assertThat(rowOf(get(dentist, R + "receivables?asOf=" + LocalDate.now().plusDays(120)), s[2]).get("ageDays").asLong()).isBetween(119L, 121L);
		// as of the past the order did not exist yet
		assertThat(rowOf(get(dentist, R + "receivables?asOf=" + LocalDate.now().minusDays(5)), s[2])).isNull();
	}

	private static JsonNode rowOf(JsonNode view, UUID orderId) {
		for (JsonNode r : view.get("rows")) {
			if (r.get("orderId").asString().equals(orderId.toString())) {
				return r;
			}
		}
		return null;
	}

	// ---- expenses by category, laboratories, orders --------------------------------------------------------------------

	@Test
	void expensesByCategoryExcludeVoidedExpensesAndReportTheirCount() throws Exception {
		Actor dentist = actor("DENTIST");
		UUID method = method(dentist, false);
		UUID category = expenseCategory(dentist);
		expense(dentist, category, method, "100");
		String second = expense(dentist, category, method, "50").get("id").asString();
		dentist.client().post("/api/finance/expenses/" + second + "/void", "{\"reason\":\"Error sintetico\"}").andExpect(status().isOk());

		JsonNode view = get(dentist, R + "expenses-by-category");
		JsonNode mine = null;
		for (JsonNode r : view.get("rows")) {
			if (r.get("categoryId").asString().equals(category.toString())) {
				mine = r;
			}
		}
		assertThat(mine).isNotNull();
		assertThat(mine.get("total").asString()).isEqualTo("100");
		assertThat(mine.get("count").asLong()).isEqualTo(1);
		assertThat(view.get("voidedCount").asLong()).isGreaterThanOrEqualTo(1);
		// the expense permission is enough (no need of finance:report:read) and the other way round
		get(customActor("finance:expense:read"), R + "expenses-by-category");
		get(customActor("finance:report:read"), R + "expenses-by-category");
		customActor("finance:report:export").client().get(R + "expenses-by-category").andExpect(status().isForbidden());
	}

	@Test
	void theLaboratoriesReportShowsCostPaidAndTheObligationAndNeedsLabPermission() throws Exception {
		Actor dentist = actor("DENTIST");
		UUID method = method(dentist, false);
		UUID order = order(dentist, patient(), "900");
		UUID lab = laboratory(dentist);
		String job = labOrder(dentist, order, lab, "300").get("id").asString();
		labPayment(dentist, lab, "100", method, labAlloc(job, "100"));

		JsonNode view = get(dentist, R + "laboratories?laboratoryId=" + lab);
		assertThat(view.get("rows")).hasSize(1);
		JsonNode row = view.get("rows").get(0);
		assertThat(row.get("costRegistered").asString()).isEqualTo("300");
		assertThat(row.get("paid").asString()).isEqualTo("100");
		assertThat(row.get("outstanding").asString()).isEqualTo("200");
		assertThat(row.get("paymentsInPeriod").asString()).isEqualTo("100");
		assertThat(view.get("totalOutstanding").asString()).isEqualTo("200");
		// outside the period of the payment the obligation remains but the payments of the period are zero
		assertThat(get(dentist, R + "laboratories?laboratoryId=" + lab + "&from=2001-01-01&to=2001-01-31").get("rows").get(0)
				.get("paymentsInPeriod").asString()).isEqualTo("0");

		// report permission without the lab permission (and the lab permission alone) are not enough
		customActor("finance:report:read").client().get(R + "laboratories").andExpect(status().isForbidden());
		customActor("finance:lab:read").client().get(R + "laboratories").andExpect(status().isForbidden());
		get(customActor("finance:report:read", "finance:lab:read"), R + "laboratories");
	}

	@Test
	void theOrdersReportShowsAgreedAppliedAndBalanceWithoutLabCostsOrClinicalData() throws Exception {
		Actor dentist = actor("DENTIST");
		UUID method = method(dentist, false);
		UUID patient = patient();
		UUID order = order(dentist, patient, "1000");
		pay(dentist, patient, "600", method, alloc(order, "600"));
		labOrder(dentist, order, laboratory(dentist), "7777");

		JsonNode view = get(dentist, R + "orders?patientId=" + patient);
		assertThat(view.get("rows")).hasSize(1);
		JsonNode row = view.get("rows").get(0);
		assertThat(row.get("agreedAmount").asString()).isEqualTo("1000");
		assertThat(row.get("appliedAmount").asString()).isEqualTo("600");
		assertThat(row.get("outstanding").asString()).isEqualTo("400");
		assertThat(row.get("status").asString()).isEqualTo("CREADA");
		assertThat(view.get("totalOutstanding").asString()).isEqualTo("400");
		// CA-44 / CA-57: no lab cost and no free text of the order
		assertThat(view.toString()).doesNotContain("7777").doesNotContain("Trabajo sintetico").doesNotContain("cost");
		assertThat(get(dentist, R + "orders?patientId=" + patient + "&status=ENTREGADA").get("rows")).isEmpty();
		assertThat(get(dentist, R + "orders?patientId=" + patient + "&status=creada").get("rows")).hasSize(1);
		dentist.client().get(R + "orders?status=INVENTADO").andExpect(status().isUnprocessableEntity());
	}

	// ---- permissions (RF-127, CA-54) and no writes ----------------------------------------------------------------------

	@Test
	void theAssistantAndUsersWithoutThePermissionAreDeniedEverywhere() throws Exception {
		Actor assistant = actor("ASSISTANT");
		Actor reportOnly = customActor("finance:report:read");
		for (String report : REPORTS) {
			assistant.client().get(R + report).andExpect(status().isForbidden());
			assistant.client().get(R + report + "/export").andExpect(status().isForbidden());
		}
		// the receivables report names patients: finance:report:read is not enough
		reportOnly.client().get(R + "receivables").andExpect(status().isForbidden());
		// the export needs finance:report:export on top of the report permission
		reportOnly.client().get(R + "summary/export").andExpect(status().isForbidden());
		customActor("finance:report:export").client().get(R + "summary/export").andExpect(status().isForbidden());
		// no session at all
		client().get(R + "summary").andExpect(status().isUnauthorized());
		// the denied exports are audited as failures
		assertThat(count("SELECT count(*) FROM audit_event WHERE event_type = 'FINANCE_REPORT_EXPORTED' AND outcome = 'FAILURE' AND actor_email = '"
				+ assistant.email() + "'")).isEqualTo(REPORTS.length);
		assertThat(count("SELECT count(*) FROM audit_event WHERE event_type = 'FINANCE_REPORT_EXPORTED' AND outcome = 'FAILURE' AND actor_email = '"
				+ reportOnly.email() + "' AND details->>'code' = 'FORBIDDEN'")).isEqualTo(1);
	}

	@Test
	void withoutTheLabPermissionTheSummaryOmitsEveryLaboratoryFigure() throws Exception {
		Actor noLab = customActor("finance:report:read");
		JsonNode summary = get(noLab, R + "summary");
		assertThat(summary.get("labSection").asBoolean()).isFalse();
		assertThat(summary.get("cash").get("labPayments").isNull()).isTrue();
		assertThat(summary.get("cash").get("cashResult").isNull()).isTrue();
		assertThat(summary.get("balances").get("labPayable").isNull()).isTrue();
		assertThat(summary.get("completeness").get("missingLabCosts").isNull()).isTrue();
		assertThat(summary.get("completeness").get("netProfitAvailable").asBoolean()).isFalse();
		JsonNode full = get(actor("ADMIN"), R + "summary");
		assertThat(full.get("labSection").asBoolean()).isTrue();
		assertThat(full.get("completeness").get("missingLabCosts").isNull()).isFalse();
	}

	@Test
	void readingTheReportsNeverWritesFinancialDataOrAudit() throws Exception {
		Actor dentist = actor("DENTIST");
		scenario(dentist, method(dentist, false));
		String tables = "(SELECT count(*) FROM cash_movement) + (SELECT count(*) FROM payment) + (SELECT count(*) FROM expense)"
				+ " + (SELECT count(*) FROM lab_payment) + (SELECT count(*) FROM work_order)";
		long rows = count("SELECT " + tables);
		long audit = count("SELECT count(*) FROM audit_event WHERE event_type = 'FINANCE_REPORT_EXPORTED'");
		for (String report : REPORTS) {
			get(dentist, R + report);
		}
		assertThat(count("SELECT " + tables)).isEqualTo(rows);
		assertThat(count("SELECT count(*) FROM audit_event WHERE event_type = 'FINANCE_REPORT_EXPORTED'")).isEqualTo(audit);
	}

	// ---- Excel export ----------------------------------------------------------------------------------------------------

	@Test
	void theExportIsAValidXlsxWithTheSameFiguresAndIsAudited() throws Exception {
		Actor dentist = actor("DENTIST");
		UUID[] s = scenario(dentist, method(dentist, false));
		String url = R + "summary/export?patientId=" + s[0];

		var response = dentist.client().get(url).andExpect(status().isOk())
				.andExpect(header().string("Content-Type", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
				.andExpect(header().string("Content-Disposition", org.hamcrest.Matchers.startsWith("attachment")))
				.andExpect(header().string("Content-Disposition", org.hamcrest.Matchers.containsString(".xlsx"))).andReturn().getResponse();
		String sheet = sheetOf(response.getContentAsByteArray());
		assertThat(response.getContentAsByteArray()[0]).isEqualTo((byte) 'P'); // zip signature "PK"
		assertThat(sheet).contains("Resumen financiero").contains("Reporte de gestión; no es contabilidad ni factura.").contains("Generado: ")
				.contains("Filtro: un paciente");
		// accrued 700, received 800, reversals 100, refunds 50, net 650, receivable 200, credit 150 as numeric cells
		assertThat(sheet).contains("<v>700</v>", "<v>800</v>", "<v>100</v>", "<v>50</v>", "<v>650</v>", "<v>200</v>", "<v>150</v>")
				.contains("No disponible").contains("NO es dinero recibido");
		// CA-57: no clinical data and no patient identity in a summary
		assertThat(sheet).doesNotContain("Trabajo sintetico").doesNotContain(s[0].toString());

		String details = jdbc.sql("SELECT details::text FROM audit_event WHERE event_type = 'FINANCE_REPORT_EXPORTED' AND outcome = 'SUCCESS' AND actor_email = :e")
				.param("e", dentist.email()).query(String.class).single();
		assertThat(details).contains("summary").contains("byPatient").contains("rows").doesNotContain(s[0].toString()).doesNotContain("Paciente");
	}

	@Test
	void everyReportExportsAndTheReceivablesExportNamesPatientsOnlyWithItsPermission() throws Exception {
		Actor dentist = actor("DENTIST");
		UUID[] s = scenario(dentist, method(dentist, false));
		for (String report : REPORTS) {
			byte[] xlsx = bytes(dentist.client(), R + report + "/export");
			assertThat(sheetOf(xlsx)).contains("Reporte de gestión; no es contabilidad ni factura.");
		}
		assertThat(sheetOf(bytes(dentist.client(), R + "receivables/export"))).contains("Cartera").contains("Paciente Sintetico").contains("<v>200</v>");
		assertThat(sheetOf(bytes(dentist.client(), R + "orders/export?patientId=" + s[0]))).contains("Órdenes de trabajo").contains("OT-");
		assertThat(sheetOf(bytes(dentist.client(), R + "cash-movements/export"))).contains("Libro de caja").contains("Total");
		// the receivables export also needs the receivables permission
		Actor exporter = customActor("finance:report:export", "finance:report:read");
		exporter.client().get(R + "receivables/export").andExpect(status().isForbidden());
		bytes(exporter.client(), R + "orders/export");
		dentist.client().get(R + "unknown/export").andExpect(status().isNotFound());
		assertThat(count("SELECT count(*) FROM audit_event WHERE event_type = 'FINANCE_REPORT_EXPORTED' AND outcome = 'SUCCESS' AND actor_email = '"
				+ dentist.email() + "'")).isEqualTo(REPORTS.length + 3);
	}

	@Test
	void aReportBiggerThanTheConfiguredLimitIsRefusedAndAudited() throws Exception {
		Actor dentist = actor("DENTIST");
		UUID patient = patient();
		UUID order = order(dentist, patient, "100");
		pay(dentist, patient, "40", method(dentist, false), alloc(order, "40"));
		pay(dentist, patient, "60", method(dentist, false), alloc(order, "60"));
		Object target = AopTestUtils.getUltimateTargetObject(reportService);
		Object original = ReflectionTestUtils.getField(target, "maxRows");
		ReflectionTestUtils.setField(target, "maxRows", 1);
		try {
			dentist.client().get(R + "cash-movements").andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("REPORT_TOO_LARGE"));
			dentist.client().get(R + "cash-movements/export").andExpect(status().isUnprocessableEntity());
		}
		finally {
			ReflectionTestUtils.setField(target, "maxRows", original);
		}
		assertThat(count("SELECT count(*) FROM audit_event WHERE event_type = 'FINANCE_REPORT_EXPORTED' AND outcome = 'FAILURE' AND actor_email = '"
				+ dentist.email() + "' AND details->>'code' = 'REPORT_TOO_LARGE'")).isEqualTo(1);
	}

	@Test
	void v26OnlySeedsThePermissionsForAdminAndDentistAndCreatesNoTable() {
		for (String role : new String[] { "ADMIN", "DENTIST" }) {
			assertThat(jdbc.sql("SELECT permission_code FROM app_role_permission WHERE role_code = :r AND permission_code LIKE 'finance:report:%' ORDER BY 1")
					.param("r", role).query(String.class).list()).containsExactly("finance:report:export", "finance:report:read", "finance:report:receivables");
		}
		assertThat(count("SELECT count(*) FROM app_role_permission WHERE role_code = 'ASSISTANT' AND permission_code LIKE 'finance:report:%'")).isZero();
		assertThat(count("SELECT count(*) FROM app_permission WHERE code LIKE 'finance:report:%'")).isEqualTo(3);
		assertThat(count("SELECT count(*) FROM flyway_schema_history WHERE version = '26' AND success")).isEqualTo(1);
	}
}
