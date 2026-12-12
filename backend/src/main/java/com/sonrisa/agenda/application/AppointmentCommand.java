package com.sonrisa.agenda.application;

import java.time.Instant;
import java.util.UUID;

/** Inputs of the appointment use cases (already syntactically validated by the web layer). */
public final class AppointmentCommand {

	private AppointmentCommand() {
	}

	public record Create(UUID patientId, UUID serviceId, String reason, Instant startsAt, Integer durationMinutes,
			String adminNotes) {
	}

	public record Update(UUID serviceId, String reason, String adminNotes) {
	}

	public record Reschedule(Instant startsAt, Integer durationMinutes, String reason) {
	}
}
