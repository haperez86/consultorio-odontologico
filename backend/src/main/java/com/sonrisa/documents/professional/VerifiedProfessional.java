package com.sonrisa.documents.professional;

import java.util.UUID;

/**
 * The official identity of the professional who issues and signs a document, taken from {@code clinic_professional}
 * through the approved link to {@code app_user}. Never built from free text typed by the user.
 *
 * @param professionalId id of the {@code clinic_professional} row
 * @param specialty optional: only formats that print it require it
 * @param title optional professional title
 * @param userId the linked account; null only for synthetic profiles used by automated tests
 * @param linkId the current link; null only for synthetic profiles used by automated tests
 */
public record VerifiedProfessional(UUID professionalId, String fullName, String licenseNumber, String specialty, String title,
		UUID userId, UUID linkId) {

	public VerifiedProfessional {
		if (professionalId == null || fullName == null || fullName.isBlank() || licenseNumber == null || licenseNumber.isBlank()) {
			throw new IllegalArgumentException("A verified professional needs id, full name and license number.");
		}
		fullName = fullName.strip();
		licenseNumber = licenseNumber.strip();
		specialty = specialty == null || specialty.isBlank() ? null : specialty.strip();
		title = title == null || title.isBlank() ? null : title.strip();
	}

	/** Profile without link information (synthetic profiles of automated tests). */
	public VerifiedProfessional(UUID professionalId, String fullName, String licenseNumber, String specialty) {
		this(professionalId, fullName, licenseNumber, specialty, null, null, null);
	}
}
