package com.sonrisa.messaging.domain;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Meta writes the same language two ways: the send API and the template list use {@code es_CO}, while the webhook examples use
 * {@code es-CO} (and sometimes a bare {@code es}). {@link #candidates} lists the stored forms to try, most specific first.
 */
public final class TemplateLanguage {

	private TemplateLanguage() {
	}

	public static List<String> candidates(String raw) {
		if (raw == null || raw.isBlank()) {
			return List.of();
		}
		String[] parts = raw.trim().replace('-', '_').split("_", 2);
		String language = parts[0].toLowerCase(Locale.ROOT);
		Set<String> out = new LinkedHashSet<>();
		if (parts.length == 2 && !parts[1].isBlank()) {
			out.add(language + "_" + parts[1].toUpperCase(Locale.ROOT));
		}
		out.add(language);
		return List.copyOf(out);
	}
}
