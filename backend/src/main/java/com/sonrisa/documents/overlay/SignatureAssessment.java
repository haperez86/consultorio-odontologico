package com.sonrisa.documents.overlay;

import com.sonrisa.documents.overlay.FieldMapConfig.SignatureSpec;
import java.util.List;

/**
 * What the geometry of the rendered page says about one signature area, without throwing. {@code status}: COMPATIBLE
 * (empty and at least the legible minimum), INSUFFICIENT (smaller than the minimum), OCCUPIED (printed text inside it),
 * MANUAL_REVIEW (the area could not be located or measured reliably: no size is invented). {@code occupiedBy} names what
 * sits in an occupied area: DATE (a date blank), IDENTIFIER (Nombre / Documento / Registro), TEXT (anything else).
 */
public record SignatureAssessment(SignatureSpec spec, String status, Float widthPt, Float heightPt, String reason,
		List<String> occupiedBy) {

	public SignatureAssessment {
		occupiedBy = List.copyOf(occupiedBy);
	}

	public boolean compatible() {
		return status.equals("COMPATIBLE");
	}
}
