package com.sonrisa.clinic.domain;

import java.time.Instant;

/**
 * The single clinic. {@code displayName} and {@code timezone} are always present (timezone defaults to
 * America/Bogota, specification section 8.3); the rest is optional administrable data.
 */
public record Clinic(
		String displayName,
		String legalName,
		String tagline,
		String phone,
		String email,
		String address,
		String city,
		String primaryColor,
		String accentColor,
		String timezone,
		Instant updatedAt) {
}
