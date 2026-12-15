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
		List<SignatureSpec> signatures,
		@com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_EMPTY) List<SelectionSpec> selections) {

	/**
	 * A clinical selection printed in the format: a group of options the dentist must confirm. Nothing is ever preselected.
	 * The options are located by their visible text inside the section; each one has a printed glyph (the "■" of the
	 * original) that the overlay marks when the option is confirmed.
	 *
	 * @param key unique key of the group, for example {@code arcada}; stored in the document as {@code selection.<key>}
	 * @param label what the dentist sees as the question
	 * @param section heading that delimits the search, or null for the whole document
	 * @param multiple whether several options may be confirmed at once
	 * @param suggest optional source of a suggestion shown to the dentist (never applied): {@code ARCH_OF_TOOTH}
	 * @param otherKey key of the blank (a {@link FieldSpec}) where the free text of an {@code otherText} option is printed
	 */
	public record SelectionSpec(String key, String label, String section, boolean required, boolean multiple, String suggest,
			String otherKey, List<OptionSpec> options) {

		public SelectionSpec {
			options = options == null ? List.of() : List.copyOf(options);
		}
	}

	/**
	 * @param code stable code stored in the document (for example {@code SUPERIOR})
	 * @param label the option text printed in the format, used to find it (matched ignoring case and accents)
	 * @param occurrence which match of the label inside the section (1-based)
	 * @param exclusive when confirmed, no other option of the group may be (for example "none needed")
	 * @param otherText the option asks for a free description, printed in the group's {@code otherKey} blank
	 */
	public record OptionSpec(String code, String label, Integer occurrence, boolean exclusive, boolean otherText) {

		public int occurrenceOrOne() {
			return occurrence == null || occurrence < 1 ? 1 : occurrence;
		}
	}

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
		this(sections, columns, fields, List.of(), List.of());
	}

	public FieldMapConfig(List<String> sections, List<String> columns, List<FieldSpec> fields, List<SignatureSpec> signatures) {
		this(sections, columns, fields, signatures, List.of());
	}

	public FieldMapConfig {
		sections = sections == null ? List.of() : List.copyOf(sections);
		columns = columns == null ? List.of() : List.copyOf(columns);
		fields = fields == null ? List.of() : List.copyOf(fields);
		signatures = signatures == null ? List.of() : List.copyOf(signatures);
		selections = selections == null ? List.of() : List.copyOf(selections);
		Set<String> keys = new java.util.HashSet<>();
		Set<String> groupKeys = new java.util.HashSet<>();
		for (SelectionSpec g : selections) {
			if (g.key() == null || g.key().isBlank() || g.label() == null || g.label().isBlank() || g.options().isEmpty()
					|| !groupKeys.add(g.key())) {
				throw new IllegalArgumentException("Every selection group needs a unique key, a label and options.");
			}
			Set<String> codes = new java.util.HashSet<>();
			for (OptionSpec o : g.options()) {
				if (o.code() == null || !o.code().matches("[A-Z0-9_]{1,40}") || o.label() == null || o.label().isBlank() || !codes.add(o.code())) {
					throw new IllegalArgumentException("Every option needs a unique code (A-Z, 0-9, _) and a label: " + g.key());
				}
			}
			if (g.options().stream().anyMatch(OptionSpec::otherText) && (g.otherKey() == null || g.otherKey().isBlank())) {
				throw new IllegalArgumentException("An option that asks for a description needs the group's otherKey: " + g.key());
			}
		}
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

	public java.util.Optional<SelectionSpec> selection(String key) {
		return selections.stream().filter(g -> g.key().equals(key)).findFirst();
	}

	/** Fields of a configured key, for lookups that must not guess. */
	public java.util.Optional<FieldSpec> field(String key) {
		return fields.stream().filter(f -> f.key().equals(key)).findFirst();
	}
}
