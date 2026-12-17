package com.sonrisa.documents.importer;

import java.text.Normalizer;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Decides whether the text before a colon is the name of a blank to fill in or just prose. A consent is full of sentences
 * that end in a colon ("Comprendo que debo:") and of the signature caption "Firma:"; none of them is something a person
 * types, so they stay as printed text. Pure functions, no state.
 */
final class FieldClassifier {

	enum Verdict { FIELD, SENTENCE, SIGNATURE_LABEL, CONTINUATION, TOO_LONG, NO_LETTER }

	/** Checkbox-like glyphs that clinics type in front of an option. */
	static final String GLYPHS = "\u25A0\u25A1\u2610\u2611\u2612\u25AA\u25AB\u25FB\u25FC\u2713\u2714";

	private static final Pattern DIACRITICS = Pattern.compile("\\p{M}+");
	private static final List<String> SENTENCE_STARTERS = List.of("COMPRENDO", "ENTIENDO", "DECLARO", "AUTORIZO", "ACEPTO",
			"MANIFIESTO", "CERTIFICO", "SE ME ", "HE SIDO", "HE LEIDO", "ME HAN", "ESTOY ", "SENALAR", "MARQUE", "SELECCIONE",
			"EN CASO", "POR LO ANTERIOR", "CONFIRMO", "RECONOZCO", "SOY CONSCIENTE", "CONOZCO");
	private static final Set<String> VERBS = Set.of("PUEDEN", "PUEDE", "DEBE", "DEBO", "DEBEN", "ESTAN", "SON", "ES", "HAN",
			"HA", "INCLUYEN", "INCLUIR", "EXISTEN", "OCURRIR", "REQUIERE", "REQUIEREN", "DEPENDE", "DEPENDEN");
	/** Words that name an option of a selection; they are never the label of a blank. */
	static final Set<String> OPTION_WORDS = Set.of("SUPERIOR", "INFERIOR", "SI", "NO", "AUTORIZO", "DERECHO", "IZQUIERDO",
			"AMBOS");

	private FieldClassifier() {
	}

	static String normalize(String text) {
		String decomposed = DIACRITICS.matcher(Normalizer.normalize(text, Normalizer.Form.NFD)).replaceAll("");
		return decomposed.toUpperCase(Locale.ROOT).replaceAll("\\s+", " ").trim();
	}

	static boolean hasGlyph(String text) {
		return text.chars().anyMatch(c -> GLYPHS.indexOf(c) >= 0);
	}

	static Verdict classify(String label) {
		if (label.chars().noneMatch(Character::isLetter)) {
			return Verdict.NO_LETTER;
		}
		String normalized = normalize(label);
		String[] words = normalized.split(" ");
		if (normalized.equals("FIRMA") || normalized.equals("FIRMAS") || normalized.startsWith("FIRMA DE")
				|| normalized.startsWith("FIRMA DEL")) {
			return Verdict.SIGNATURE_LABEL;
		}
		for (String starter : SENTENCE_STARTERS) {
			if (normalized.startsWith(starter)) {
				return Verdict.SENTENCE;
			}
		}
		if (words.length >= 4 && java.util.Arrays.stream(words).anyMatch(VERBS::contains)) {
			return Verdict.SENTENCE;
		}
		if (Character.isLowerCase(label.codePointAt(0))) {
			return Verdict.CONTINUATION;
		}
		if (words.length > 10) {
			return Verdict.TOO_LONG;
		}
		return Verdict.FIELD;
	}
}
