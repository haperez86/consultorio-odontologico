package com.sonrisa.documents.professional;

import java.util.UUID;

/** Outcome of resolving the professional profile of a user. Only {@link Status#VERIFIED} carries a profile. */
public record ProfessionalLookup(Status status, VerifiedProfessional professional) {

	public enum Status {
		/** Linked, active and complete: documents may be issued. */
		VERIFIED,
		/** The user has no approved link to a clinic professional. */
		NOT_LINKED,
		/** Linked, but name or license number is missing. */
		PROFILE_INCOMPLETE,
		/** Linked to a professional that is no longer active. */
		INACTIVE,
		/** The linked account is disabled or no longer has the DENTIST role. */
		ACCOUNT_INELIGIBLE,
		/** The link model (V16) is not available yet, so no profile can be verified. */
		LINK_MODEL_UNAVAILABLE
	}

	public ProfessionalLookup {
		if ((status == Status.VERIFIED) != (professional != null)) {
			throw new IllegalArgumentException("Only a VERIFIED lookup carries a professional.");
		}
	}

	public static ProfessionalLookup verified(VerifiedProfessional professional) {
		return new ProfessionalLookup(Status.VERIFIED, professional);
	}

	public static ProfessionalLookup of(Status status) {
		return new ProfessionalLookup(status, null);
	}

	/**
	 * Helper for the future {@code clinic_professional} implementation: decides the status of a linked row so the
	 * completeness rule lives in one place.
	 */
	public static ProfessionalLookup fromLinkedProfile(UUID professionalId, boolean active, String fullName, String licenseNumber,
			String specialty) {
		if (!active) {
			return of(Status.INACTIVE);
		}
		if (fullName == null || fullName.isBlank() || licenseNumber == null || licenseNumber.isBlank()) {
			return of(Status.PROFILE_INCOMPLETE);
		}
		return verified(new VerifiedProfessional(professionalId, fullName, licenseNumber, specialty));
	}

	public boolean isVerified() {
		return status == Status.VERIFIED;
	}

	/** Message for the dentist/administrator: what is missing and who can fix it. Spanish, no technical detail. */
	public String userMessage() {
		return switch (status) {
			case VERIFIED -> "El perfil profesional está verificado.";
			case NOT_LINKED, LINK_MODEL_UNAVAILABLE -> "Falta asociar su usuario a un perfil profesional del consultorio. "
					+ "Un administrador con permiso para asociar profesionales debe vincularlo antes de emitir documentos.";
			case PROFILE_INCOMPLETE -> "El perfil profesional asociado está incompleto: falta el nombre o el registro profesional. "
					+ "Complételo en la configuración del consultorio.";
			case ACCOUNT_INELIGIBLE -> "Su cuenta no está habilitada como odontólogo. Un administrador debe revisar su usuario y su rol.";
			case INACTIVE -> "El perfil profesional asociado está inactivo. Un administrador debe reactivarlo o asociar otro perfil.";
		};
	}
}
