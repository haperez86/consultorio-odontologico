package com.sonrisa.clinical.orthodontics.domain;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;

/**
 * The five orthodontic data the consent of orthodontics requires. Keys are identical in the database, the API, the V18 field
 * map and the document snapshot. Which of them admit "No aplica" or a generalized scope is a technical specification that is
 * still pending clinical ratification (DP-04 Q2).
 */
public enum OrthodonticField {

	ORTHODONTIC_DIAGNOSIS("orthodontic_diagnosis", "Diagnóstico ortodóncico", false, false),
	SKELETAL_CLASS("skeletal_class", "Clase esqueletal", true, false),
	MOLAR_CLASS("molar_class", "Clase molar", true, false),
	INVOLVED_TEETH("involved_teeth", "Dientes comprometidos", false, true),
	ESTIMATED_TREATMENT_TIME("estimated_treatment_time", "Tiempo estimado de tratamiento", false, false);

	private final String key;
	private final String label;
	private final boolean allowsNotApplicable;
	private final boolean allowsScope;

	OrthodonticField(String key, String label, boolean allowsNotApplicable, boolean allowsScope) {
		this.key = key;
		this.label = label;
		this.allowsNotApplicable = allowsNotApplicable;
		this.allowsScope = allowsScope;
	}

	public String key() {
		return key;
	}

	public String label() {
		return label;
	}

	public boolean allowsNotApplicable() {
		return allowsNotApplicable;
	}

	public boolean allowsScope() {
		return allowsScope;
	}

	public boolean isClass() {
		return this == SKELETAL_CLASS || this == MOLAR_CLASS;
	}

	public static Optional<OrthodonticField> of(String key) {
		return Arrays.stream(values()).filter(f -> f.key.equals(key)).findFirst();
	}

	public static List<String> keys() {
		return Arrays.stream(values()).map(OrthodonticField::key).toList();
	}
}
