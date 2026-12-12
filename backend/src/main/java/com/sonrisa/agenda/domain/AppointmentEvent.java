package com.sonrisa.agenda.domain;

import java.time.Instant;
import java.util.UUID;

/** One entry of the functional history of an appointment (RF-014). */
public record AppointmentEvent(
		UUID id,
		String eventType,
		AppointmentStatus fromStatus,
		AppointmentStatus toStatus,
		Instant fromStartsAt,
		Instant fromEndsAt,
		Instant toStartsAt,
		Instant toEndsAt,
		String reason,
		String actorName,
		Instant occurredAt) {
}
