package com.sonrisa.messaging.port;

import com.sonrisa.messaging.domain.ProviderKind;

/**
 * Port to a message provider. Implementations must be idempotent per {@link OutboundRequest#idempotencyKey()} and must
 * never log the recipient number or the message text.
 */
public interface MessagingProvider {

	ProviderKind kind();

	/** False when the provider cannot send yet (for example Meta credentials are missing). The dispatcher then blocks without consuming attempts. */
	boolean ready();

	/** Short reason shown when {@link #ready()} is false. */
	String notReadyReason();

	/** Whether the number may receive a message from this provider (a real provider restricts it to test numbers until the clinic opens it). */
	default boolean recipientAllowed(String toE164) {
		return true;
	}

	SendResult send(OutboundRequest request);
}
