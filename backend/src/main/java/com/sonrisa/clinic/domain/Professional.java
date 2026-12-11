package com.sonrisa.clinic.domain;

import java.util.UUID;

/** A professional listed by the clinic. Only the full name is required. */
public record Professional(
		UUID id,
		String fullName,
		String title,
		String specialty,
		String licenseNumber,
		int displayOrder,
		boolean active) {
}
