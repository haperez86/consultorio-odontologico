package com.sonrisa.agenda.domain;

import java.time.Instant;
import java.util.UUID;

/**
 * What the agenda shows about a confirmation request: the answer and the delivery of the message that asked for it. No token,
 * no phone number, no message text. {@code overdue} is true when the deadline passed with no answer, whether or not the
 * clinic marks such requests as expired.
 */
public record ConfirmationSummary(UUID id, ConfirmationStatus status, String statusReason, Instant requestedAt,
		Instant expiresAt, Instant respondedAt, boolean overdue, int messageCount, String lastMessageStatus,
		String lastMessageBlockedReason, String lastMessageErrorCode, Instant lastMessageAt, Instant lastSentAt,
		Instant lastDeliveredAt, Instant lastReadAt) {
}
