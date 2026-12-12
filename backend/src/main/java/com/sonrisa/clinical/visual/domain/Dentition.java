package com.sonrisa.clinical.visual.domain;

import java.util.ArrayList;
import java.util.List;

/** FDI tooth numbering (RF-025, proposed nomenclature pending validation by the responsible dentist). */
public enum Dentition {

	ADULT(List.of(1, 2, 3, 4), 8),
	TEMPORARY(List.of(5, 6, 7, 8), 5);

	/** Tooth surfaces: mesial, distal, vestibular, lingual/palatal, occlusal/incisal. */
	public static final List<String> SURFACES = List.of("M", "D", "V", "L", "O");

	private final List<Integer> codes;

	Dentition(List<Integer> quadrants, int perQuadrant) {
		List<Integer> all = new ArrayList<>();
		for (int quadrant : quadrants) {
			for (int tooth = 1; tooth <= perQuadrant; tooth++) {
				all.add(quadrant * 10 + tooth);
			}
		}
		this.codes = List.copyOf(all);
	}

	/** Every tooth code of this dentition in quadrant order. */
	public List<Integer> codes() {
		return codes;
	}

	public static boolean isValidTooth(int code) {
		return ADULT.codes.contains(code) || TEMPORARY.codes.contains(code);
	}

	/** Case-insensitive; {@code null} when the value is not a dentition. */
	public static Dentition parse(String value) {
		if (value == null) {
			return ADULT;
		}
		for (Dentition d : values()) {
			if (d.name().equalsIgnoreCase(value.strip())) {
				return d;
			}
		}
		return null;
	}
}
