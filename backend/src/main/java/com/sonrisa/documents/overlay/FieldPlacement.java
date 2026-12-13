package com.sonrisa.documents.overlay;

import com.sonrisa.documents.overlay.FieldMapConfig.FieldSpec;

/**
 * Where a value goes. {@code lineY} is the y (from the top) of the rule or baseline the value sits on.
 *
 * @param extended the drawn rule was shorter than a usable blank and the value may run past its end (up to free space);
 * it is reported so the clinic can decide whether to lengthen the rule in the template
 * @param kind LINE (a drawn rule to the right of the label), LINE_BELOW (a rule right under the label), UNDERSCORES (a run of "_" characters) or FREE (no rule found: needs review)
 */
public record FieldPlacement(FieldSpec spec, int page, float x0, float x1, float lineY, Kind kind, boolean extended,
		float[][] slots) {

	public FieldPlacement(FieldSpec spec, int page, float x0, float x1, float lineY, Kind kind, boolean extended) {
		this(spec, page, x0, x1, lineY, kind, extended, null);
	}

	public FieldPlacement(FieldSpec spec, int page, float x0, float x1, float lineY, Kind kind) {
		this(spec, page, x0, x1, lineY, kind, false, null);
	}

	public enum Kind {
		LINE, LINE_BELOW, UNDERSCORES, FREE,
		/** A printed "dd / mm / yyyy" pattern: day, month and year go in the three gaps between the slashes ({@code slots}). */
		SLASH_DATE
	}

	public String key() {
		return spec.key();
	}
}
