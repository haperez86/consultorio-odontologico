package com.sonrisa.documents.overlay;

import java.awt.geom.Point2D;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import org.apache.pdfbox.contentstream.PDFGraphicsStreamEngine;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.graphics.image.PDImage;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;

import com.sonrisa.documents.overlay.PageGeometry.HLine;
import com.sonrisa.documents.overlay.PageGeometry.Run;

/** Reads where text and horizontal rules are on every page of a PDF produced by the converter. */
public final class GeometryExtractor {

	private GeometryExtractor() {
	}

	public static List<PageGeometry> extract(PDDocument doc) throws IOException {
		List<PageGeometry> pages = new ArrayList<>();
		for (int i = 0; i < doc.getNumberOfPages(); i++) {
			PDPage page = doc.getPage(i);
			float width = page.getMediaBox().getWidth();
			float height = page.getMediaBox().getHeight();
			pages.add(new PageGeometry(i + 1, width, height, runs(doc, i + 1), lines(page, height)));
		}
		return pages;
	}

	private static List<Run> runs(PDDocument doc, int pageNo) throws IOException {
		List<Run> out = new ArrayList<>();
		PDFTextStripper stripper = new PDFTextStripper() {
			@Override
			protected void writeString(String text, List<TextPosition> positions) {
				// The stripper hands over whole visual lines; split them where a wide gap separates blocks (columns, tabs).
				List<TextPosition> current = new ArrayList<>();
				TextPosition previous = null;
				for (TextPosition p : positions) {
					if (previous != null && p.getXDirAdj() - (previous.getXDirAdj() + previous.getWidthDirAdj()) > Math.max(previous.getFontSizeInPt(), 6f)) {
						flush(current, out);
						current = new ArrayList<>();
					}
					current.add(p);
					previous = p;
				}
				flush(current, out);
			}
		};
		stripper.setStartPage(pageNo);
		stripper.setEndPage(pageNo);
		stripper.getText(doc);
		return joinAdjacent(out);
	}

	/** A label written in several styled pieces ("Documento de" + "identidad:") is one run for matching purposes. */
	private static List<Run> joinAdjacent(List<Run> in) {
		List<Run> out = new ArrayList<>();
		for (Run r : in) {
			Run last = out.isEmpty() ? null : out.get(out.size() - 1);
			if (last != null && Math.abs(last.baseline() - r.baseline()) < 0.6f && r.x0() >= last.x1() - 0.5f
					&& r.x0() - last.x1() < Math.max(last.size(), 6f) * 0.6f) {
				boolean space = r.x0() - last.x1() > 0.5f;
				String text = last.text() + (space ? " " : "") + r.text();
				float[] xs = new float[text.length()];
				System.arraycopy(last.charX(), 0, xs, 0, last.text().length());
				int at = last.text().length();
				if (space) {
					xs[at++] = last.x1();
				}
				System.arraycopy(r.charX(), 0, xs, at, r.text().length());
				out.set(out.size() - 1, new Run(text, last.x0(), Math.max(last.x1(), r.x1()), Math.min(last.top(), r.top()), last.baseline(),
						Math.max(last.bottom(), r.bottom()), Math.max(last.size(), r.size()), xs));
			}
			else {
				out.add(r);
			}
		}
		return out;
	}

	private static void flush(List<TextPosition> positions, List<Run> out) {
		if (positions.isEmpty()) {
			return;
		}
		StringBuilder sb = new StringBuilder();
		List<Float> xs = new ArrayList<>();
		float x1 = 0;
		float visibleX1 = 0;
		float top = Float.MAX_VALUE;
		float base = 0;
		float bottom = 0;
		float size = 0;
		for (TextPosition p : positions) {
			String u = p.getUnicode();
			if (!u.isBlank()) {
				visibleX1 = p.getXDirAdj() + p.getWidthDirAdj(); // trailing blanks (underlined tabs) are not text
			}
			for (int k = 0; k < u.length(); k++) {
				sb.append(u.charAt(k));
				xs.add(p.getXDirAdj());
			}
			x1 = Math.max(x1, p.getXDirAdj() + p.getWidthDirAdj());
			base = p.getYDirAdj();
			top = Math.min(top, p.getYDirAdj() - p.getHeightDir());
			bottom = Math.max(bottom, p.getYDirAdj() + p.getHeightDir() * 0.25f);
			size = Math.max(size, p.getFontSizeInPt());
		}
		float[] charX = new float[xs.size()];
		for (int k = 0; k < charX.length; k++) {
			charX[k] = xs.get(k);
		}
		if (sb.toString().isBlank()) {
			return; // spaces/tabs only (an underlined tab): the blank is the drawn line, not text
		}
		// leading blanks (indent, tab) are not content: the run starts at its first visible character
		int lead = 0;
		while (Character.isWhitespace(sb.charAt(lead))) {
			lead++;
		}
		String text = sb.substring(lead).stripTrailing();
		float[] xs2 = java.util.Arrays.copyOfRange(charX, lead, lead + text.length());
		out.add(new Run(text, xs2[0], visibleX1, top, base, bottom, size, xs2));
	}

