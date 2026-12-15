package com.sonrisa.documents.issuance;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.springframework.http.HttpStatus;

import com.sonrisa.documents.overlay.FieldMapConfig;
import com.sonrisa.documents.overlay.FieldMapConfig.OptionSpec;
import com.sonrisa.documents.overlay.FieldMapConfig.SelectionSpec;
import com.sonrisa.shared.web.ApiException;

/**
 * Rules of the clinical selections of a format. A selection is only what the dentist explicitly confirmed: it is stored in
 * the document as {@code selection.<group>} (the confirmed option codes) and {@code selection.<group>.other} (the free
 * description of an "other" option). Nothing is ever derived, defaulted or suggested into these values.
 */
final class SelectionRules {

	static final String PREFIX = "selection.";
	static final int OTHER_MAX = 80;

	private SelectionRules() {
	}

	static String valueKey(SelectionSpec group) {
		return PREFIX + group.key();
	}

	static String otherValueKey(SelectionSpec group) {
		return group.otherKey();
	}

	/** Codes confirmed in the stored values (the printable form joins the list with commas). Unknown codes are ignored. */
	static Map<String, Set<String>> confirmed(FieldMapConfig config, Map<String, String> values) {
		Map<String, Set<String>> out = new LinkedHashMap<>();
		for (SelectionSpec group : config.selections()) {
			String raw = values.get(valueKey(group));
			Set<String> codes = new LinkedHashSet<>();
			if (raw != null && !raw.isBlank()) {
				for (String code : raw.split("\\s*,\\s*")) {
					if (group.options().stream().anyMatch(o -> o.code().equals(code))) {
						codes.add(code);
					}
				}
			}
			out.put(group.key(), codes);
		}
		return out;
	}

	/** Validates what the dentist sends for one group; throws 400 with a plain message. */
	static void validate(SelectionSpec group, List<String> codes, String other) {
		Set<String> unique = new LinkedHashSet<>(codes == null ? List.of() : codes);
		for (String code : unique) {
			if (group.options().stream().noneMatch(o -> o.code().equals(code))) {
				throw new ApiException(HttpStatus.BAD_REQUEST, "La opción «" + code + "» no existe en «" + group.label() + "».");
			}
		}
		if (!group.multiple() && unique.size() > 1) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "«" + group.label() + "» admite una sola opción.");
		}
		for (OptionSpec o : group.options()) {
			if (o.exclusive() && unique.contains(o.code()) && unique.size() > 1) {
				throw new ApiException(HttpStatus.BAD_REQUEST,
						"«" + o.label() + "» no puede combinarse con otras opciones de «" + group.label() + "».");
			}
		}
		boolean asksOther = group.options().stream().anyMatch(o -> o.otherText() && unique.contains(o.code()));
		String text = other == null ? "" : other.strip();
		if (asksOther && text.isEmpty()) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "Describa la opción «Otro» de «" + group.label() + "».");
		}
		if (!asksOther && !text.isEmpty()) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "La descripción solo se admite cuando «Otro» está confirmado.");
		}
		if (text.length() > OTHER_MAX || text.chars().anyMatch(Character::isISOControl)) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "La descripción de «Otro» admite hasta " + OTHER_MAX + " caracteres, sin saltos de línea.");
		}
	}

	/** Labels of the groups that are mandatory, or whose "other" option lacks its text, and are not confirmed yet. */
	static List<String> missing(FieldMapConfig config, Map<String, String> values) {
		List<String> out = new ArrayList<>();
		Map<String, Set<String>> confirmed = confirmed(config, values);
		for (SelectionSpec group : config.selections()) {
			Set<String> codes = confirmed.get(group.key());
			if (group.required() && codes.isEmpty()) {
				out.add(group.label());
				continue;
			}
			boolean asksOther = group.options().stream().anyMatch(o -> o.otherText() && codes.contains(o.code()));
			String text = asksOther ? values.get(otherValueKey(group)) : null;
			if (asksOther && (text == null || text.isBlank())) {
				out.add(group.label() + " (descripción de «Otro»)");
			}
		}
		return out;
	}
}
