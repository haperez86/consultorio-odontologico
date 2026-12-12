package com.sonrisa.agenda.domain;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

/** An appointment. Administrative scheduling data only. */
public record Appointment(
		UUID id,
		UUID patientId,
		UUID serviceId,
		String reason,
		Instant startsAt,
		Instant endsAt,
		AppointmentStatus status,
		String adminNotes,
		Instant checkedInAt,
		Instant startedAt,
		Instant completedAt,
		Instant cancelledAt,
		String cancellationReason,
		UUID rescheduledFromId,
		UUID rescheduledToId,
		Instant createdAt,
		Instant updatedAt) {

	public long durationMinutes() {
		return Duration.between(startsAt, endsAt).toMinutes();
	}
}
