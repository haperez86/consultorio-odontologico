package com.sonrisa.messaging.domain;

/**
 * Lifecycle of an outbox message. A retryable failure goes back to PENDING (with a later {@code next_attempt_at});
 * FAILED is a permanent failure and DEAD means the attempts were exhausted.
 */
public enum MessageStatus {
	PENDING, SENDING, SENT, DELIVERED, READ, FAILED, BLOCKED, CANCELLED, DEAD;

	public boolean retryableByHand() {
		return this == FAILED || this == DEAD;
	}
}
