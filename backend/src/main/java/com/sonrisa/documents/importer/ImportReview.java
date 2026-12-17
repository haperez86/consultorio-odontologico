package com.sonrisa.documents.importer;

import com.sonrisa.documents.core.DocumentContent.SignerRole;
import java.util.List;

/**
 * What the importer recognised with confidence and what it only suggests. Nothing here is a legal or clinical decision:
 * every entry is a suggestion for the clinic to confirm, and nothing is persisted from it. Original text is never removed
 * because of an entry in this report.
 */
public record ImportReview(List<FieldReview> fields, List<SignerSuggestion> signers, List<DetectedSelection> selections,
		List<DetectedDate> dates, List<SignatureBoxAssessment> signatureBoxes, List<ReviewItem> notes) {

	public static final ImportReview EMPTY = new ImportReview(List.of(), List.of(), List.of(), List.of(), List.of(),
			List.of());

	public ImportReview {
		fields = List.copyOf(fields);
		signers = List.copyOf(signers);
		selections = List.copyOf(selections);
		dates = List.copyOf(dates);
		signatureBoxes = List.copyOf(signatureBoxes);
		notes = List.copyOf(notes);
	}

	/** A detected field: {@code recognized} when its label matched the field manifest, otherwise it needs a human look. */
	public record FieldReview(String key, String label, String type, boolean recognized) {
	}

	/**
	 * A place where someone signs. {@code confident} is false when the printed text does not name the signer (or names two
	 * possible ones, then {@code alternative} holds the other). Whether the signer is mandatory is never inferred.
	 */
	public record SignerSuggestion(SignerRole role, String label, boolean optionalMention, String source, boolean confident,
			SignerRole alternative) {
	}

	/** A group of mutually related options (Autorizo / No autorizo, Superior / Inferior, Si / No, marked boxes). Never preselected. */
	public record DetectedSelection(String key, String label, String kind, List<String> options) {
		public DetectedSelection {
			options = List.copyOf(options);
		}
	}

	/** A date blank: {@code format} is SEGMENTED_BLANK (__/__/__) or PATTERN (DD/MM/AAAA); {@code fieldKey} is null inside a signature box. */
	public record DetectedDate(String label, String format, String fieldKey) {
	}

	/**
	 * Geometry of a text-box signature as the DOCX declares it. {@code status}: PLAUSIBLE (still to be validated against the
	 * rendered PDF), INSUFFICIENT (smaller than the legible minimum even before the text), OCCUPIED (the printed text leaves
	 * less than the minimum), MANUAL_REVIEW (the size cannot be measured reliably; no size is invented).
	 */
	public record SignatureBoxAssessment(String caption, SignerRole role, Float widthPt, Float freeHeightPt, String status,
			String reason) {
	}

	/** Text that looks like a field but was deliberately not turned into one. {@code code}: SENTENCE, SIGNATURE_LABEL, CONTINUATION, TOO_LONG. */
	public record ReviewItem(String code, String text) {
	}
}
