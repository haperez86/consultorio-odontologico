package com.sonrisa.finance.orders.domain;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Read models of a work order. Money is a decimal string (S5). */
public final class OrderViews {

	private OrderViews() {
	}

	public record ItemView(UUID id, UUID serviceId, String serviceName, String description, int quantity, String unitAmount,
			String referenceAmount, String priceSource, String customReason, String lineAmount) {
	}

	public record AdjustmentView(UUID id, String kind, String amount, String reason, String actorName, Instant at) {
	}

	public record EventView(String kind, String fromStatus, String toStatus, String reason, String disposition, String actorName,
			Instant occurredAt, Instant at) {
	}

	public record Dates(Instant impressionTakenAt, Instant sentToLabAt, Instant receivedFromLabAt, LocalDate expectedDeliveryOn,
			Instant deliveredAt, String deliveredByName, String receivedByName) {
	}

	/** {@code treatmentItemName} is the read-only description of the linked treatment-plan item (null when the order has none). */
	public record OrderView(UUID id, String number, UUID patientId, UUID treatmentPlanId, UUID treatmentItemId, String treatmentItemName,
			String status,
			String description, String source, String externalRef, List<ItemView> items, List<AdjustmentView> adjustments,
			String agreedAmount, String appliedAmount, String outstandingAmount, Dates dates, List<EventView> events,
			String createdBy, Instant createdAt) {
	}
}
