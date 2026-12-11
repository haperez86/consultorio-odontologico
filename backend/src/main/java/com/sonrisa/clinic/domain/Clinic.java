package com.sonrisa.clinic.domain;

import java.time.Instant;

/** The single clinic. Only {@code displayName} is always present; the rest is optional administrable data. */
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
		Instant updatedAt) {
}
