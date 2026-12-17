package com.sonrisa.documents.importer;

import com.sonrisa.documents.importer.ImportReview.DetectedSelection;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Finds groups of related options in the printed text, in reading order: marked or unmarked boxes ({@code ■ Superior ■
 * Inferior}), and consecutive lines that are only an option word (Autorizo / No autorizo). A group is a suggestion for the
 * clinic; no option is ever preselected and none is turned into an independent text field.
 */
final class SelectionScanner {

	private static final Set<String> AUTH = Set.of("AUTORIZO", "NO AUTORIZO");
	private static final Set<String> YES_NO = Set.of("SI", "NO");
	private static final Set<String> ARCH = Set.of("SUPERIOR", "INFERIOR");

	private SelectionScanner() {
	}

	static List<DetectedSelection> scan(List<String> lines) {
		List<DetectedSelection> out = new ArrayList<>();
		Set<String> usedKeys = new LinkedHashSet<>();
		List<String> pending = new ArrayList<>();
		String heading = "";
		String lastText = "";
		String authHeading = "";
		String colonHeading = "";
		String lastPlain = "";
		for (String raw : lines) {
			String line = raw == null ? "" : raw.trim();
			if (line.isEmpty()) {
				continue;
			}
			String normalized = FieldClassifier.normalize(stripGlyphs(line));
			if (normalized.startsWith("AUTORIZACION PARA") && !line.contains(":")) {
				authHeading = line;
			}
			if (line.endsWith(":") && !FieldClassifier.hasGlyph(line)) {
				colonHeading = line;
			}
			else if (line.equals(line.toUpperCase(java.util.Locale.ROOT)) && line.length() > 3 && !FieldClassifier.hasGlyph(line)) {
				colonHeading = "";
			}
			if (!FieldClassifier.hasGlyph(line) && isOptionWord(normalized)) {
				if (pending.isEmpty()) {
					heading = authHeading.isEmpty() ? lastText : authHeading;
				}
				pending.add(stripGlyphs(line).trim());
				continue;
			}
			flush(pending, heading, out, usedKeys);
			if (FieldClassifier.hasGlyph(line)) {
				glyphGroup(line, lastPlain, authHeading, colonHeading, out, usedKeys);
			}
			else {
				lastPlain = line;
			}
			lastText = line;
		}
		flush(pending, heading, out, usedKeys);
		return out;
	}

	private static boolean isOptionWord(String normalized) {
		return AUTH.contains(normalized) || YES_NO.contains(normalized) || ARCH.contains(normalized);
	}

	private static String stripGlyphs(String text) {
		StringBuilder sb = new StringBuilder();
		text.chars().filter(c -> FieldClassifier.GLYPHS.indexOf(c) < 0).forEach(c -> sb.append((char) c));
		return sb.toString();
	}

	private static void flush(List<String> pending, String heading, List<DetectedSelection> out, Set<String> usedKeys) {
		if (pending.size() >= 2) {
			Set<String> normalized = new LinkedHashSet<>();
			pending.forEach(p -> normalized.add(FieldClassifier.normalize(p)));
			String kind = AUTH.containsAll(normalized) ? "AUTHORIZATION" : ARCH.containsAll(normalized) ? "ARCH"
					: YES_NO.containsAll(normalized) ? "YES_NO" : null;
			if (kind != null && normalized.size() >= 2) {
				add(out, usedKeys, label(heading), kind, new ArrayList<>(pending));

			}
		}
		pending.clear();
	}

	/** {@code Arcada: ____ ■ Superior ■ Inferior}, {@code AUTORIZO ■ NO AUTORIZO}: options are what follows each glyph. */
	private static void glyphGroup(String line, String previous, String authHeading, String colonHeading,
			List<DetectedSelection> out, Set<String> usedKeys) {
		List<String> options = new ArrayList<>();
		int first = -1;
		for (int i = 0; i < line.length(); i++) {
			if (FieldClassifier.GLYPHS.indexOf(line.charAt(i)) >= 0) {
				if (first < 0) {
					first = i;
				}
			}
		}
		String head = line.substring(0, first).trim();
		String[] parts = line.substring(first).split("[" + FieldClassifier.GLYPHS + "]");
		for (String part : parts) {
			String option = optionOf(part.trim());
			if (!option.isEmpty()) {
				options.add(option);
			}
		}
		if (!head.isEmpty() && isOptionWord(FieldClassifier.normalize(head))) {
			options.add(0, head);
			head = authHeading.isEmpty() ? previous : authHeading;
		}
		else if (!head.isEmpty() && !head.contains(":") && !head.contains("_")) {
			// "Asma. ■ Epilepsia. ■ Embarazo.": the first option has no glyph of its own, so the text before the first glyph is an option.
			options.add(0, head);
			head = colonHeading.isEmpty() ? previous : colonHeading;
		}
		if (options.size() < 2 || options.stream().anyMatch(o -> o.length() > 70 || o.split(" ").length > 9)) {
			return; // a list of statements with boxes is a checklist, not a choice between options
		}
		Set<String> normalized = new LinkedHashSet<>();
		options.forEach(o -> normalized.add(FieldClassifier.normalize(o)));
		String kind = ARCH.containsAll(normalized) ? "ARCH" : AUTH.containsAll(normalized) ? "AUTHORIZATION"
				: YES_NO.containsAll(normalized) ? "YES_NO" : "OPTIONS";
		String label = label(head);
		if (kind.equals("AUTHORIZATION") && !authHeading.isEmpty()) {
			label = label(authHeading);
		}
		if (!out.isEmpty() && kind.equals("OPTIONS") && out.get(out.size() - 1).label().equals(label)
				&& out.get(out.size() - 1).kind().equals("OPTIONS")) {
			DetectedSelection last = out.remove(out.size() - 1);
			List<String> merged = new ArrayList<>(last.options());
			options.stream().filter(o -> !merged.contains(o)).forEach(merged::add);
			out.add(new DetectedSelection(last.key(), last.label(), last.kind(), merged));
			return;
		}
		add(out, usedKeys, label, kind, options);
	}

	/** Leading option words up to a colon or blank: "Inferior Cuadrante: ___" is the option "Inferior". */
	private static String optionOf(String part) {
		int cut = part.length();
		for (char stop : new char[] { ':', '_' }) {
			int at = part.indexOf(stop);
			if (at >= 0) {
				cut = Math.min(cut, at);
			}
		}
		String head = part.substring(0, cut).trim();
		if (cut == part.length()) {
			return head;
		}
		String[] words = head.split(" ");
		StringBuilder option = new StringBuilder();
		for (String word : words) {
			if (!FieldClassifier.OPTION_WORDS.contains(FieldClassifier.normalize(word))) {
				break;
			}
			option.append(option.length() == 0 ? "" : " ").append(word);
		}
		return option.length() > 0 ? option.toString() : head;
	}

	private static String label(String heading) {
		String cleaned = stripGlyphs(heading).replaceAll("[_:]+", " ").replaceAll("\\s+", " ").trim();
		return cleaned;
	}

	private static void add(List<DetectedSelection> out, Set<String> usedKeys, String label, String kind, List<String> options) {
		String base = label.isEmpty() ? "selection" : DocxConverter.slug(label);
		String key = base;
		int suffix = 2;
		while (!usedKeys.add(key)) {
			key = base + "_" + suffix++;
		}
		out.add(new DetectedSelection(key, label, kind, options));
	}
}
