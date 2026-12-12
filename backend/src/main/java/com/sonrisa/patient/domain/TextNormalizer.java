package com.sonrisa.patient.domain;

import java.text.Normalizer;
import java.util.Locale;

/** Normalization used for duplicate detection and accent-insensitive search. */
public final class TextNormalizer {

	private TextNormalizer() {
	}

	/** Lower-case, accent-free text with collapsed whitespace. */
	public static String plain(String text) {
		if (text == null) {
			return "";
		}
		String decomposed = Normalizer.normalize(text, Normalizer.Form.NFD).replaceAll("\\p{M}+", "");
		return decomposed.toLowerCase(Locale.ROOT).strip().replaceAll("\\s+", " ");
	}

	/** Upper-case document number without spaces, dots or hyphens. */
	public static String documentNumber(String number) {
		return number == null ? "" : number.toUpperCase(Locale.ROOT).replaceAll("[\\s.\\-]", "");
	}

	public static String nameKey(String firstName, String lastName) {
		return plain(firstName) + "|" + plain(lastName);
	}

	public static String searchText(String firstName, String lastName, String normalizedDocument) {
		return plain(firstName + " " + lastName) + " " + normalizedDocument.toLowerCase(Locale.ROOT);
	}
}
