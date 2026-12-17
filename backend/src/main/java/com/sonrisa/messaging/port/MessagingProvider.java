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

	SendResult send(OutboundRequest request);
}
