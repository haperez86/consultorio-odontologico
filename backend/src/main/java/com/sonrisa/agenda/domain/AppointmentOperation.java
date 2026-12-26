package com.sonrisa.agenda.domain;

import java.time.Instant;
import java.util.UUID;

/** One attempt to create an appointment, identified by the key its author chose. */
public record AppointmentOperation(UUID key, UUID patientId, Instant startsAt, String requestHash, State state,
		UUID appointmentId, AppointmentStatus appointmentStatus) {

	public enum State {
		/** Registered; no appointment yet. */
		PENDING,
		/** The appointment was created; it may have been cancelled or rescheduled since. */
		COMPLETED,
		/** Given up: this key can never create an appointment. */
		ABANDONED
	}
}
