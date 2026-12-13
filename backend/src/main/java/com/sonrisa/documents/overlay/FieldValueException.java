package com.sonrisa.documents.overlay;

import java.util.List;

/** The values cannot be written: required ones are missing, or one does not fit / cannot be drawn. Lists labels, never values. */
public final class FieldValueException extends RuntimeException {

	private static final long serialVersionUID = 1L;

	public enum Kind {
		MISSING_REQUIRED, DOES_NOT_FIT, UNSUPPORTED_CHARACTER, UNKNOWN_KEY
	}

	private final Kind kind;
	private final List<String> fields;

	public FieldValueException(Kind kind, List<String> fields) {
		super(kind + ": " + String.join(", ", fields));
		this.kind = kind;
		this.fields = List.copyOf(fields);
	}

	public Kind kind() {
		return kind;
	}

	/** Labels of the affected fields, so the dentist knows what to complete or shorten. */
	public List<String> fields() {
		return fields;
	}
}
