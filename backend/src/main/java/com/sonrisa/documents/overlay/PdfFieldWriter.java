package com.sonrisa.documents.overlay;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType0Font;

import com.sonrisa.documents.overlay.FieldValueException.Kind;

/**
 * Writes values onto the base PDF at the located positions. The base PDF is never rebuilt: its content is kept and the
 * values are appended on top, so the layout the clinic delivers is exactly the one the patient sees.
 */
public final class PdfFieldWriter {

	static final float MAX_SIZE = 10f;
	static final float MIN_SIZE = 7f;
	private static final float LIFT = 2.2f;
	private static final String FONT = "/fonts/LiberationSans-Regular.ttf";

	private PdfFieldWriter() {
	}

	/** Result of a successful write: the filled PDF and where each value was drawn (for verification). */
	public record Written(byte[] pdf, List<DrawnValue> drawn) {
	}

	public record DrawnValue(String key, int page, float x0, float x1, float baseline, float size, float[][] parts) {

		public DrawnValue(String key, int page, float x0, float x1, float baseline, float size) {
			this(key, page, x0, x1, baseline, size, null);
		}
	}

	public static Written write(byte[] basePdf, List<FieldPlacement> placements, Map<String, String> values) {
		check(placements, values);
		try (PDDocument doc = Loader.loadPDF(basePdf); InputStream ttf = PdfFieldWriter.class.getResourceAsStream(FONT)) {
			if (ttf == null) {
				throw new IllegalStateException("Bundled font missing.");
			}
			PDType0Font font = PDType0Font.load(doc, ttf, true);
			List<DrawnValue> drawn = new ArrayList<>();
			for (FieldPlacement p : placements) {
				String value = clean(values.get(p.key()));
				if (value.isEmpty()) {
					continue;
				}
				if (p.kind() == FieldPlacement.Kind.SLASH_DATE) {
					drawn.add(writeSlashDate(doc, font, p, value));
					continue;
				}
				float size = fit(font, value, p);
				PDPage page = doc.getPage(p.page() - 1);
				float baselinePdf = page.getMediaBox().getHeight() - p.lineY() + LIFT;
				try (PDPageContentStream cs = new PDPageContentStream(doc, page, PDPageContentStream.AppendMode.APPEND, true, true)) {
					cs.beginText();
					cs.setFont(font, size);
					cs.setNonStrokingColor(0f, 0f, 0f);
					cs.newLineAtOffset(p.x0() + 2f, baselinePdf);
					cs.showText(value);
					cs.endText();
				}
				drawn.add(new DrawnValue(p.key(), p.page(), p.x0() + 2f, p.x0() + 2f + width(font, value, size), p.lineY() - LIFT, size));
			}
			ByteArrayOutputStream out = new ByteArrayOutputStream();
			doc.save(out);
			return new Written(out.toByteArray(), drawn);
		}
		catch (IOException ex) {
			throw new UncheckedIOException(ex);
		}
	}

	/** Writes day, month and year into the gaps of a printed "dd / mm / yyyy" pattern. */
	private static DrawnValue writeSlashDate(PDDocument doc, PDType0Font font, FieldPlacement p, String value) throws IOException {
		String[] parts = value.split("/");
		float baseline = doc.getPage(p.page() - 1).getMediaBox().getHeight() - p.lineY() + LIFT;
		float[][] boxes = new float[3][];
		PDPage page = doc.getPage(p.page() - 1);
		try (PDPageContentStream cs = new PDPageContentStream(doc, page, PDPageContentStream.AppendMode.APPEND, true, true)) {
			for (int i = 0; i < 3; i++) {
				float w = width(font, parts[i], MAX_SIZE);
				float x = p.slots()[i][0] + 1f;
				cs.beginText();
				cs.setFont(font, MAX_SIZE);
				cs.setNonStrokingColor(0f, 0f, 0f);
				cs.newLineAtOffset(x, baseline);
				cs.showText(parts[i]);
				cs.endText();
				boxes[i] = new float[] { x, x + w };
			}
		}
		return new DrawnValue(p.key(), p.page(), boxes[0][0], boxes[2][1], p.lineY() - LIFT, MAX_SIZE, boxes);
	}

	/** True when the value is a {@code dd/MM/yyyy} date whose three parts fit the three gaps. */
	private static void checkSlashDate(PDType0Font font, FieldPlacement p, String value) throws IOException {
		if (!value.matches("\\d{1,2}/\\d{1,2}/\\d{4}")) {
			throw new IllegalStateException("does not fit");
		}
		String[] parts = value.split("/");
		for (int i = 0; i < 3; i++) {
			if (width(font, parts[i], MAX_SIZE) > p.slots()[i][1] - p.slots()[i][0] - 2f) {
				throw new IllegalStateException("does not fit");
			}
		}
	}

	/** Required values present, keys known, every value drawable and fitting: all problems are reported together. */
	static void check(List<FieldPlacement> placements, Map<String, String> values) {
		Set<String> known = new java.util.HashSet<>();
		List<String> missing = new ArrayList<>();
		for (FieldPlacement p : placements) {
			known.add(p.key());
			if (p.spec().required() && clean(values.get(p.key())).isEmpty()) {
				missing.add(p.spec().label().replaceAll("[:：]\\s*$", ""));
			}
		}
		if (!missing.isEmpty()) {
			throw new FieldValueException(Kind.MISSING_REQUIRED, missing);
		}
		List<String> unknown = values.keySet().stream().filter(k -> !known.contains(k)).toList();
		if (!unknown.isEmpty()) {
			throw new FieldValueException(Kind.UNKNOWN_KEY, unknown);
		}
		try (PDDocument scratch = new PDDocument(); InputStream ttf = PdfFieldWriter.class.getResourceAsStream(FONT)) {
			PDType0Font font = PDType0Font.load(scratch, ttf, true);
			List<String> unsupported = new ArrayList<>();
			List<String> tooLong = new ArrayList<>();
			for (FieldPlacement p : placements) {
				String value = clean(values.get(p.key()));
				if (value.isEmpty()) {
					continue;
				}
				try {
					if (p.kind() == FieldPlacement.Kind.SLASH_DATE) {
						checkSlashDate(font, p, value);
					}
					else {
						fit(font, value, p);
					}
				}
				catch (IllegalStateException ex) {
					tooLong.add(p.spec().label().replaceAll("[:：]\\s*$", ""));
				}
				catch (IllegalArgumentException ex) {
					unsupported.add(p.spec().label().replaceAll("[:：]\\s*$", ""));
				}
			}
			if (!unsupported.isEmpty()) {
				throw new FieldValueException(Kind.UNSUPPORTED_CHARACTER, unsupported);
			}
			if (!tooLong.isEmpty()) {
				throw new FieldValueException(Kind.DOES_NOT_FIT, tooLong);
			}
		}
		catch (IOException ex) {
			throw new UncheckedIOException(ex);
		}
	}

	/** Largest size (down to MIN_SIZE) at which the value fits the blank; never truncates. */
	private static float fit(PDType0Font font, String value, FieldPlacement p) throws IOException {
		float available = p.x1() - p.x0() - 4f;
		for (float size = MAX_SIZE; size >= MIN_SIZE - 0.01f; size -= 0.5f) {
			if (width(font, value, size) <= available) {
				return size;
			}
		}
		throw new IllegalStateException("does not fit");
	}

	private static float width(PDType0Font font, String value, float size) throws IOException {
		return font.getStringWidth(value) / 1000f * size;
	}

	private static String clean(String value) {
		return value == null ? "" : value.replaceAll("[\\r\\n\\t]+", " ").trim();
	}
}
