package com.sonrisa.documents.conversion;

import java.time.Duration;

/**
 * A verified conversion result.
 *
 * @param pdf the PDF bytes
 * @param pdfSha256 hash of {@code pdf}
 * @param docxSha256 hash of the DOCX that was converted
 * @param pages page count of the PDF
 * @param textCoverage share (0..1) of the DOCX words found in the PDF text
 * @param elapsed wall time of the external conversion
 */
public record ConvertedPdf(byte[] pdf, String pdfSha256, String docxSha256, int pages, double textCoverage,
		Duration elapsed) {
}
