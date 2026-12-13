package com.sonrisa.documents.overlay;

/** A configured field could not be placed unambiguously on the page (never guessed). */
public final class FieldLocationException extends RuntimeException {

	private static final long serialVersionUID = 1L;

	private final String key;

	public FieldLocationException(String key, String message) {
		super("Field " + key + ": " + message);
		this.key = key;
	}

	public String key() {
		return key;
	}
}
