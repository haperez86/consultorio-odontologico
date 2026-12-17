package com.sonrisa.messaging.port;

import java.util.Map;

/**
 * What a provider needs to send one templated message. {@code idempotencyKey} is stable across retries of the same
 * message, so a provider that honours it never produces two messages. {@code toPhone} is E.164 and must not be logged.
 */
public record OutboundRequest(String idempotencyKey, String templateName, String language, Map<String, String> variables,
		String toPhone, String renderedText) {
}
