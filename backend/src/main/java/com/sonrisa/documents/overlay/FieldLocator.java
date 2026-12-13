package com.sonrisa.documents.overlay;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import com.sonrisa.documents.overlay.FieldMapConfig.FieldSpec;
import com.sonrisa.documents.overlay.FieldPlacement.Kind;
import com.sonrisa.documents.overlay.PageGeometry.HLine;
import com.sonrisa.documents.overlay.PageGeometry.Run;

/**
 * Finds the blank of every configured field from the geometry of the converted PDF: section heading, column, label,
 * then the rule (or underscores) to the right of the label. Several candidates or none is an error, not a guess.
 */
public final class FieldLocator {

	private static final float ROW_ABOVE = 9f;
	private static final float ROW_BELOW = 12f;
	private static final float MIN_WIDTH = 24f;
	private static final float BELOW_REACH = 36f;
	/** A rule shorter than this is too short for a name: the value may run past its end into free space. */
	private static final float USABLE = 110f;

	private FieldLocator() {
	}

	public static List<FieldPlacement> locate(List<PageGeometry> pages, FieldMapConfig config) {
		List<FieldPlacement> out = new ArrayList<>();
		for (FieldSpec spec : config.fields()) {
			out.add(locateOne(pages, config, spec));
		}
		return out;
	}

	private record Region(int page, float yMin, float yMax) {
	}

	private record Hit(Run run, int index, int end, int page) {
	}

	/** Signature areas of the format; fails when one cannot be located, is not empty, or is too small to be legible. */
	public static List<SignatureArea> locateSignatures(List<PageGeometry> pages, FieldMapConfig config) {
		List<SignatureArea> out = new ArrayList<>();
		for (FieldMapConfig.SignatureSpec sg : config.signatures()) {
			FieldSpec asField = new FieldSpec(sg.key(), sg.label(), sg.section(), sg.column(), sg.occurrence(), sg.participant(),
					FieldMapConfig.Source.MANUAL, false);
			Found found = find(pages, config, asField);
			Hit hit = found.hit();
			PageGeometry pg = pages.get(hit.page() - 1);
			FieldPlacement below = place(pg, asField, hit, found.colMax());
			Run label = hit.run();
			float x0 = label.xAt(hit.end()) + 4;
			float x1 = below.x1();
			float bottom = below.lineY() - 1;
			// the nearest rule above the label inside the column bounds the area at the top
			float top = label.top() - 40;
			for (HLine l : pg.lines()) {
				if (l.y() < label.top() - 2 && l.x1() > x0 && l.x0() < x1 && l.y() + 3 > top) {
					top = l.y() + 3;
				}
			}
			SignatureArea area = new SignatureArea(sg, pg.page(), x0, x1, top, bottom);
			if (area.width() < SignatureArea.MIN_WIDTH || area.height() < SignatureArea.MIN_HEIGHT) {
				throw new FieldLocationException(sg.key(), String.format(java.util.Locale.ROOT,
						"the signature area is %.0f x %.0f pt; at least %.0f x %.0f pt are needed. The clinic must approve a template adjustment.",
						area.width(), area.height(), SignatureArea.MIN_WIDTH, SignatureArea.MIN_HEIGHT));
			}
			for (Run other : pg.runs()) {
				if (!isBlankRun(other) && other.x1() > area.x0() && other.x0() < area.x1() && other.bottom() > area.top()
						&& other.top() < area.bottom()) {
					throw new FieldLocationException(sg.key(), "the signature area is not empty; text found inside it.");
				}
			}
			out.add(area);
		}
		return out;
	}

	private record Found(Hit hit, float colMin, float colMax) {
	}

	private static FieldPlacement locateOne(List<PageGeometry> pages, FieldMapConfig config, FieldSpec spec) {
		Found found = find(pages, config, spec);
		return place(pages.get(found.hit().page() - 1), spec, found.hit(), found.colMax());
	}

