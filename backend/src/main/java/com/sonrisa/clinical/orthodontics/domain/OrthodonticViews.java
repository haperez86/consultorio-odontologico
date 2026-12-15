package com.sonrisa.clinical.orthodontics.domain;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** API views of the orthodontic values of a clinical record. */
public final class OrthodonticViews {

	private OrthodonticViews() {
	}

	public record Confirmation(String confirmedByName, Instant confirmedAt) {
	}

	public record Version(UUID id, int versionNo, String valueKind, String valueText, List<Integer> teeth, String scopeCode,
			String justification, String printedJustification, String source, String action, String enteredByName,
			Instant enteredAt, Confirmation confirmation) {
	}

	/** Calculated when the record is read and never stored: nothing is a value until the dentist enters and confirms it. */
	public record Suggestion(String source, String originLabel, String valueText, List<Integer> teeth, UUID refId) {
	}

	public record FieldState(String fieldKey, String label, boolean required, boolean allowsNotApplicable, boolean allowsScope,
			String status, Version current, List<Suggestion> suggestions, List<String> references) {
	}

	public record Config(List<String> classOptions, List<String> scopeOptions, int minJustificationChars, int minPrintedChars,
			int printedMaxChars) {
	}

	public record State(UUID recordId, boolean canWrite, boolean canConfirm, Config config, List<FieldState> fields,
			int confirmedCount, List<String> pendingKeys) {
	}
}
