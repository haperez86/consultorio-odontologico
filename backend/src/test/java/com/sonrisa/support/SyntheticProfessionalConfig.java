package com.sonrisa.support;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

import com.sonrisa.documents.professional.ProfessionalLookup;
import com.sonrisa.documents.professional.ProfessionalLookup.Status;
import com.sonrisa.documents.professional.ProfessionalProfileResolver;
import com.sonrisa.documents.professional.ProfessionalSnapshots;
import com.sonrisa.documents.professional.VerifiedProfessional;

/**
 * Synthetic professional profiles for automated tests only. Users are verified with invented data unless a test overrides
 * them; production never sees this class (the real source is clinic_professional once V16 is approved).
 */
@TestConfiguration
@ConditionalOnProperty(name = "sonrisa.test.real-professionals", havingValue = "false", matchIfMissing = true)
public class SyntheticProfessionalConfig {

	/** Per-user overrides set by tests. */
	public static final Map<UUID, ProfessionalLookup> OVERRIDES = new ConcurrentHashMap<>();

	public static ProfessionalLookup syntheticProfile(UUID userId) {
		return ProfessionalLookup.fromLinkedProfile(userId, true, "Odontologo Sintetico " + userId.toString().substring(0, 4),
				"RP-" + userId.toString().substring(0, 6), "Endodoncia");
	}

	public static void block(UUID userId, Status status) {
		OVERRIDES.put(userId, ProfessionalLookup.of(status));
	}

	public static void reset() {
		OVERRIDES.clear();
	}

	@Bean
	@Primary
	ProfessionalProfileResolver syntheticProfessionals() {
		return userId -> OVERRIDES.getOrDefault(userId, syntheticProfile(userId));
	}

	/** Synthetic profiles are not rows of clinic_professional, so there is nothing to snapshot or to re-validate. */
	@Bean
	@Primary
	ProfessionalSnapshots syntheticSnapshots() {
		return new ProfessionalSnapshots() {
			@Override
			public void record(UUID documentId, UUID issuingUserId, VerifiedProfessional professional) {
			}

			@Override
			public void requireValidForSigning(UUID documentId, UUID signingUserId, java.time.OffsetDateTime issuedAt) {
			}
		};
	}
}
