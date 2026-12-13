package com.sonrisa.documents.professional;

import java.util.UUID;

/**
 * The official identity of the professional who issues and signs a document, taken from {@code clinic_professional}
 * through the approved link to {@code app_user}. Never built from free text typed by the user.
 *
 * @param professionalId id of the {@code clinic_professional} row
 * @param specialty optional: only formats that print it require it
 */
public record VerifiedProfessional(UUID professionalId, String fullName, String licenseNumber, String specialty) {

	public VerifiedProfessional {
		if (professionalId == null || fullName == null || fullName.isBlank() || licenseNumber == null || licenseNumber.isBlank()) {
			throw new IllegalArgumentException("A verified professional needs id, full name and license number.");
		}
		fullName = fullName.strip();
		licenseNumber = licenseNumber.strip();
		specialty = specialty == null || specialty.isBlank() ? null : specialty.strip();
	}
}
