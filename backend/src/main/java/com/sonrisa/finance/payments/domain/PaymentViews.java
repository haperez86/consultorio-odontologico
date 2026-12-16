package com.sonrisa.finance.payments.domain;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** JSON views of the payments (F2). Money is always a decimal string; instants are ISO-8601 UTC. */
public final class PaymentViews {

	private PaymentViews() {
	}

	public record MethodView(UUID id, String code, String label, boolean active, boolean requiresReference, Instant createdAt) {
	}

	public record MethodRef(UUID id, String label) {
	}

	public record Payer(String type, String name, String document, String relationship) {
	}

	public record AllocationView(UUID id, UUID orderId, String orderNumber, String amount, boolean released) {
	}

	public record ReversalView(String reason, String actorName, Instant at) {
	}

	public record PaymentView(UUID id, String number, UUID patientId, String amount, Instant paidAt, MethodRef method, String reference,
			Payer payer, String status, String applied, String refunded, String unapplied, List<AllocationView> allocations,
			String receivedByName, String note, Instant createdAt, ReversalView reversal) {
	}

	public record Balances(String agreed, String received, String applied, String outstanding, String credit, String refunded) {
	}

	public record OrderSummary(UUID id, String number, String status, String description, String agreedAmount, String appliedAmount,
			String outstandingAmount, Instant createdAt) {
	}

	public record AccountView(UUID patientId, Balances balances, List<OrderSummary> orders, List<PaymentView> payments) {
	}

	public record ReceiptAllocation(String orderNumber, String amount) {
	}

	/** Internal receipt: NOT a fiscal document and without clinical data. */
	public record ReceiptView(String number, Instant paidAt, String patientName, String patientDocument, String amount, String method,
			String reference, String payerName, List<ReceiptAllocation> allocations, String receivedByName, String status,
			String notice) {
	}

	public record BalanceDifference(String kind, UUID patientId, UUID orderId, UUID paymentId, String expected, String actual) {
	}
}