	private static List<HLine> lines(PDPage page, float height) throws IOException {
		Collector c = new Collector(page, height);
		c.processPage(page);
		// one underline is often emitted as several touching segments: join them
		List<HLine> sorted = new ArrayList<>(c.lines);
		sorted.sort(java.util.Comparator.comparing(HLine::y).thenComparing(HLine::x0));
		List<HLine> merged = new ArrayList<>();
		for (HLine l : sorted) {
			HLine last = merged.isEmpty() ? null : merged.get(merged.size() - 1);
			if (last != null && Math.abs(last.y() - l.y()) < 0.3f && l.x0() <= last.x1() + 1f) {
				merged.set(merged.size() - 1, new HLine(last.x0(), Math.max(last.x1(), l.x1()), last.y()));
			}
			else {
				merged.add(l);
			}
		}
		return merged;
	}

	/** Collects horizontal strokes and thin filled rectangles, ignoring everything else. */
	private static final class Collector extends PDFGraphicsStreamEngine {

		private static final float MIN_LENGTH = 8f;
		private static final float MAX_THICKNESS = 2f;

		final Set<HLine> lines = new LinkedHashSet<>();
		private final float pageHeight;
		private final List<float[]> segments = new ArrayList<>();
		private final List<float[]> rects = new ArrayList<>();
		private float cx;
		private float cy;

		Collector(PDPage page, float pageHeight) {
			super(page);
			this.pageHeight = pageHeight;
		}

		private float flip(float y) {
			return pageHeight - y;
		}

		@Override
		public void appendRectangle(Point2D p0, Point2D p1, Point2D p2, Point2D p3) {
			float minX = (float) Math.min(Math.min(p0.getX(), p1.getX()), Math.min(p2.getX(), p3.getX()));
			float maxX = (float) Math.max(Math.max(p0.getX(), p1.getX()), Math.max(p2.getX(), p3.getX()));
			float minY = (float) Math.min(Math.min(p0.getY(), p1.getY()), Math.min(p2.getY(), p3.getY()));
			float maxY = (float) Math.max(Math.max(p0.getY(), p1.getY()), Math.max(p2.getY(), p3.getY()));
			rects.add(new float[] { minX, maxX, minY, maxY });
		}

		@Override
		public void moveTo(float x, float y) {
			cx = x;
			cy = y;
		}

		@Override
		public void lineTo(float x, float y) {
			segments.add(new float[] { cx, cy, x, y });
			cx = x;
			cy = y;
		}

		@Override
		public void curveTo(float x1, float y1, float x2, float y2, float x3, float y3) {
			cx = x3;
			cy = y3;
		}

		@Override
		public Point2D getCurrentPoint() {
			return new Point2D.Float(cx, cy);
		}

		@Override
		public void closePath() {
		}

		@Override
		public void endPath() {
			clear();
		}

		@Override
		public void strokePath() {
			for (float[] s : segments) {
				if (Math.abs(s[1] - s[3]) < 0.6f && Math.abs(s[0] - s[2]) >= MIN_LENGTH) {
					add(Math.min(s[0], s[2]), Math.max(s[0], s[2]), s[1]);
				}
			}
			for (float[] r : rects) {
				if (r[1] - r[0] >= MIN_LENGTH) {
					add(r[0], r[1], r[2]);
					add(r[0], r[1], r[3]);
				}
			}
			clear();
		}

		@Override
		public void fillPath(int windingRule) {
			for (float[] r : rects) {
				if (r[3] - r[2] <= MAX_THICKNESS && r[1] - r[0] >= MIN_LENGTH) {
					add(r[0], r[1], (r[2] + r[3]) / 2);
				}
			}
			clear();
		}

		@Override
		public void fillAndStrokePath(int windingRule) {
			strokePath();
		}

		@Override
		public void drawImage(PDImage pdImage) {
		}

		@Override
		public void clip(int windingRule) {
		}

		@Override
		public void shadingFill(COSName shadingName) {
		}

		private void add(float x0, float x1, float yPdf) {
			lines.add(new HLine(Math.round(x0 * 10) / 10f, Math.round(x1 * 10) / 10f, Math.round(flip(yPdf) * 10) / 10f));
		}

		private void clear() {
			segments.clear();
			rects.clear();
		}
	}
}