	private static Found find(List<PageGeometry> pages, FieldMapConfig config, FieldSpec spec) {
		List<Region> regions = regions(pages, config, spec);
		float colMin = 0;
		float colMax = Float.MAX_VALUE;
		List<Hit> hits = new ArrayList<>();
		for (Region region : regions) {
			PageGeometry pg = pages.get(region.page() - 1);
			if (spec.column() != null) {
				float[] bounds = columnBounds(pg, config, spec.column(), region);
				if (bounds == null) {
					continue;
				}
				colMin = bounds[0];
				colMax = bounds[1];
			}
			for (Run run : pg.runs()) {
				if (run.top() < region.yMin() || run.top() > region.yMax() || run.x0() < colMin - 1 || run.x0() >= colMax) {
					continue;
				}
				int[] span = find(run.text(), spec.label());
				if (span != null) {
					hits.add(new Hit(run, span[0], span[1], region.page()));
				}
			}
		}
		hits.sort(Comparator.comparingInt(Hit::page).thenComparing(h -> h.run().top()).thenComparing(h -> h.run().x0()));
		if (hits.size() < spec.occurrenceOrOne()) {
			throw new FieldLocationException(spec.key(), "label not found in its section/column ('" + spec.label() + "').");
		}
		return new Found(hits.get(spec.occurrenceOrOne() - 1), colMin, colMax);
	}

	private static boolean isBlankRun(Run r) {
		return !r.text().isBlank() && r.text().chars().allMatch(c -> c == '_' || c == ' ');
	}

	/**
	 * Start/end offsets of the label inside the ORIGINAL text of the run (so character positions stay exact), matching
	 * ignoring case, accents and the amount of whitespace; null when absent.
	 */
	private static int[] find(String text, String label) {
		StringBuilder folded = new StringBuilder(text.length());
		for (int i = 0; i < text.length(); i++) {
			String d = java.text.Normalizer.normalize(String.valueOf(text.charAt(i)), java.text.Normalizer.Form.NFD);
			folded.append(Character.toUpperCase(d.charAt(0)));
		}
		String[] words = PageGeometry.normalize(label).split(" ");
		StringBuilder regex = new StringBuilder();
		for (int i = 0; i < words.length; i++) {
			regex.append(i == 0 ? "" : "\\s*").append(java.util.regex.Pattern.quote(words[i]));
		}
		java.util.regex.Matcher m = java.util.regex.Pattern.compile(regex.toString()).matcher(folded);
		return m.find() ? new int[] { m.start(), m.end() } : null;
	}

	private static List<Region> regions(List<PageGeometry> pages, FieldMapConfig config, FieldSpec spec) {
		List<Region> out = new ArrayList<>();
		if (spec.section() == null) {
			for (PageGeometry pg : pages) {
				out.add(new Region(pg.page(), 0, pg.height()));
			}
			return out;
		}
		String section = PageGeometry.normalize(spec.section());
		List<String> others = config.sections().stream().map(PageGeometry::normalize).toList();
		for (PageGeometry pg : pages) {
			for (Run run : pg.runs()) {
				if (!PageGeometry.normalize(run.text()).startsWith(section)) {
					continue;
				}
				float yMax = pg.height();
				// only sections that come AFTER this one in reading order can end it (a column header may repeat an earlier name)
				for (String other : others.subList(Math.min(others.size(), others.indexOf(section) + 1), others.size())) {
					// the FIRST heading of every other section on the page; column headers that repeat a name do not count
					for (Run candidate : pg.runs()) {
						if (PageGeometry.normalize(candidate.text()).startsWith(other)) {
							if (candidate.top() > run.top() + 2) {
								yMax = Math.min(yMax, candidate.top() - 1);
							}
							break;
						}
					}
				}
				out.add(new Region(pg.page(), run.top() - 1, yMax));
				break; // first heading of the page only: a column header repeating a section name is not a section
			}
		}
		if (out.isEmpty()) {
			throw new FieldLocationException(spec.key(), "section heading not found ('" + spec.section() + "').");
		}
		return out;
	}

