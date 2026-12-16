package com.sonrisa.finance.reports.domain;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * JSON views of the management reports (13.8-13.10). Money is always a decimal string (S5). Nothing here carries clinical data (CA-57).
 * Every figure is labelled either as ACCRUED (agreed value, not money received) or as CASH (effective money movements).
 */
public final class ReportViews {

	private ReportViews() {
	}

	public record Period(LocalDate from, LocalDate to) {
	}

	/** Agreed value of the orders created in the period: NOT money received. */
	public record Accrued(String agreedValue, String adjustments, long ordersCount) {
	}

	/** Effective money movements of the cash ledger in the period. Fields that do not apply to the scope or the actor are null. */
	public record Cash(String received, String reversals, String refunds, String netReceived, String expenses, String labPayments,
			String cashResult) {
	}

	/** Derived balances (receivable, credit in favour of patients, payable to laboratories) at the moment of the query. */
	public record Balances(String receivable, String credit, String labPayable) {
	}

	public record Completeness(Long missingLabCosts, boolean netProfitAvailable, String note) {
	}

	public record SummaryView(Period period, Accrued accrued, Cash cash, Balances balances, Completeness completeness, boolean labSection) {
	}

	public record CashRow(LocalDate date, String method, String in, String out, String net) {
	}

	public record CashTotals(String in, String out, String net) {
	}

	public record CashMovementsView(Period period, List<CashRow> rows, CashTotals totals) {
	}

	public record ReceivableRow(UUID patientId, String patientName, UUID orderId, String orderNumber, String status, String agreedAmount,
			String appliedAmount, String outstanding, long ageDays, String bucket) {
	}

	public record CreditRow(UUID patientId, String patientName, String credit) {
	}

	public record BucketTotal(String bucket, String outstanding, long orders) {
	}

	public record ReceivablesView(LocalDate asOf, List<ReceivableRow> rows, List<BucketTotal> buckets, String totalOutstanding,
			List<CreditRow> creditBalances) {
	}

	public record CategoryRow(UUID categoryId, String category, String total, long count) {
	}

	public record ExpensesByCategoryView(Period period, List<CategoryRow> rows, String total, long voidedCount) {
	}

	public record LaboratoryRow(UUID laboratoryId, String laboratory, String costRegistered, String paid, String outstanding,
			String unappliedPayments, String paymentsInPeriod) {
	}

	public record LaboratoriesView(Period period, List<LaboratoryRow> rows, String totalCostRegistered, String totalPaid,
			String totalOutstanding, String totalPaymentsInPeriod) {
	}

	public record OrderRow(UUID orderId, String number, UUID patientId, String patientName, String status, String agreedAmount,
			String appliedAmount, String outstanding, java.time.Instant createdAt) {
	}

	public record OrdersView(Period period, List<OrderRow> rows, String totalAgreed, String totalApplied, String totalOutstanding) {
	}
}
