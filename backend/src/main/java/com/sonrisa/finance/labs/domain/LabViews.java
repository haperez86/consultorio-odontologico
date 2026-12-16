package com.sonrisa.finance.labs.domain;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** JSON views of the laboratories (F4). Money is always a decimal string; instants are ISO-8601 UTC; calendar dates are YYYY-MM-DD. */
public final class LabViews {

	private LabViews() {
	}

	public record Ref(UUID id, String label) {
	}

	public record LaboratoryView(UUID id, String name, String contact, boolean active, Instant createdAt) {
	}

	public record CostReferenceView(UUID id, UUID laboratoryId, UUID serviceId, String serviceName, String amount, String reason,
			String actorName, Instant at) {
	}

	public record CostVersionView(int version, String amount, String kind, String reason, String actorName, Instant at) {
	}

	public record DateEventView(String kind, LocalDate occurredOn, LocalDate previousOn, String reason, String actorName, Instant at) {
	}

	/** The three explicit dates of a job, separate and never derived from one another or from a status. */
	public record Dates(LocalDate requestedOn, LocalDate receivedOn, LocalDate deliveredOn) {
	}

	/** {@code cost} is the current (last) cost, null while none is registered; {@code paid} counts only payments not voided. */
	public record LabOrderView(UUID id, UUID workOrderId, String workOrderNumber, UUID workOrderItemId, Ref laboratory, String note,
			Dates dates, String cost, String paid, String outstanding, List<CostVersionView> costs, List<DateEventView> dateEvents,
			String createdByName, Instant createdAt) {
	}

	public record LabAllocationView(UUID labOrderId, String amount) {
	}

	public record LabVoidView(String reason, String actorName, Instant at) {
	}

	/** {@code status} is ACTIVE or VOIDED: the original stays visible when voided (S6). */
	public record LabPaymentView(UUID id, String number, UUID laboratoryId, String amount, Instant paidAt, Ref method, String reference,
			String note, String status, String applied, String unapplied, List<LabAllocationView> allocations, LabVoidView voided,
			String createdByName, Instant createdAt) {
	}

	public record LaboratoryBalanceView(UUID laboratoryId, String costRegistered, String paid, String outstanding, String unappliedPayments,
			List<LabOrderView> orders) {
	}
}