	/** x bounds of a column: from its header to the next header on the same row. */
	private static float[] columnBounds(PageGeometry pg, FieldMapConfig config, String column, Region region) {
		String wanted = PageGeometry.normalize(column);
		List<Run> headers = new ArrayList<>();
		for (String h : config.columns()) {
			String nh = PageGeometry.normalize(h);
			for (Run run : pg.runs()) {
				if (run.top() >= region.yMin() && run.top() <= region.yMax() && PageGeometry.normalize(run.text()).startsWith(nh)) {
					headers.add(run);
					break;
				}
			}
		}
		headers.sort(Comparator.comparing(Run::x0));
		for (int i = 0; i < headers.size(); i++) {
			if (PageGeometry.normalize(headers.get(i).text()).startsWith(wanted)) {
				float min = headers.get(i).x0() - 4;
				float max = i + 1 < headers.size() ? headers.get(i + 1).x0() - 4 : pg.width();
				return new float[] { min, max };
			}
		}
		return null;
	}

	private static FieldPlacement slashDate(PageGeometry pg, FieldSpec spec, Run run, int labelEnd, float labelX1, float colMax) {
		String rest = run.text().substring(Math.min(labelEnd, run.text().length()));
		if (!rest.matches("\\s*/\\s*/\\s*")) {
			return null;
		}
		int first = run.text().indexOf('/', labelEnd);
		int second = run.text().indexOf('/', first + 1);
		float slashW = run.xAt(first + 1) - run.xAt(first);
		float yearEnd = Math.min(run.x1() + 40f, colMax - 4);
		float[][] slots = {
				{ labelX1 + 2f, run.xAt(first) - 1f },
				{ run.xAt(first) + slashW + 1f, run.xAt(second) - 1f },
				{ run.xAt(second) + slashW + 1f, yearEnd } };
		for (float[] slot : slots) {
			if (slot[1] - slot[0] < 12f) {
				return null; // gaps too narrow to hold a date part: fall back to the generic placement
			}
		}
		return new FieldPlacement(spec, pg.page(), slots[0][0], slots[2][1], run.baseline() + 2.2f, Kind.SLASH_DATE, false, slots);
	}

