package com.sonrisa.documents.professional;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * Immutable copy of the responsible professional of an issued document (V16). Both operations run inside the
 * caller's transaction: if recording fails, the issuing is rolled back as a whole.
 */
public interface ProfessionalSnapshots {

	/**
	 * Records the snapshot of {@code professional}; must be called after the issuing UPDATE of the document and in the
	 * same transaction. Throws a business error (409) when the database rejects it.
	 */
	void record(UUID documentId, UUID issuingUserId, VerifiedProfessional professional);

	/**
	 * Re-validates, at signing time, that the signing account is still the document's responsible professional and still
	 * qualifies (enabled, DENTIST role, current link, active and complete profile). Documents issued before V16 are
	 * historical and are not affected.
	 */
	void requireValidForSigning(UUID documentId, UUID signingUserId, OffsetDateTime issuedAt);
}
