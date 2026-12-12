package com.sonrisa.patient.domain;

import java.time.Instant;
import java.util.UUID;

/** One immutable communication preference record (RF-010). */
public record CommunicationPreference(
		UUID id,
		UUID patientId,
		String channel,
		String status,
		String source,
		String note,
		Instant recordedAt,
		String recordedByName) {
}
