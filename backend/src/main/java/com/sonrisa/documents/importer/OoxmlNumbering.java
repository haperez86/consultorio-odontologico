package com.sonrisa.documents.importer;

import static com.sonrisa.documents.importer.Xml.W;
import static com.sonrisa.documents.importer.Xml.attr;
import static com.sonrisa.documents.importer.Xml.child;
import static com.sonrisa.documents.importer.Xml.is;
import static com.sonrisa.documents.importer.Xml.number;

import java.util.HashMap;
import java.util.Map;
import org.w3c.dom.Element;
import org.w3c.dom.Node;

/**
 * {@code word/numbering.xml}: abstract numbering definitions per level and the {@code numId} indirection. It keeps
 * the running counters of a conversion so each list paragraph receives its computed label ({@code 1.}, {@code a)},
 * a bullet glyph...). Level formats other than the common ones fall back to decimal.
 */
final class OoxmlNumbering {

	private static final int LEVELS = 9;
	private static final int MAX_ENTRIES = 2000;
	private static final String DEFAULT_BULLET = "•";

	static final OoxmlNumbering EMPTY = new OoxmlNumbering(null);

	record Level(String format, String text, int start, Float leftPt, Float hangingPt) {
	}

	/** Label plus the indentation the level prescribes (null when it prescribes none). */
	record Label(String text, int level, Float leftPt, Float hangingPt) {
	}

	private final Map<Integer, Map<Integer, Level>> abstracts = new HashMap<>();
	private final Map<Integer, Integer> numToAbstract = new HashMap<>();
	private final Map<Integer, Map<Integer, Integer>> startOverrides = new HashMap<>();
	private final Map<Integer, int[]> counters = new HashMap<>();

	OoxmlNumbering(byte[] data) {
		if (data == null) {
			return;
		}
		Element root = Xml.parse(data).getDocumentElement();
		int seen = 0;
		for (Node n = root.getFirstChild(); n != null && seen++ < MAX_ENTRIES; n = n.getNextSibling()) {
			if (is(n, W, "abstractNum")) {
				Integer id = integer(attr((Element) n, W, "abstractNumId"));
				if (id != null) {
					abstracts.put(id, levels((Element) n));
				}
			} else if (is(n, W, "num")) {
				Element num = (Element) n;
				Integer numId = integer(attr(num, W, "numId"));
				Element abs = child(num, W, "abstractNumId");
				Integer absId = abs == null ? null : integer(attr(abs, W, "val"));
				if (numId != null && absId != null) {
					numToAbstract.put(numId, absId);
					for (Node o = num.getFirstChild(); o != null; o = o.getNextSibling()) {
						if (is(o, W, "lvlOverride")) {
							Element override = (Element) o;
							Element start = child(override, W, "startOverride");
							Integer ilvl = integer(attr(override, W, "ilvl"));
							Integer value = start == null ? null : integer(attr(start, W, "val"));
							if (ilvl != null && value != null) {
								startOverrides.computeIfAbsent(numId, k -> new HashMap<>()).put(ilvl, value);
							}
						}
					}
				}
			}
		}
	}

	private static Map<Integer, Level> levels(Element abstractNum) {
		Map<Integer, Level> result = new HashMap<>();
		for (Node n = abstractNum.getFirstChild(); n != null; n = n.getNextSibling()) {
			if (!is(n, W, "lvl")) {
				continue;
			}
			Element lvl = (Element) n;
			Integer ilvl = integer(attr(lvl, W, "ilvl"));
			if (ilvl == null || ilvl < 0 || ilvl >= LEVELS) {
				continue;
			}
			Element fmt = child(lvl, W, "numFmt");
			Element text = child(lvl, W, "lvlText");
			Element start = child(lvl, W, "start");
			Integer startValue = start == null ? null : integer(attr(start, W, "val"));
			Element pPr = child(lvl, W, "pPr");
			Element ind = pPr == null ? null : child(pPr, W, "ind");
			Float left = null;
			Float hanging = null;
			if (ind != null) {
				Double l = number(attr(ind, W, "left"));
				if (l == null) {
					l = number(attr(ind, W, "start"));
				}
				Double h = number(attr(ind, W, "hanging"));
				left = l == null || l < 0 || l > 1_000_000 ? null : (float) (l / 20.0);
				hanging = h == null || h < 0 || h > 1_000_000 ? null : (float) (h / 20.0);
			}
			result.put(ilvl, new Level(fmt == null ? "decimal" : attr(fmt, W, "val"),
					text == null ? "%" + (ilvl + 1) + "." : attr(text, W, "val"), startValue == null ? 1 : startValue,
					left, hanging));
		}
		return result;
	}

