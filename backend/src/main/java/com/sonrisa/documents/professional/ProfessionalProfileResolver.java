package com.sonrisa.documents.professional;

import java.util.UUID;

/**
 * Integration contract for the official professional identity. The real implementation reads {@code clinic_professional}
 * through the approved user-to-professional link (migration V16, not applied yet). The association is never inferred from
 * e-mail, user name or any other field.
 */
public interface ProfessionalProfileResolver {

	ProfessionalLookup lookup(UUID appUserId);
}
