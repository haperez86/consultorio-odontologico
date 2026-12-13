package com.sonrisa.documents.overlay;

import com.sonrisa.documents.overlay.FieldMapConfig.SignatureSpec;

/**
 * The rectangle of a page where one participant's signature goes (origin top-left, points). It never overlaps text: it is
 * the free band to the right of the label, bounded above and below by the rules of the signature table.
 */
public record SignatureArea(SignatureSpec spec, int page, float x0, float x1, float top, float bottom) {

	/** Smallest area in which a signature is still legible; smaller ones are refused and reported to the clinic. */
	public static final float MIN_WIDTH = 60f;
	public static final float MIN_HEIGHT = 24f;

	public float width() {
		return x1 - x0;
	}

	public float height() {
		return bottom - top;
	}

	public String key() {
		return spec.key();
	}
}
