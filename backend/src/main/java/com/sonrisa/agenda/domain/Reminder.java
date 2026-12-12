package com.sonrisa.agenda.domain;

import java.time.Instant;
import java.util.UUID;

/** A simulated reminder (RF-015). Nothing is ever sent outside the application. */
public record Reminder(
		UUID id,
		UUID appointmentId,
		String status,
		String blockedReason,
		Instant scheduledFor,
		Instant simulatedAt,
		String messagePreview) {

	public static final String SCHEDULED = "SCHEDULED";
	public static final String SENT_SIMULATED = "SENT_SIMULATED";
	public static final String BLOCKED = "BLOCKED";
	public static final String CANCELLED = "CANCELLED";
}
