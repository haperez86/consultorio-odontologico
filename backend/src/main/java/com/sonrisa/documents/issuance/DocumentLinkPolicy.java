package com.sonrisa.documents.issuance;

import java.util.Set;

/**
 * V23: how each kind of document relates to the clinical record (its {@code link_scope}).
 *
 * <p>This is a controlled configuration owned by the code, not a per-template setting a user can edit: the clinic cannot
 * switch off the link of a consent that must hang from a procedure. Changing it is a code change (reviewed, tested and
 * released), so there is no runtime change to audit; what is audited is every relation a document actually gets.
 *
 * <ul>
 *   <li>{@code PATIENT}: general document of the patient (complementary authorizations, special profiles, other).</li>
 *   <li>{@code HISTORY}: document that belongs to the clinical history (history forms).</li>
 *   <li>{@code TREATMENT_ITEM}: document of a procedure (procedure consents). The item is optional, except for the
 *       codes in {@link #ITEM_REQUIRED}, where a new issuance needs a valid plan item.</li>
 * </ul>
 */
public final class DocumentLinkPolicy {

	public enum Scope { PATIENT, HISTORY, TREATMENT_ITEM }

	/** What the policy says about one template type. */
	public record Rule(Scope scope, boolean itemRequired) {
	}

	/** Template codes whose new issuances must be tied to a valid treatment item (V23 decision). */
	static final Set<String> ITEM_REQUIRED = Set.of("CONDUCTOS", "ORTODONCIA");

	/** Item statuses that can still receive a document. */
	static final Set<String> ITEM_ELIGIBLE = Set.of("PENDIENTE", "EN_CURSO");

	/** Plan statuses that can still receive a document. */
	static final Set<String> PLAN_ELIGIBLE = Set.of("PROPUESTO", "EN_CURSO");

	private DocumentLinkPolicy() {
	}

	public static Rule ruleFor(String templateCode, String docClass) {
		boolean required = templateCode != null && ITEM_REQUIRED.contains(templateCode);
		Scope scope = required ? Scope.TREATMENT_ITEM : switch (docClass == null ? "" : docClass) {
			case "PROCEDURE_CONSENT" -> Scope.TREATMENT_ITEM;
			case "HISTORY_FORM" -> Scope.HISTORY;
			default -> Scope.PATIENT;
		};
		return new Rule(scope, required);
	}

	static boolean eligible(String itemStatus, String planStatus) {
		return ITEM_ELIGIBLE.contains(itemStatus) && PLAN_ELIGIBLE.contains(planStatus);
	}

	/** Where the document really hangs, whatever its template type says: drives the filters of the screens. */
	static String classification(Object recordId, Object treatmentItemId) {
		if (treatmentItemId != null) {
			return "TREATMENT_ITEM";
		}
		return recordId != null ? "HISTORY" : "UNLINKED";
	}
}
