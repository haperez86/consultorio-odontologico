package com.sonrisa.documents.templates;

import java.io.IOException;
import java.io.InputStream;
import java.text.Normalizer;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;

import org.springframework.stereotype.Component;

import tools.jackson.databind.json.JsonMapper;

/**
 * Canonical field keys, types and sources for the labels printed in the clinic's formats, taken from the functional
 * specification (v1.1 section 4). It only labels what the importer detects in a template; it never adds a field and
 * never makes one required.
 */
@Component
public class FieldManifest {

	private static final Pattern DIACRITICS = Pattern.compile("\\p{InCombiningDiacriticalMarks}+");
	private static final Pattern NON_ALNUM = Pattern.compile("[^a-z0-9]+");

	public record Entry(String key, String label, List<String> hints, String type, String source) {
	}

	private record Document(int schema, List<Entry> fields) {
	}

	private final List<Entry> entries;

	FieldManifest(JsonMapper mapper) {
		try (InputStream in = FieldManifest.class.getResourceAsStream("/documents/field-manifest.json")) {
			if (in == null) {
				throw new IllegalStateException("The field manifest resource is missing");
			}
			this.entries = mapper.readValue(in, Document.class).fields();
		}
		catch (IOException ex) {
			throw new IllegalStateException("The field manifest could not be read", ex);
		}
	}

	/** Entry whose hint equals the normalized printed label (exact match only, so unrelated labels stay manual). */
	public Optional<Entry> match(String printedLabel) {
		String normalized = normalize(printedLabel);
		return entries.stream().filter(e -> e.hints().contains(normalized)).findFirst();
	}

	public Optional<Entry> byKey(String key) {
		return entries.stream().filter(e -> e.key().equals(key)).findFirst();
	}

	public List<Entry> all() {
		return entries;
	}

	static String normalize(String text) {
		String decomposed = Normalizer.normalize(text == null ? "" : text, Normalizer.Form.NFD);
		String ascii = DIACRITICS.matcher(decomposed).replaceAll("").toLowerCase(Locale.ROOT);
		return NON_ALNUM.matcher(ascii).replaceAll(" ").trim();
	}
}
