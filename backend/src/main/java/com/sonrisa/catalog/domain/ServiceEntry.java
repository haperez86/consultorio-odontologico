package com.sonrisa.catalog.domain;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** A service of the clinic catalog. Optional attributes stay {@code null} until the clinic defines them. */
public record ServiceEntry(
		UUID id,
		String name,
		String description,
		String category,
		Integer suggestedDurationMinutes,
		String priceType,
		BigDecimal referencePrice,
		boolean active,
		Instant createdAt,
		Instant updatedAt) {
}
