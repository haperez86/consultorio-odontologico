package com.sonrisa.clinical.visual.domain;

import java.time.Instant;
import java.util.UUID;

/** One version of a diagnosis written by the professional (RF-026). Append-only. */
public record DiagnosisEntry(UUID id, Integer toothCode, String description, String status, UUID encounterId,
		UUID supersedesId, Instant createdAt, Author author) {
}
