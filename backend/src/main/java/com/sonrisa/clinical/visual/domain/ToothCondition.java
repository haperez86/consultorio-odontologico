package com.sonrisa.clinical.visual.domain;

/** A condition of the (proposed) odontogram catalog. */
public record ToothCondition(String code, String name, String appliesTo, String category, boolean validated) {

	public boolean allowsWholeTooth() {
		return !"SURFACE".equals(appliesTo);
	}

	public boolean allowsSurface() {
		return !"TOOTH".equals(appliesTo);
	}
}
