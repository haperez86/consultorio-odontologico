package com.sonrisa.storage.domain;

import java.util.List;
import java.util.Optional;

/** File types accepted by the storage, recognised by their real leading bytes (never by name or header). */
public enum AllowedType {
	PDF("application/pdf", List.of("pdf")),
	PNG("image/png", List.of("png")),
	JPEG("image/jpeg", List.of("jpg", "jpeg")),
	/** Only accepted for template originals (see FileService); the document importer validates the package. */
	DOCX("application/vnd.openxmlformats-officedocument.wordprocessingml.document", List.of("docx"));

	/** Enough leading bytes to recognise every allowed signature. */
	public static final int SIGNATURE_LENGTH = 8;

	private static final byte[] PDF_MAGIC = { '%', 'P', 'D', 'F', '-' };
	private static final byte[] PNG_MAGIC = { (byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A };
	private static final byte[] JPEG_MAGIC = { (byte) 0xFF, (byte) 0xD8, (byte) 0xFF };
	private static final byte[] ZIP_MAGIC = { 'P', 'K', 0x03, 0x04 };

	private final String contentType;
	private final List<String> extensions;

	AllowedType(String contentType, List<String> extensions) {
		this.contentType = contentType;
		this.extensions = extensions;
	}

	public String contentType() {
		return contentType;
	}

	public boolean acceptsExtension(String extension) {
		return extensions.contains(extension);
	}

	public static Optional<AllowedType> detect(byte[] header) {
		if (startsWith(header, PDF_MAGIC)) {
			return Optional.of(PDF);
		}
		if (startsWith(header, PNG_MAGIC)) {
			return Optional.of(PNG);
		}
		if (startsWith(header, JPEG_MAGIC)) {
			return Optional.of(JPEG);
		}
		return Optional.empty();
	}

	/** ZIP-based packages are never recognised by {@link #detect}; only a caller that expects one asks for it. */
	public static Optional<AllowedType> detectPackage(byte[] header) {
		return startsWith(header, ZIP_MAGIC) ? Optional.of(DOCX) : Optional.empty();
	}

	private static boolean startsWith(byte[] data, byte[] prefix) {
		if (data.length < prefix.length) {
			return false;
		}
		for (int i = 0; i < prefix.length; i++) {
			if (data[i] != prefix[i]) {
				return false;
			}
		}
		return true;
	}
}
