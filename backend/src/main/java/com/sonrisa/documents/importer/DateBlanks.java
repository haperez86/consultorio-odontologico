package com.sonrisa.documents.importer;

/**
 * Regex pieces for the blanks a printed format uses for a date ({@code __/__/____}, {@code  /  / }, {@code DD/MM/AAAA}).
 * A pre-printed, complete date ("12/03/2024") never matches: it is content, not a blank. Calendar validity of a typed
 * value is enforced when the document is filled in (strict ISO date, see DocumentService).
 */
final class DateBlanks {

	/** Regex source of a date blank, to embed in a larger pattern. */
	static final String BLANK = "(?:[_\\s]*/[_\\s]*/[_\\s]*|_+\\s*-\\s*_+\\s*-\\s*_+|"
			+ "(?i:[dm]{1,2}\\s*[/-]\\s*[dm]{1,2}\\s*[/-]\\s*(?:a{2,4}|y{2,4})))";

	private DateBlanks() {
	}

	/** SEGMENTED_BLANK for underscores/spaces between slashes, PATTERN for DD/MM/AAAA style placeholders. */
	static String format(String blank) {
		return blank.chars().anyMatch(Character::isLetter) ? "PATTERN" : "SEGMENTED_BLANK";
	}
}
