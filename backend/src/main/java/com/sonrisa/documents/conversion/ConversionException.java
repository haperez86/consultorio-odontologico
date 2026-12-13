package com.sonrisa.documents.conversion;

/** A conversion that did not produce a trustworthy PDF. The message never carries document content. */
public final class ConversionException extends RuntimeException {

	private static final long serialVersionUID = 1L;

	public enum Reason {
		/** The input is not an acceptable DOCX. */
		INVALID_INPUT,
		/** LibreOffice is not installed or not executable. */
		ENGINE_UNAVAILABLE,
		/** The conversion exceeded the time limit; the process tree was terminated. */
		TIMEOUT,
		/** All conversion slots stayed busy longer than the queue wait. */
		BUSY,
		/** LibreOffice failed or produced nothing. */
		ENGINE_FAILED,
		/** A file was produced but it is not a usable PDF. */
		OUTPUT_INVALID,
		/** The PDF does not contain the text of the DOCX (silent success of a broken conversion). */
		OUTPUT_MISMATCH
	}

	private final Reason reason;

	public ConversionException(Reason reason, String message) {
		super(message);
		this.reason = reason;
	}

	public ConversionException(Reason reason, String message, Throwable cause) {
		super(message, cause);
		this.reason = reason;
	}

	public Reason reason() {
		return reason;
	}
}
