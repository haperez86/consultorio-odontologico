package com.sonrisa.documents.overlay;

import com.sonrisa.documents.overlay.FieldMapConfig.OptionSpec;
import com.sonrisa.documents.overlay.FieldMapConfig.SelectionSpec;

/** The printed glyph (the "■" of the original format) of one option; coordinates in points from the top-left of the page. */
public record SelectionPlacement(SelectionSpec group, OptionSpec option, int page, float x0, float x1, float top, float bottom) {

	public String key() {
		return group.key() + "." + option.code();
	}
}
