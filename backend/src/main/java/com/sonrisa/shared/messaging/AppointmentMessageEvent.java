package com.sonrisa.shared.messaging;

import java.time.Instant;
import java.util.UUID;

/**
 * Neutral notice that something happened to an appointment and the patient may need to be told. Published by the agenda
 * inside its own transaction and consumed by the messaging module, which therefore never depends on agenda classes.
 * Carries no clinical data: only references and the new date.
 */
public record AppointmentMessageEvent(Kind kind, UUID appointmentId, UUID patientId, Instant startsAt, UUID actorUserId) {

	public enum Kind {
		/** A new appointment was created (also the new appointment of a reschedule is announced as RESCHEDULED). */
		CREATED,
		/** The appointment was cancelled. {@code startsAt} is the cancelled date. */
		CANCELLED,
		/** The appointment was moved. {@code appointmentId} is the NEW appointment; {@code startsAt} its new date. */
		RESCHEDULED,
		/** Silent: pending messages of an appointment that no longer applies must be withdrawn. */
		SUPERSEDED
	}
}
