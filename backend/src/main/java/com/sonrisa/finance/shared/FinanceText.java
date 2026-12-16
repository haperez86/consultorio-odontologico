package com.sonrisa.finance.shared;

/** Validation of the free text of the finance requests (reasons, descriptions, names): no control characters, bounded. */
public final class FinanceText {

	private FinanceText() {
	}

	/** The stripped text, or null when blank; 422 when it has control characters or exceeds {@code max}. */
	public static String optional(String raw, int max, String field) {
		if (raw == null || raw.isBlank()) {
			return null;
		}
		String text = raw.strip().replaceAll("\\s+", " ");
		for (int i = 0; i < text.length(); i++) {
			if (Character.isISOControl(text.charAt(i))) {
				throw FinanceException.invalid(field + " contiene caracteres no permitidos.");
			}
		}
		if (text.length() > max) {
			throw FinanceException.invalid(field + " admite hasta " + max + " caracteres.");
		}
		return text;
	}

	public static String required(String raw, int max, String field) {
		String text = optional(raw, max, field);
		if (text == null) {
			throw FinanceException.invalid(field + " es obligatorio.");
		}
		return text;
	}
}
