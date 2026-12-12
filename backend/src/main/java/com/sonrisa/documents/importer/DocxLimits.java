package com.sonrisa.documents.importer;

/** Hard limits applied while reading an untrusted DOCX. Byte limits count bytes actually inflated. */
public record DocxLimits(long maxInputBytes, int maxEntries, long maxEntryBytes, long maxTotalBytes,
		int maxCompressionRatio, int maxBlocks, int maxImages, long maxImageBytes) {

	private static final long MIB = 1024L * 1024L;

	public DocxLimits {
		if (maxInputBytes <= 0 || maxEntries <= 0 || maxEntryBytes <= 0 || maxTotalBytes <= 0
				|| maxCompressionRatio <= 0 || maxBlocks <= 0 || maxImages < 0 || maxImageBytes <= 0) {
			throw new IllegalArgumentException("DOCX limits must be positive");
		}
	}

	public static DocxLimits defaults() {
		return new DocxLimits(10 * MIB, 200, 20 * MIB, 50 * MIB, 100, 20_000, 20, 5 * MIB);
	}
}
