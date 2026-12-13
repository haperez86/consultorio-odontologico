package com.sonrisa.documents.overlay;

import java.util.List;
import java.util.Set;

/**
 * Reviewable description of where the fields of one clinic format are. A field is identified by its context (section,
 * column, occurrence, label), never by its label alone: the same label ("Nombre:") appears for the patient, the dentist
 * and the witness.
 *
 * @param sections section headings in reading order; a field with {@code section} is searched between that heading and the next one
 * @param columns column headers of a signature-like table, left to right
 */
public record FieldMapConfig(List<String> sections, List<String> columns, List<FieldSpec> fields,
		List<SignatureSpec> signatures) {

	public enum Participant {
		PATIENT, LEGAL_REPRESENTATIVE, PROFESSIONAL, WITNESS
	}

	public enum Source {
		PATIENT, PROFESSIONAL, CLINICAL_RECORD, MANUAL
	}

	/**
	 * @param key unique, contextual key (for example {@code patient.name}, {@code witness.document})
	 * @param label visible label that precedes the blank (matched ignoring case and accents)
	 * @param section heading that delimits the search, or null for the whole document
	 * @param column header of the column, or null when the field is not in a column table
	 * @param occurrence which match of the label inside that context (1-based)
	 */
	public record FieldSpec(String key, String label, String section, String column, Integer occurrence,
			Participant participant, Source source, boolean required) {

		public int occurrenceOrOne() {
			return occurrence == null || occurrence < 1 ? 1 : occurrence;
		}
	}

	/**
	 * A signature area, found from its label (for example "Firma:") inside a section and column. The area is the free space
	 * to the right of the label, between the rule above it and the rule below it.
	 *
	 * @param participant who signs there: PATIENT (the patient, or the legal representative when the patient is a minor),
	 * PROFESSIONAL or WITNESS
	 */
	public record SignatureSpec(String key, String label, String section, String column, Integer occurrence, Participant participant) {

		public int occurrenceOrOne() {
			return occurrence == null || occurrence < 1 ? 1 : occurrence;
		}
	}

	public FieldMapConfig(List<String> sections, List<String> columns, List<FieldSpec> fields) {
		this(sections, columns, fields, List.of());
	}

	public FieldMapConfig {
		sections = sections == null ? List.of() : List.copyOf(sections);
		columns = columns == null ? List.of() : List.copyOf(columns);
		fields = fields == null ? List.of() : List.copyOf(fields);
		signatures = signatures == null ? List.of() : List.copyOf(signatures);
		Set<String> keys = new java.util.HashSet<>();
		for (SignatureSpec sg : signatures) {
			if (sg.key() == null || sg.key().isBlank() || sg.label() == null || sg.label().isBlank() || sg.participant() == null) {
				throw new IllegalArgumentException("Every signature area needs key, label and participant.");
			}
			if (!keys.add(sg.key())) {
				throw new IllegalArgumentException("Duplicate signature key: " + sg.key());
			}
		}
		for (FieldSpec f : fields) {
			if (f.key() == null || f.key().isBlank() || f.label() == null || f.label().isBlank()
					|| f.participant() == null || f.source() == null) {
				throw new IllegalArgumentException("Every field needs key, label, participant and source.");
			}
			if (!keys.add(f.key())) {
				throw new IllegalArgumentException("Duplicate field key: " + f.key());
			}
		}
	}

	/** Fields of a configured key, for lookups that must not guess. */
	public java.util.Optional<FieldSpec> field(String key) {
		return fields.stream().filter(f -> f.key().equals(key)).findFirst();
	}
}
