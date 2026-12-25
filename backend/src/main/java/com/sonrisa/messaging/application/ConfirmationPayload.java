package com.sonrisa.messaging.application;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.sonrisa.agenda.domain.ConfirmationStatus;

/**
 * The payloads of the two quick-reply buttons: {@code CONFIRM:<token>} and {@code REJECT:<token>}. Meta returns the payload
 * of the tapped button in {@code messages[].button.payload} (limit 512 characters; the token is 43). The token is opaque
 * and random: it identifies the request, and the rest of the checks (message context, sender phone, appointment state) still apply.
 */
final class ConfirmationPayload {

	static final String CONFIRM = "CONFIRM";
	static final String REJECT = "REJECT";
	/** The labels approved with the template; the webhook returns the one the patient read in {@code button.text}. */
	private static final Map<ConfirmationStatus, String> LABELS = Map.of(ConfirmationStatus.CONFIRMADA, "Confirmar cita",
			ConfirmationStatus.RECHAZADA, "Rechazar cita");
	/** Order of the buttons in the template: index 0 confirms, index 1 rejects. */
	private static final Pattern PAYLOAD = Pattern.compile("^(CONFIRM|REJECT):([A-Za-z0-9_-]{20,64})$");

	record Parsed(ConfirmationStatus answer, String token) {
	}

	private ConfirmationPayload() {
	}

	static List<String> buttons(String token) {
		return List.of(CONFIRM + ":" + token, REJECT + ":" + token);
	}

	/**
	 * Whether the button the patient read says what its payload means. The payloads are attached by position, so a template
	 * approved with the buttons in another order (or other texts) would record a refusal as a confirmation.
	 */
	static boolean labelMatches(ConfirmationStatus answer, String label) {
		return label != null && LABELS.get(answer).equalsIgnoreCase(label.strip());
	}

	/** Empty when the payload is not one of ours (another template, free text): it is simply not a confirmation answer. */
	static Optional<Parsed> parse(String payload) {
		if (payload == null) {
			return Optional.empty();
		}
		Matcher m = PAYLOAD.matcher(payload.trim());
		if (!m.matches()) {
			return Optional.empty();
		}
		return Optional.of(new Parsed(CONFIRM.equals(m.group(1)) ? ConfirmationStatus.CONFIRMADA : ConfirmationStatus.RECHAZADA,
				m.group(2)));
	}
}
