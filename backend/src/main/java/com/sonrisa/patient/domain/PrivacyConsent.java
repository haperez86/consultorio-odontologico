package com.sonrisa.patient.domain;

import java.time.Instant;
import java.util.UUID;

/** One immutable data-protection consent decision (RF-009). Only the policy version is recorded. */
public record PrivacyConsent(
		UUID id,
		UUID patientId,
		String decision,
		String policyVersion,
		String channel,
		String givenBy,
		UUID representativeId,
		Instant grantedAt,
		String evidenceNote,
		Instant recordedAt,
		String recordedByName) {

	public boolean withdrawn() {
		return "REJECTED".equals(decision) || "REVOKED".equals(decision);
	}
}
