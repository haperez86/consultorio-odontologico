package com.sonrisa.documents.importer;

import com.sonrisa.documents.importer.InvalidDocxException.Reason;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipException;
import java.util.zip.ZipInputStream;

/** Reads the OPC package in memory, enforcing every archive limit and rejecting dangerous parts. */
final class DocxPackageReader {

	private static final Pattern DRIVE_LETTER = Pattern.compile("^[A-Za-z]:.*");
	private static final long RATIO_MIN_BYTES = 4096;
	private static final int MAX_NAME_LENGTH = 260;

	private DocxPackageReader() {
	}

	static Map<String, byte[]> read(byte[] docx, DocxLimits limits) {
		if (docx == null || docx.length == 0) {
			throw new InvalidDocxException(Reason.NOT_A_DOCX);
		}
		if (docx.length > limits.maxInputBytes()) {
			throw new InvalidDocxException(Reason.TOO_LARGE);
		}
		if (isOleCompoundFile(docx)) {
			// Password-protected Office files are stored as an OLE compound file, not as a ZIP.
			throw new InvalidDocxException(Reason.ENCRYPTED);
		}
		if (docx.length < 4 || docx[0] != 'P' || docx[1] != 'K') {
			throw new InvalidDocxException(Reason.NOT_A_DOCX);
		}
		Map<String, byte[]> parts = new LinkedHashMap<>();
		Set<String> seen = new HashSet<>();
		long total = 0;
		int count = 0;
		try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(docx))) {
			ZipEntry entry;
			byte[] buffer = new byte[8192];
			while ((entry = zip.getNextEntry()) != null) {
				if (++count > limits.maxEntries()) {
					throw new InvalidDocxException(Reason.TOO_MANY_ENTRIES);
				}
				String name = entry.getName();
				checkName(name);
				if (!seen.add(name)) {
					throw new InvalidDocxException(Reason.UNSAFE_PATH);
				}
				boolean keep = !entry.isDirectory() && shouldKeep(name);
				ByteArrayOutputStream sink = keep ? new ByteArrayOutputStream() : null;
				long inflated = 0;
				int read;
				while ((read = zip.read(buffer)) != -1) {
					inflated += read;
					total += read;
					if (inflated > limits.maxEntryBytes() || total > limits.maxTotalBytes()) {
						throw new InvalidDocxException(Reason.ENTRY_TOO_LARGE);
					}
					if (sink != null) {
						sink.write(buffer, 0, read);
					}
				}
				long compressed = entry.getCompressedSize();
				if (inflated > RATIO_MIN_BYTES && compressed > 0
						&& inflated / compressed > limits.maxCompressionRatio()) {
					throw new InvalidDocxException(Reason.COMPRESSION_RATIO);
				}
				if (sink != null) {
					parts.put(name, sink.toByteArray());
				}
			}
		} catch (ZipException e) {
			String message = e.getMessage();
			if (message != null && message.toLowerCase(Locale.ROOT).contains("encrypted")) {
				throw new InvalidDocxException(Reason.ENCRYPTED);
			}
			throw new InvalidDocxException(Reason.NOT_A_DOCX);
		} catch (IOException e) {
			throw new InvalidDocxException(Reason.NOT_A_DOCX);
		}
		if (count == 0 || !parts.containsKey("[Content_Types].xml")) {
			throw new InvalidDocxException(Reason.NOT_A_DOCX);
		}
		if (!parts.containsKey("word/document.xml")) {
			throw new InvalidDocxException(Reason.MISSING_DOCUMENT_PART);
		}
		if (new String(parts.get("[Content_Types].xml"), java.nio.charset.StandardCharsets.ISO_8859_1)
				.contains("macroEnabled")) {
			throw new InvalidDocxException(Reason.MACROS_OR_EMBEDDED_OBJECTS);
		}
		return parts;
	}

	private static boolean isOleCompoundFile(byte[] b) {
		return b.length >= 8 && (b[0] & 0xFF) == 0xD0 && (b[1] & 0xFF) == 0xCF && (b[2] & 0xFF) == 0x11
				&& (b[3] & 0xFF) == 0xE0;
	}

	private static void checkName(String name) {
		if (name == null || name.isEmpty() || name.length() > MAX_NAME_LENGTH || name.indexOf('\0') >= 0
				|| name.contains("..") || name.startsWith("/") || name.startsWith("\\")
				|| DRIVE_LETTER.matcher(name).matches()) {
			throw new InvalidDocxException(Reason.UNSAFE_PATH);
		}
		String lower = name.toLowerCase(Locale.ROOT);
		if (lower.equals("word/vbaproject.bin") || lower.equals("word/vbadata.xml")
				|| lower.startsWith("word/embeddings/") || lower.endsWith(".bin") || lower.contains("activex")) {
			throw new InvalidDocxException(Reason.MACROS_OR_EMBEDDED_OBJECTS);
		}
	}

	private static boolean shouldKeep(String name) {
		return name.equals("[Content_Types].xml") || name.equals("word/document.xml")
				|| name.equals("word/styles.xml") || name.equals("word/numbering.xml")
				|| (name.startsWith("word/_rels/") && name.endsWith(".rels"))
				|| ((name.startsWith("word/header") || name.startsWith("word/footer")) && name.endsWith(".xml"))
				|| name.startsWith("word/media/");
	}
}
