package com.sonrisa.storage.domain;

import java.text.Normalizer;
import java.util.Locale;

/** Sanitises the user-supplied file name. The result is for display only; it is never used on disk. */
public final class FileNames {

	public static final int MAX_LENGTH = 120;
	public static final String FALLBACK = "archivo";

	private FileNames() {
	}

	public static String sanitize(String raw) {
		if (raw == null) {
			return FALLBACK;
		}
		String name = Normalizer.normalize(raw, Normalizer.Form.NFC);
		int slash = Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\'));
		if (slash >= 0) {
			name = name.substring(slash + 1);
		}
		StringBuilder clean = new StringBuilder(name.length());
		for (int i = 0; i < name.length(); ) {
			int cp = name.codePointAt(i);
			i += Character.charCount(cp);
			int type = Character.getType(cp);
			if (Character.isISOControl(cp) || type == Character.FORMAT || type == Character.UNASSIGNED
					|| type == Character.SURROGATE || type == Character.PRIVATE_USE
					|| "<>:\"|?*".indexOf(cp) >= 0) {
				continue;
			}
			clean.appendCodePoint(Character.isWhitespace(cp) ? ' ' : cp);
		}
		String result = clean.toString().replaceAll(" {2,}", " ").strip();
		result = result.replaceAll("^[. ]+|[. ]+$", "");
		if (result.length() > MAX_LENGTH) {
			String ext = extension(result);
			if (!ext.isEmpty() && ext.length() <= 10) {
				result = cut(result.substring(0, result.length() - ext.length() - 1), MAX_LENGTH - ext.length() - 1)
						+ "." + ext;
			}
			else {
				result = cut(result, MAX_LENGTH);
			}
			result = result.replaceAll("[. ]+$", "");
		}
		return result.isEmpty() ? FALLBACK : result;
	}

	private static String cut(String value, int max) {
		int end = Character.isHighSurrogate(value.charAt(max - 1)) ? max - 1 : max;
		return value.substring(0, end);
	}

	/** Lower-case extension without the dot, or an empty string. */
	public static String extension(String name) {
		int dot = name.lastIndexOf('.');
		if (dot < 0 || dot == name.length() - 1) {
			return "";
		}
		return name.substring(dot + 1).toLowerCase(Locale.ROOT);
	}
}
