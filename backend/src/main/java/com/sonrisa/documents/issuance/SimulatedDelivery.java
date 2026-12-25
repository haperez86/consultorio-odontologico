package com.sonrisa.documents.issuance;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.stereotype.Component;

/**
 * Whether the remote signing link and its code may be handed back to the caller instead of being delivered to the signer.
 * That is only a stand-in for tests: it is off by default and the application refuses to start with it outside the
 * {@code test} profile, because staff holding both secrets could sign in the patient's place.
 */
@Component
class SimulatedDelivery {

	static final String PROPERTY = "sonrisa.documents.simulated-delivery-echo";

	private final boolean enabled;

	SimulatedDelivery(@Value("${" + PROPERTY + ":false}") boolean enabled, Environment environment) {
		if (enabled && !environment.acceptsProfiles(Profiles.of("test"))) {
			throw new IllegalStateException(PROPERTY + " is only allowed with the 'test' profile");
		}
		this.enabled = enabled;
	}

	boolean enabled() {
		return enabled;
	}
}
