package com.sonrisa.messaging.port;

/**
 * Outcome of one provider call. Success carries the provider message id and the furthest state known synchronously
 * (SENT or DELIVERED). Failure carries a stable error code (never PII) and whether trying again may help.
 */
public record SendResult(boolean accepted, String providerMessageId, boolean delivered, String errorCode,
		String errorDetail, boolean retryable) {

	public static SendResult sent(String providerMessageId) {
		return new SendResult(true, providerMessageId, false, null, null, false);
	}

	public static SendResult delivered(String providerMessageId) {
		return new SendResult(true, providerMessageId, true, null, null, false);
	}

	public static SendResult failure(String errorCode, String errorDetail, boolean retryable) {
		return new SendResult(false, null, false, errorCode, errorDetail, retryable);
	}
}
