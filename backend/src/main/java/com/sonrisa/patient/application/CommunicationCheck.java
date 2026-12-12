package com.sonrisa.patient.application;

/**
 * Whether a message may be sent to a patient through a channel. {@code reason} is {@code null} when allowed;
 * otherwise one of {@code NO_OPT_IN}, {@code NO_PHONE}, {@code CONSENT_WITHDRAWN}, {@code INACTIVE}.
 */
public record CommunicationCheck(boolean allowed, String reason) {

	public static CommunicationCheck ok() {
		return new CommunicationCheck(true, null);
	}

	public static CommunicationCheck blocked(String reason) {
		return new CommunicationCheck(false, reason);
	}
}
