package com.sonrisa.agenda.domain;

import java.time.Instant;
import java.util.UUID;

/**
 * One confirmation request of an appointment. {@code token} is the opaque secret carried by the reply buttons: it is never
 * returned by the API, never audited and never printed ({@link #toString()} leaves it out).
 */
public record AppointmentConfirmation(UUID id, UUID appointmentId, UUID patientId, Instant appointmentStartsAt, String token,
		ConfirmationStatus status, String statusReason, Instant requestedAt, Instant expiresAt, Instant respondedAt,
		String responseMessageId) {

	@Override
	public String toString() {
		return "AppointmentConfirmation[id=" + id + ", appointmentId=" + appointmentId + ", status=" + status + "]";
	}
}