	private static Integer integer(String value) {
		Double d = number(value);
		return d == null || d < 0 || d > 100_000 ? null : d.intValue();
	}

	/** Advances the counters of {@code numId} at {@code ilvl} and returns its label; null when it is not a list. */
	Label next(int numId, int ilvl) {
		Integer abs = numToAbstract.get(numId);
		Map<Integer, Level> levels = abs == null ? null : abstracts.get(abs);
		if (numId <= 0 || levels == null || ilvl < 0 || ilvl >= LEVELS || !levels.containsKey(ilvl)) {
			return null;
		}
		int[] c = counters.computeIfAbsent(numId, k -> {
			int[] fresh = new int[LEVELS];
			java.util.Arrays.fill(fresh, Integer.MIN_VALUE);
			return fresh;
		});
		int start = startFor(numId, ilvl, levels.get(ilvl));
		c[ilvl] = c[ilvl] == Integer.MIN_VALUE ? start : c[ilvl] + 1;
		for (int deeper = ilvl + 1; deeper < LEVELS; deeper++) {
			c[deeper] = Integer.MIN_VALUE;
		}
		Level level = levels.get(ilvl);
		String format = level.format();
		String label;
		if (format.equals("bullet")) {
			label = bullet(level.text());
		} else if (format.equals("none")) {
			label = "";
		} else {
			StringBuilder sb = new StringBuilder();
			String text = level.text();
			for (int i = 0; i < text.length(); i++) {
				char ch = text.charAt(i);
				int digit = ch == '%' && i + 1 < text.length() ? text.charAt(i + 1) - '1' : -1;
				if (digit >= 0 && digit < LEVELS) {
					Level target = levels.get(digit);
					int value = c[digit] == Integer.MIN_VALUE ? startFor(numId, digit, target) : c[digit];
					sb.append(format(target == null ? "decimal" : target.format(), value));
					i++;
				} else {
					sb.append(ch);
				}
			}
			label = sb.toString();
		}
		return new Label(label, ilvl, level.leftPt(), level.hangingPt());
	}

	private int startFor(int numId, int ilvl, Level level) {
		Map<Integer, Integer> overrides = startOverrides.get(numId);
		if (overrides != null && overrides.containsKey(ilvl)) {
			return overrides.get(ilvl);
		}
		return level == null ? 1 : level.start();
	}

	/** Word bullets are glyphs of symbol fonts (private use area); map them to characters every PDF font has. */
	private static String bullet(String text) {
		if (text == null || text.isEmpty()) {
			return DEFAULT_BULLET;
		}
		StringBuilder sb = new StringBuilder();
		for (char ch : text.toCharArray()) {
			if (ch >= 0xF000 && ch <= 0xF0FF) {
				// Wingdings 0x6E / 0xA7 are filled squares; every other symbol glyph becomes a plain bullet.
				sb.append(ch == 0xF06E || ch == 0xF0A7 || ch == 0xF0A8 ? "■" : DEFAULT_BULLET);
			} else {
				sb.append(ch);
			}
		}
		return sb.toString();
	}

	static String format(String format, int value) {
		return switch (format) {
			case "lowerLetter" -> letters(value, false);
			case "upperLetter" -> letters(value, true);
			case "lowerRoman" -> roman(value).toLowerCase(java.util.Locale.ROOT);
			case "upperRoman" -> roman(value);
			case "decimalZero" -> value < 10 && value >= 0 ? "0" + value : Integer.toString(value);
			default -> Integer.toString(value);
		};
	}

	private static String letters(int value, boolean upper) {
		if (value < 1) {
			return Integer.toString(value);
		}
		StringBuilder sb = new StringBuilder();
		int n = value;
		while (n > 0 && sb.length() < 6) {
			n--;
			sb.insert(0, (char) ((upper ? 'A' : 'a') + n % 26));
			n /= 26;
		}
		return sb.toString();
	}

	private static String roman(int value) {
		if (value < 1 || value > 3999) {
			return Integer.toString(value);
		}
		int[] values = { 1000, 900, 500, 400, 100, 90, 50, 40, 10, 9, 5, 4, 1 };
		String[] symbols = { "M", "CM", "D", "CD", "C", "XC", "L", "XL", "X", "IX", "V", "IV", "I" };
		StringBuilder sb = new StringBuilder();
		int n = value;
		for (int i = 0; i < values.length; i++) {
			while (n >= values[i]) {
				sb.append(symbols[i]);
				n -= values[i];
			}
		}
		return sb.toString();
	}
}
