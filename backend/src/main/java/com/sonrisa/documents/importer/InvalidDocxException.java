package com.sonrisa.documents.importer;

/**
 * The uploaded file is not an acceptable DOCX. The message is generic on purpose: it never carries text, names or
 * any other content taken from the file.
 */
public final class InvalidDocxException extends RuntimeException {

	private static final long serialVersionUID = 1L;

	public enum Reason {
		NOT_A_DOCX, TOO_LARGE, TOO_MANY_ENTRIES, ENTRY_TOO_LARGE, COMPRESSION_RATIO, UNSAFE_PATH, ENCRYPTED,
		MACROS_OR_EMBEDDED_OBJECTS, MISSING_DOCUMENT_PART, MALFORMED_XML, FORBIDDEN_XML_CONSTRUCT, TOO_MANY_BLOCKS,
		UNSUPPORTED_IMAGE
	}

	private final Reason reason;

	public InvalidDocxException(Reason reason) {
		super("The file is not a valid or supported DOCX: " + reason);
		this.reason = reason;
	}

	public Reason getReason() {
		return reason;
	}

	public Reason reason() {
		return reason;
	}
}
