package com.sonrisa.documents.overlay;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;

import com.sonrisa.documents.overlay.PageGeometry.Run;
import com.sonrisa.documents.overlay.PdfFieldWriter.DrawnValue;

/** Reads the filled PDF back and proves every value is on the page, inside its blank, and touches no other text. */
public final class OverlayVerifier {

	private OverlayVerifier() {
	}

	/** @return human readable problems (field keys only, never values); empty when everything checks out */
	public static List<String> verify(byte[] basePdf, byte[] filledPdf, List<FieldPlacement> placements,
			List<DrawnValue> drawn, java.util.Map<String, String> values) {
		List<String> problems = new ArrayList<>();
		try (PDDocument base = Loader.loadPDF(basePdf); PDDocument filled = Loader.loadPDF(filledPdf)) {
			if (base.getNumberOfPages() != filled.getNumberOfPages()) {
				problems.add("page count changed");
				return problems;
			}
			List<PageGeometry> before = GeometryExtractor.extract(base);
			List<PageGeometry> after = GeometryExtractor.extract(filled);
			for (int i = 0; i < drawn.size(); i++) {
				DrawnValue a = drawn.get(i);
				for (DrawnValue b : drawn.subList(i + 1, drawn.size())) {
					if (a.page() == b.page() && Math.abs(a.baseline() - b.baseline()) < Math.min(a.size(), b.size()) * 0.8f
							&& Math.min(a.x1(), b.x1()) - Math.max(a.x0(), b.x0()) > 0.5f) {
						problems.add(b.key() + ": overlaps another value (" + a.key() + ")");
					}
				}
			}
			for (DrawnValue d : drawn) {
				String expected = values.get(d.key()).replaceAll("[\\r\\n\\t]+", " ").trim();
				if (d.parts() != null) {
					verifySlashDate(d, expected, before.get(d.page() - 1), after.get(d.page() - 1), problems);
					continue;
				}
				FieldPlacement placement = placements.stream().filter(p -> p.key().equals(d.key())).findFirst().orElseThrow();
				// The stripper may split a value at underscores/spaces, so gather every run written on the value's baseline
				// inside the blank and compare ignoring spaces and underscores.
				float[] box = null;
				StringBuilder gathered = new StringBuilder();
				float gx0 = Float.MAX_VALUE;
				float gx1 = 0;
				float gtop = Float.MAX_VALUE;
				List<Run> onLine = new ArrayList<>();
				for (Run r : after.get(d.page() - 1).runs()) {
					if (Math.abs(r.baseline() - d.baseline()) < 1.5f && r.x0() >= placement.x0() - 1 && r.x1() <= placement.x1() + 1
							&& r.top() > d.baseline() - d.size() * 1.3f) {
						onLine.add(r);
					}
				}
				onLine.sort(java.util.Comparator.comparing(Run::x0));
				for (Run r : onLine) {
					gathered.append(r.text());
					gx0 = Math.min(gx0, r.x0());
					gx1 = Math.max(gx1, r.x1());
					gtop = Math.min(gtop, r.top());
				}
				if (squash(gathered.toString()).contains(squash(expected)) && !onLine.isEmpty()) {
					box = new float[] { gx0, gx1, gtop, d.baseline() };
				}
				if (box == null) {
					problems.add(d.key() + ": value not found inside its blank");
					continue;
				}
				for (Run other : before.get(d.page() - 1).runs()) {
					if (overlaps(box, other)) {
						problems.add(d.key() + ": overlaps existing text");
						break;
					}
				}
			}
		}
		catch (IOException ex) {
			throw new UncheckedIOException(ex);
		}
		return problems;
	}

	/**
	 * A date written into a printed "dd / mm / yyyy" pattern: every part is on the page and each one sits in a gap, touching
	 * none of the characters of the original pattern.
	 */
	private static void verifySlashDate(DrawnValue d, String expected, PageGeometry before, PageGeometry after, List<String> problems) {
		String[] parts = expected.split("/");
		for (int i = 0; i < 3; i++) {
			float[] box = d.parts()[i];
			boolean found = false;
			for (Run r : after.runs()) {
				if (Math.abs(r.baseline() - d.baseline()) < 1.5f && r.text().contains(parts[i]) && r.x0() <= box[1] + 1 && r.x1() >= box[0] - 1) {
					found = true;
					break;
				}
			}
			if (!found) {
				problems.add(d.key() + ": date part not found on the page");
				return;
			}
			for (Run r : before.runs()) {
				if (Math.abs(r.baseline() - d.baseline()) > 6f) {
					continue;
				}
				for (int c = 0; c < r.text().length(); c++) {
					char ch = r.text().charAt(c);
					if (ch == ' ' || ch == '_') {
						continue;
					}
					float cx0 = r.xAt(c);
					float cx1 = r.xAt(c + 1);
					if (Math.min(box[1], cx1) - Math.max(box[0], cx0) > 0.5f) {
						problems.add(d.key() + ": overlaps existing text");
						return;
					}
				}
			}
		}
	}

	private static String squash(String s) {
		return s.replaceAll("[\\s_]+", "");
	}

	/**
	 * Underscores and spaces are the blank itself: writing on them is the point, so only real characters count as an obstacle.
	 * Checked character by character, so a value inside the blank of a printed line ("Yo, ____, identificado(a)...") is only
	 * compared with the letters of that line, never with the blank between them.
	 */
	private static boolean overlaps(float[] a, Run b) {
		String t = b.text();
		float h = Math.min(a[3], b.baseline()) - Math.max(a[2], b.top());
		if (h <= 2.5f) {
			return false;
		}
		for (int c = 0; c < t.length(); c++) {
			char ch = t.charAt(c);
			if (ch == '_' || ch == ' ' || ch == '\t') {
				continue;
			}
			float cx1 = c + 1 >= t.length() ? b.x1() : b.xAt(c + 1);
			float w = Math.min(a[1], cx1) - Math.max(a[0], b.xAt(c));
			if (w > 1.5f) {
				return true;
			}
		}
		return false;
	}
}
