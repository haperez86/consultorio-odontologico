package com.sonrisa.messaging.application;

import java.util.Locale;
import java.util.Optional;

/** Maps the template status words of Meta to the internal approval status. Unknown words are ignored (never guessed). */
final class MetaTemplateStatus {

	private MetaTemplateStatus() {
	}

	static Optional<String> map(String meta) {
		if (meta == null) {
			return Optional.empty();
		}
		return switch (meta.toUpperCase(Locale.ROOT)) {
			case "APPROVED", "REINSTATED" -> Optional.of("APPROVED");
			case "PENDING", "IN_APPEAL" -> Optional.of("PENDING");
			case "REJECTED" -> Optional.of("REJECTED");
			case "PAUSED" -> Optional.of("PAUSED");
			case "DISABLED", "PENDING_DELETION", "DELETED" -> Optional.of("DISABLED");
			default -> Optional.empty();
		};
	}
}
