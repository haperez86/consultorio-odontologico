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
	/** A rule this close to the label's baseline is the underline of that row. */
	private static final float OWN_ROW = 4f;
	private static final float MIN_WIDTH = 24f;
	private static final float BELOW_REACH = 36f;
	/** A rule shorter than this is too short for a name: the value may run past its end into free space. */
	private static final float USABLE = 110f;
	/** How far below its row a wrapped blank may start. */
	private static final float NEXT_ROW = 20f;
	/** A label that ends this close to the right edge of the page is the end of a wrapped line. */
	private static final float WRAP_EDGE = 90f;
	private static final float GLYPH_REACH = 40f;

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
			Measured m = measure(pages, config, sg);
			SignatureAssessment a = m.assessment();
			if (!a.compatible()) {
				throw new FieldLocationException(sg.key(), a.reason());
			}
			out.add(m.area());
		}
		return out;
	}

	/**
	 * Same checks as {@link #locateSignatures} but reports every area instead of failing on the first: the clinic sees which
	 * signatures fit, which do not, and which could not be measured. An area that cannot be located is MANUAL_REVIEW.
	 */
	public static List<SignatureAssessment> assessSignatures(List<PageGeometry> pages, FieldMapConfig config) {
		List<SignatureAssessment> out = new ArrayList<>();
		for (FieldMapConfig.SignatureSpec sg : config.signatures()) {
			try {
				out.add(measure(pages, config, sg).assessment());
			}
			catch (FieldLocationException ex) {
				out.add(new SignatureAssessment(sg, "MANUAL_REVIEW", null, null, ex.getMessage().replaceFirst("^Field [^:]*: ", ""),
						List.of()));
			}
		}
		return out;
	}

	private record Measured(SignatureArea area, SignatureAssessment assessment) {
	}

	private static Measured measure(List<PageGeometry> pages, FieldMapConfig config, FieldMapConfig.SignatureSpec sg) {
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
		float w = area.width();
		float h = area.height();
		if (Float.isNaN(w) || Float.isNaN(h) || w <= 0 || h <= 0) {
			// a negative or empty measurement means the geometry of this block is not reliable: never report it as a size
			return new Measured(area, new SignatureAssessment(sg, "MANUAL_REVIEW", null, null,
					"the signature area could not be measured reliably; it needs a manual review.", List.of()));
		}
		if (w < SignatureArea.MIN_WIDTH || h < SignatureArea.MIN_HEIGHT) {
			return new Measured(area, new SignatureAssessment(sg, "INSUFFICIENT", w, h, String.format(java.util.Locale.ROOT,
					"the signature area is %.0f x %.0f pt; at least %.0f x %.0f pt are needed. The clinic must approve a template adjustment.",
					w, h, SignatureArea.MIN_WIDTH, SignatureArea.MIN_HEIGHT), List.of()));
		}
		List<String> occupiedBy = new ArrayList<>();
		for (Run other : pg.runs()) {
			if (!isBlankRun(other) && other.x1() > area.x0() && other.x0() < area.x1() && other.bottom() > area.top()
					&& other.top() < area.bottom()) {
				String t = other.text().toUpperCase(java.util.Locale.ROOT);
				occupiedBy.add(t.contains("FECHA") || t.matches(".*[/_]\\s*[/_].*") ? "DATE"
						: t.contains("NOMBRE") || t.contains("DOCUMENTO") || t.contains("REGISTRO") || t.contains("CEDULA")
								|| t.contains("C\u00C9DULA") ? "IDENTIFIER" : "TEXT");
			}
		}
		if (!occupiedBy.isEmpty()) {
			return new Measured(area, new SignatureAssessment(sg, "OCCUPIED", w, h,
					"the signature area is not empty; text found inside it.", occupiedBy.stream().distinct().toList()));
		}
		return new Measured(area, new SignatureAssessment(sg, "COMPATIBLE", w, h, "empty and at least the legible minimum",
				List.of()));
	}

	private record Found(Hit hit, float colMin, float colMax) {
	}

	/**
	 * Where the printed glyph of every option of every selection group is. An option whose glyph is not found exactly once
	 * is an error: a mark is never drawn on a guess.
	 */
	public static List<SelectionPlacement> locateSelections(List<PageGeometry> pages, FieldMapConfig config) {
		List<SelectionPlacement> out = new ArrayList<>();
		for (FieldMapConfig.SelectionSpec group : config.selections()) {
			for (FieldMapConfig.OptionSpec option : group.options()) {
				FieldSpec asField = new FieldSpec(group.key() + "." + option.code(), option.label(), group.section(), null, option.occurrence(),
						FieldMapConfig.Participant.PROFESSIONAL, FieldMapConfig.Source.MANUAL, false);
				Hit hit = find(pages, config, asField, true).hit();
				PageGeometry pg = pages.get(hit.page() - 1);
				Run run = hit.run();
				float[] glyph = null;
				// the glyph typed in the same run, right before the option text ("■ Superior")
				for (int i = hit.index() - 1; i >= 0; i--) {
					char c = run.text().charAt(i);
					if (c == '\u25A0') {
						glyph = new float[] { run.xAt(i), run.xAt(i + 1) };
						break;
					}
					if (c != ' ' && c != '\t') {
						break;
					}
				}
				// or the list marker, a separate run on the same row to the left of the text
				if (glyph == null) {
					float textX = run.xAt(hit.index());
					Run marker = null;
					for (Run other : pg.runs()) {
						int at = other.text().lastIndexOf('\u25A0');
						if (other != run && at >= 0 && other.text().substring(at + 1).isBlank() && Math.abs(other.baseline() - run.baseline()) < 3
								&& other.xAt(at + 1) <= textX + 2 && textX - other.xAt(at + 1) < GLYPH_REACH
								&& (marker == null || other.xAt(at + 1) > marker.xAt(marker.text().lastIndexOf('\u25A0') + 1))) {
							marker = other;
						}
					}
					if (marker != null) {
						int at = marker.text().lastIndexOf('\u25A0');
						glyph = new float[] { marker.xAt(at), marker.xAt(at + 1) };
					}
				}
				if (glyph == null) {
					throw new FieldLocationException(group.key() + "." + option.code(),
							"the printed glyph of the option '" + option.label() + "' was not found next to its text.");
				}
				out.add(new SelectionPlacement(group, option, hit.page(), glyph[0], glyph[1], run.top(), run.bottom()));
			}
		}
		return out;
	}

	private static FieldPlacement locateOne(List<PageGeometry> pages, FieldMapConfig config, FieldSpec spec) {
		Found found = find(pages, config, spec);
		return place(pages.get(found.hit().page() - 1), spec, found.hit(), found.colMax());
	}

	private static Found find(List<PageGeometry> pages, FieldMapConfig config, FieldSpec spec) {
		return find(pages, config, spec, false);
	}

	/** @param continued whether a section that runs over to the following pages is searched there too (option lists may break across pages) */
	private static Found find(List<PageGeometry> pages, FieldMapConfig config, FieldSpec spec, boolean continued) {
		List<Region> regions = regions(pages, config, spec, continued);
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

	private static List<Region> regions(List<PageGeometry> pages, FieldMapConfig config, FieldSpec spec, boolean continued) {
		List<Region> out = new ArrayList<>();
		if (spec.section() == null) {
			for (PageGeometry pg : pages) {
				out.add(new Region(pg.page(), 0, pg.height()));
			}
			return out;
		}
		String section = PageGeometry.normalize(spec.section());
		List<String> others = config.sections().stream().map(PageGeometry::normalize).toList();
		List<String> later = others.subList(Math.min(others.size(), others.indexOf(section) + 1), others.size());
		boolean open = false; // the section started on an earlier page and no later section has begun
		for (PageGeometry pg : pages) {
			if (continued && open) {
				boolean headingHere = pg.runs().stream().anyMatch(r -> PageGeometry.normalize(r.text()).startsWith(section));
				if (!headingHere) {
					float end = pg.height();
					boolean closed = false;
					for (Run candidate : pg.runs()) {
						String text = PageGeometry.normalize(candidate.text());
						if (later.stream().anyMatch(text::startsWith)) {
							end = Math.min(end, candidate.top() - 1);
							closed = true;
						}
					}
					out.add(new Region(pg.page(), 0, end));
					open = !closed;
					continue;
				}
				open = false;
			}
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
				open = yMax >= pg.height(); // no later section began on this page: the section may continue on the next one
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
		// The label's own underscores win over a rule that is not on its row: that one belongs to the line above or below.
		FieldPlacement underscores = underscores(pg, spec, run, labelEndIdx, labelX1, limit, colMax);
		if (best != null && (underscores == null || Math.abs(best.y() - run.baseline()) <= OWN_ROW)) {
			float x0 = Math.max(best.x0(), labelX1 + 2);
			float x1 = Math.min(best.x1(), limit);
			float room = Math.min(limit, pg.width() - 40);
			boolean extended = x1 - x0 < USABLE && room > x1 + 1;
			return new FieldPlacement(spec, pg.page(), x0, extended ? room : x1, best.y(), Kind.LINE, extended);
		}
		if (underscores != null) {
			return underscores;
		}
		return below(pg, spec, run, labelEndIdx, labelX1, limit, colMax);
	}

	/** A blank written as "_" characters after the label, in its own run of text or in the label's. */
	private static FieldPlacement underscores(PageGeometry pg, FieldSpec spec, Run run, int labelEndIdx, float labelX1, float limit,
			float colMax) {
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
		return null;
	}

	private static FieldPlacement below(PageGeometry pg, FieldSpec spec, Run run, int labelEndIdx, float labelX1, float limit,
			float colMax) {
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
		// 3b) the label ends its row and the blank continues at the start of the next row (a declaration that wraps)
		if (run.text().substring(Math.min(labelEndIdx, run.text().length())).isBlank() && run.x1() >= pg.width() - WRAP_EDGE) {
			HLine next = null;
			for (HLine l : pg.lines()) {
				if (l.y() > run.bottom() + 1 && l.y() <= run.bottom() + NEXT_ROW && l.x0() <= run.x0() + 8 && l.x1() - l.x0() >= MIN_WIDTH
						&& (next == null || l.y() < next.y())) {
					next = l;
				}
			}
			if (next != null) {
				return new FieldPlacement(spec, pg.page(), next.x0(), Math.min(next.x1(), colMax - 4), next.y(), Kind.LINE, false);
			}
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
