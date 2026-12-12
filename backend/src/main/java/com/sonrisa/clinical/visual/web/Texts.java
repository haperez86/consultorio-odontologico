package com.sonrisa.clinical.visual.web;

/** Small helpers for request text. */
final class Texts {

	/** Allows blanks in optional long text fields without storing whitespace. */
	static final String NOT_BLANK_MULTILINE = "(?s).*\\S.*";

	private Texts() {
	}

	static String blankToNull(String value) {
		if (value == null || value.isBlank()) {
			return null;
		}
		return value.strip();
	}
}
