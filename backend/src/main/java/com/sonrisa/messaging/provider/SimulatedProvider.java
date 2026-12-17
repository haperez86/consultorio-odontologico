package com.sonrisa.messaging.provider;

import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

import org.springframework.stereotype.Component;

import com.sonrisa.messaging.domain.MessagingSettings.SimulationOutcome;
import com.sonrisa.messaging.domain.ProviderKind;
import com.sonrisa.messaging.persistence.MessagingRepository;
import com.sonrisa.messaging.port.MessagingProvider;
import com.sonrisa.messaging.port.OutboundRequest;
import com.sonrisa.messaging.port.SendResult;

/**
 * SIMULATION. Sends nothing anywhere: it only answers according to the configured outcome so the rest of the pipeline
 * (states, retries, history) can be exercised. Provider ids are DEMO ids derived from the idempotency key, so asking twice
 * for the same message yields the same id (idempotent) and never a second message.
 */
@Component
public class SimulatedProvider implements MessagingProvider {

	public static final String ID_PREFIX = "DEMO-";

	private final MessagingRepository repository;

	SimulatedProvider(MessagingRepository repository) {
		this.repository = repository;
	}

	@Override
	public ProviderKind kind() {
		return ProviderKind.SIMULATED;
	}

	@Override
	public boolean ready() {
		return true;
	}

	@Override
	public String notReadyReason() {
		return null;
	}

	@Override
	public SendResult send(OutboundRequest request) {
		SimulationOutcome outcome = repository.settings().simulationOutcome();
		return switch (outcome) {
			case DELIVER -> SendResult.delivered(demoId(request.idempotencyKey()));
			case FAIL_TRANSIENT -> SendResult.failure("SIM_TRANSIENT", "Falla transitoria simulada.", true);
			case FAIL_PERMANENT -> SendResult.failure("SIM_PERMANENT", "Falla permanente simulada.", false);
		};
	}

	static String demoId(String idempotencyKey) {
		try {
			byte[] digest = MessageDigest.getInstance("SHA-256").digest(idempotencyKey.getBytes(StandardCharsets.UTF_8));
			return ID_PREFIX + HexFormat.of().formatHex(digest, 0, 8);
		}
		catch (NoSuchAlgorithmException ex) {
			throw new IllegalStateException(ex);
		}
	}
}
