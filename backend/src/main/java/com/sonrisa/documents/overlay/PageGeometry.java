package com.sonrisa.documents.overlay;

import java.util.List;
import java.util.Locale;
import java.text.Normalizer;

/**
 * Text and horizontal rules of one PDF page. Coordinates are in PDF points with the origin at the TOP-LEFT corner
 * (y grows downwards), which is how people read a page.
 */
public record PageGeometry(int page, float width, float height, List<Run> runs, List<HLine> lines) {

	/**
	 * A text run as emitted by the converter. {@code charX[i]} is the left edge of {@code text.charAt(i)}.
	 *
	 * @param baseline y of the text baseline
	 */
	public record Run(String text, float x0, float x1, float top, float baseline, float bottom, float size, float[] charX) {

		/** Left edge of the character at {@code index}, or the end of the run when {@code index == text.length()}. */
		public float xAt(int index) {
			return index >= text.length() ? x1 : charX[index];
		}
	}

	/** A horizontal rule (stroked line, or a very thin filled rectangle). */
	public record HLine(float x0, float x1, float y) {
	}

	/** Case, accent and whitespace insensitive form used to match labels and headings. */
	public static String normalize(String text) {
		String d = Normalizer.normalize(text, Normalizer.Form.NFD).replaceAll("\\p{M}+", "");
		return d.toUpperCase(Locale.ROOT).replaceAll("\\s+", " ").trim();
	}
}
