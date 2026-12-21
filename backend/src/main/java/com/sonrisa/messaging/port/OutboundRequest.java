package com.sonrisa.messaging.port;

import java.util.List;
import java.util.Map;

/**
 * What a provider needs to send one templated message. {@code idempotencyKey} is stable across retries of the same
 * message, so a provider that honours it never produces two messages. {@code toPhone} is E.164 and must not be logged.
 * {@code buttonPayloads} holds, in button order, the payload of each quick-reply button of the template (empty when the
 * template has none); it carries a secret token, so it must not be logged either.
 */
public record OutboundRequest(String idempotencyKey, String templateName, String language, Map<String, String> variables,
		String toPhone, String renderedText, List<String> buttonPayloads) {

	public OutboundRequest {
		buttonPayloads = buttonPayloads == null ? List.of() : List.copyOf(buttonPayloads);
	}

	public OutboundRequest(String idempotencyKey, String templateName, String language, Map<String, String> variables,
			String toPhone, String renderedText) {
		this(idempotencyKey, templateName, language, variables, toPhone, renderedText, List.of());
	}

	@Override
	public String toString() {
		return "OutboundRequest[template=" + templateName + ", language=" + language + "]";
	}
}
