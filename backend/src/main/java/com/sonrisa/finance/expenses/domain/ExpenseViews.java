package com.sonrisa.finance.expenses.domain;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/** JSON views of the expenses (F3). Money is always a decimal string; instants are ISO-8601 UTC; calendar dates are YYYY-MM-DD. */
public final class ExpenseViews {

	private ExpenseViews() {
	}

	public record CategoryView(UUID id, String code, String label, boolean active, Instant createdAt) {
	}

	public record Ref(UUID id, String label) {
	}

	public record VoidView(String reason, String actorName, Instant at) {
	}

	public record AttachmentView(String originalName, String contentType, long sizeBytes, Instant at) {
	}

	/** {@code status} is ACTIVE or VOIDED: a voided expense stays visible with its reason, author and date (S6). */
	public record ExpenseView(UUID id, String number, LocalDate expenseDate, String concept, Ref category, String amount, Ref method,
			String responsibleName, String supplierName, String note, String status, VoidView voided, AttachmentView attachment,
			String createdByName, Instant createdAt) {
	}
}