	private static FieldPlacement place(PageGeometry pg, FieldSpec spec, Hit hit, float colMax) {
		Run run = hit.run();
		int labelEndIdx = hit.end();
		float labelX1 = run.xAt(labelEndIdx);
		float rowTop = run.top() - ROW_ABOVE;
		float rowBottom = run.bottom() + ROW_BELOW;
		// The blank must start before the next piece of text on the same row (another label).
		float nextText = Float.MAX_VALUE;
		for (int i = labelEndIdx; i < run.text().length(); i++) {
			char c = run.text().charAt(i);
			if (c != ' ' && c != '_' && c != '\t') {
				nextText = run.charX()[i];
				break;
			}
		}
		for (Run other : pg.runs()) {
			if (other != run && other.x0() > labelX1 + 2 && other.top() < run.bottom() && other.bottom() > run.top()
					&& other.x0() < colMax && !isBlankRun(other)) {
				nextText = Math.min(nextText, other.x0());
			}
		}
		float limit = Math.min(nextText - 2, colMax - 4);
		// 0) a printed "dd / mm / yyyy" pattern right after the label: the value goes into its three gaps
		FieldPlacement slash = slashDate(pg, spec, run, labelEndIdx, labelX1, colMax);
		if (slash != null) {
			return slash;
		}
		// 1) a drawn rule on this row to the right of the label
		HLine best = null;
		float bestScore = Float.MAX_VALUE;
		for (HLine l : pg.lines()) {
			if (l.y() < rowTop || l.y() > rowBottom || l.x1() <= labelX1 + 4 || l.x0() >= limit) {
				continue;
			}
			float x0 = Math.max(l.x0(), labelX1 + 2);
			float x1 = Math.min(l.x1(), limit);
			if (x1 - x0 < MIN_WIDTH) {
				continue;
			}
			float score = Math.abs(l.y() - run.baseline()) + Math.max(0, x0 - labelX1) * 0.05f;
			if (score < bestScore) {
				bestScore = score;
				best = l;
			}
		}
		if (best != null) {
			float x0 = Math.max(best.x0(), labelX1 + 2);
			float x1 = Math.min(best.x1(), limit);
			float room = Math.min(limit, pg.width() - 40);
			boolean extended = x1 - x0 < USABLE && room > x1 + 1;
			return new FieldPlacement(spec, pg.page(), x0, extended ? room : x1, best.y(), Kind.LINE, extended);
		}
		// 2) underscores written as text right after the label
		int u = -1;
		for (int i = labelEndIdx; i < run.text().length(); i++) {
			char c = run.text().charAt(i);
			if (c == '_') {
				u = i;
				break;
			}
			if (c != ' ' && c != '\t') {
				break;
			}
		}
		if (u >= 0) {
			int end = u;
			while (end < run.text().length() && run.text().charAt(end) == '_') {
				end++;
			}
			float ux0 = run.xAt(u);
			float ux1 = run.xAt(end);
			if (ux1 - ux0 >= MIN_WIDTH) {
				return new FieldPlacement(spec, pg.page(), ux0, ux1, run.baseline() + 1.5f, Kind.UNDERSCORES);
			}
		}
		// 2b) underscores emitted as their own run (a tab separated them from the label)
		for (Run other : pg.runs()) {
			if (isBlankRun(other) && other.x0() >= labelX1 - 2 && other.x0() < limit + 4 && Math.abs(other.baseline() - run.baseline()) < 4
					&& other.x1() - other.x0() >= MIN_WIDTH) {
				return new FieldPlacement(spec, pg.page(), other.x0(), Math.min(other.x1(), colMax - 4), other.baseline() + 1.5f, Kind.UNDERSCORES);
			}
		}
		// 3) a rule right under the label (signature tables): the value sits between the label and the rule
		HLine below = null;
		for (HLine l : pg.lines()) {
			if (l.y() < run.bottom() + 1 || l.y() > run.bottom() + BELOW_REACH || l.x0() > run.x0() + 8 || l.x1() < run.x0() + MIN_WIDTH
					|| l.x1() - l.x0() < MIN_WIDTH + 20) {
				continue;
			}
			boolean blocked = false;
			for (Run other : pg.runs()) {
				if (other != run && other.top() > run.bottom() - 1 && other.baseline() < l.y() + 1 && other.x0() < l.x1() && other.x1() > l.x0()
						&& !isBlankRun(other)) {
					blocked = true;
					break;
				}
			}
			if (!blocked && (below == null || l.y() < below.y())) {
				below = l;
			}
		}
		if (below != null) {
			float x0 = Math.max(below.x0(), run.x0());
			float x1 = Math.min(below.x1(), colMax - 4);
			boolean extended = false;
			if (x1 - x0 < USABLE) {
				float room = Math.min(colMax - 4, pg.width() - 40);
				for (Run other : pg.runs()) { // text on the value band to the right of the rule bounds the extension
					if (other.x0() > x1 && other.baseline() > below.y() - 14 && other.top() < below.y()) {
						room = Math.min(room, other.x0() - 2);
					}
				}
				if (room > x1 + 1) {
					x1 = room;
					extended = true;
				}
			}
			return new FieldPlacement(spec, pg.page(), x0, x1, below.y(), Kind.LINE_BELOW, extended);
		}
		// 4) free space after the label: reported as FREE so the reviewer knows there is no rule
		float x0 = labelX1 + 4;
		float x1 = Math.min(limit, pg.width() - 40);
		if (x1 - x0 < MIN_WIDTH) {
			throw new FieldLocationException(spec.key(), "no room for a value after the label.");
		}
		return new FieldPlacement(spec, pg.page(), x0, x1, run.baseline() + 1.5f, Kind.FREE);
	}
}
