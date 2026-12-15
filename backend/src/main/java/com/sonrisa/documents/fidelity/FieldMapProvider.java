package com.sonrisa.documents.fidelity;

import java.util.Optional;

import com.sonrisa.documents.overlay.FieldMapConfig;

/**
 * Where the reviewed field map of a clinic format comes from. Persisting maps per template version needs a schema change
 * that is still a proposal (V18), so the first implementation reads reviewed files; the contract does not change when the
 * table exists.
 */
public interface FieldMapProvider {

	/** The reviewed map of the template, or empty when the template has none (it then uses the structured renderer). */
	Optional<FieldMapConfig> forTemplate(String templateCode);
}
