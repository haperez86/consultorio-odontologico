package com.sonrisa.messaging.domain;

import java.time.Instant;
import java.util.UUID;

/** One outbox row. The recipient phone is never stored: only {@code toPhoneMasked}. No clinical data. */
public record OutboundMessage(UUID id, MessageKind kind, UUID appointmentId, UUID patientId, UUID templateId,
		String toPhoneMasked, String renderedText, MessageStatus status, String blockedReason, String dedupeKey,
		ProviderKind provider, String providerMessageId, int attempts, Instant nextAttemptAt, String errorCode,
		String errorDetail, Instant scheduledFor, Instant sentAt, Instant deliveredAt, Instant readAt, Instant createdAt) {
}
