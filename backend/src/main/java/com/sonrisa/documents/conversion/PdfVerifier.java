package com.sonrisa.documents.conversion;

import java.io.IOException;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

import org.openpdf.text.pdf.PdfReader;
import org.openpdf.text.pdf.parser.PdfTextExtractor;

import com.sonrisa.documents.conversion.ConversionException.Reason;

/** Checks that a converted file is really a PDF and really carries the DOCX text. */
final class PdfVerifier {

	private static final Pattern WORD = Pattern.compile("[\\p{L}\\p{N}]{4,}");
	static final double MIN_COVERAGE = 0.85;

	private PdfVerifier() {
	}

	record Verified(int pages, double coverage) {
	}

	static Verified verify(byte[] pdf, String docxText) {
		if (pdf == null || pdf.length < 200 || pdf[0] != '%' || pdf[1] != 'P' || pdf[2] != 'D' || pdf[3] != 'F') {
			throw new ConversionException(Reason.OUTPUT_INVALID, "The converter output is not a PDF.");
		}
		try {
			PdfReader reader = new PdfReader(pdf);
			try {
				int pages = reader.getNumberOfPages();
				if (pages < 1) {
					throw new ConversionException(Reason.OUTPUT_INVALID, "The converted PDF has no pages.");
				}
				PdfTextExtractor extractor = new PdfTextExtractor(reader);
				StringBuilder text = new StringBuilder();
				for (int p = 1; p <= pages; p++) {
					text.append(extractor.getTextFromPage(p)).append(' ');
				}
				Set<String> expected = words(docxText);
				Set<String> found = words(text.toString());
				if (expected.isEmpty()) {
					throw new ConversionException(Reason.OUTPUT_MISMATCH, "The document has no text to verify.");
				}
				long hit = expected.stream().filter(found::contains).count();
				double coverage = (double) hit / expected.size();
				if (coverage < MIN_COVERAGE) {
					throw new ConversionException(Reason.OUTPUT_MISMATCH,
							"The PDF does not contain the text of the document.");
				}
				return new Verified(pages, coverage);
			}
			finally {
				reader.close();
			}
		}
		catch (IOException | RuntimeException ex) {
			if (ex instanceof ConversionException ce) {
				throw ce;
			}
			throw new ConversionException(Reason.OUTPUT_INVALID, "The converted PDF cannot be read.", ex);
		}
	}

	private static Set<String> words(String text) {
		Set<String> out = new HashSet<>();
		var m = WORD.matcher(text.toLowerCase(Locale.ROOT));
		while (m.find()) {
			out.add(m.group());
		}
		return out;
	}
}
