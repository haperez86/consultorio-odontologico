package com.sonrisa.clinical.visual.domain;

import java.time.Instant;
import java.util.UUID;

/** One odontogram finding. Append-only: a newer finding for the same tooth and surface supersedes it. */
public record ToothFindingEntry(UUID id, int toothCode, String surface, String conditionCode, String conditionName,
		String notes, UUID encounterId, UUID supersedesId, Instant createdAt, Author author) {
}
