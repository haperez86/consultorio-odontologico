package com.sonrisa.documents.professional;

import java.util.UUID;

import org.springframework.stereotype.Component;

import com.sonrisa.documents.professional.ProfessionalLookup.Status;

/**
 * Default until V16 exists: no profile can be verified, so documents that need a professional are blocked. It is replaced
 * by the clinic_professional implementation once V16 is approved (tests override it with a synthetic one).
 */
@Component
class PendingLinkProfessionalResolver implements ProfessionalProfileResolver {

	@Override
	public ProfessionalLookup lookup(UUID appUserId) {
		return ProfessionalLookup.of(Status.LINK_MODEL_UNAVAILABLE);
	}
}
