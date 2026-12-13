package com.sonrisa.documents.importer;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Cheap structural check of an untrusted DOCX before it is handed to an external converter: it must be a real OPC
 * package within the archive limits, with a main document part that carries visible text. Nothing is interpreted.
 */
public final class DocxPackageValidator {

	private static final Pattern TEXT_RUN = Pattern.compile("<w:t(?:\\s[^>]*)?>([^<]*)</w:t>");

	private DocxPackageValidator() {
	}

	/**
	 * @param sha256 hash of the exact bytes received
	 * @param visibleText text of the {@code w:t} runs of the main part, used to verify the converted output
	 */
	public record Inspection(String sha256, String visibleText) {
	}

	/** @throws InvalidDocxException when the bytes are not an acceptable DOCX (empty, text, truncated, unsafe...). */
	public static Inspection inspect(byte[] docx, DocxLimits limits) {
		Map<String, byte[]> parts = DocxPackageReader.read(docx, limits);
		String xml = new String(parts.get("word/document.xml"), StandardCharsets.UTF_8);
		StringBuilder text = new StringBuilder();
		Matcher m = TEXT_RUN.matcher(xml);
		while (m.find()) {
			text.append(unescape(m.group(1))).append(' ');
		}
		if (text.toString().isBlank()) {
			// A format with no visible text is never a clinic document; converting it would give a blank "valid" PDF.
			throw new InvalidDocxException(InvalidDocxException.Reason.MALFORMED_XML);
		}
		return new Inspection(sha256(docx), text.toString());
	}

	public static String sha256(byte[] bytes) {
		try {
			return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
		}
		catch (NoSuchAlgorithmException ex) {
			throw new IllegalStateException(ex);
		}
	}

	private static String unescape(String s) {
		return s.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'")
				.replace("&amp;", "&");
	}
}
