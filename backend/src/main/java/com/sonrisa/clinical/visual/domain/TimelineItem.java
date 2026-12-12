package com.sonrisa.clinical.visual.domain;

import java.time.Instant;
import java.util.UUID;

/** One generic line of the clinical timeline. {@code title} never carries free clinical text. */
public record TimelineItem(String type, Instant at, Author author, String title, String refType, UUID refId,
		UUID encounterId) {
}
