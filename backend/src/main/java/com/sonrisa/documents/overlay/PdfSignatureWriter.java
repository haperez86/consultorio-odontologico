package com.sonrisa.documents.overlay;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType0Font;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;

/**
 * Places each participant's signature image inside its own area of the PDF, keeping the image proportions. Nothing else
 * on the page is touched. Every signature lands in the area of its participant, so two signatures can never overlap.
 */
public final class PdfSignatureWriter {

	private static final float PAD = 2f;

	private PdfSignatureWriter() {
	}

	/**
	 * @param png the stroke captured on screen (PNG, transparent background), or null for a text mark
	 * @param lines text mark used when the participant signed with an authenticated session and drew no stroke
	 */
	public record Stamp(SignatureArea area, byte[] png, List<String> lines) {

		public Stamp(SignatureArea area, byte[] png) {
			this(area, png, List.of());
		}

		public static Stamp text(SignatureArea area, List<String> lines) {
			return new Stamp(area, null, lines);
		}
	}

	/** Where a signature was drawn, in points with the origin at the top-left; always inside its area. */
	public record Placed(String key, int page, float x0, float x1, float top, float bottom) {
	}

	public record Written(byte[] pdf, List<Placed> placed) {
	}

	private static Placed drawText(PDDocument doc, PDType0Font font, SignatureArea a, List<String> lines) throws IOException {
		float availW = a.width() - 2 * PAD;
		float size = 7f;
		while (size >= 4.5f) {
			float widest = 0;
			for (String l : lines) {
				widest = Math.max(widest, font.getStringWidth(l) / 1000f * size);
			}
			if (widest <= availW && lines.size() * size * 1.25f <= a.height() - 2 * PAD) {
				break;
			}
			size -= 0.5f;
		}
		if (size < 4.5f) {
			throw new IllegalStateException("The electronic signature mark does not fit its area.");
		}
		float lineH = size * 1.25f;
		float block = lines.size() * lineH;
		float yTop = a.top() + PAD + (a.height() - 2 * PAD - block) / 2f;
		float maxW = 0;
		PDPage page = doc.getPage(a.page() - 1);
		try (PDPageContentStream cs = new PDPageContentStream(doc, page, PDPageContentStream.AppendMode.APPEND, true, true)) {
			cs.setNonStrokingColor(0.15f, 0.15f, 0.15f);
			for (int i = 0; i < lines.size(); i++) {
				float w = font.getStringWidth(lines.get(i)) / 1000f * size;
				maxW = Math.max(maxW, w);
				cs.beginText();
				cs.setFont(font, size);
				cs.newLineAtOffset(a.x0() + PAD, page.getMediaBox().getHeight() - (yTop + (i + 1) * lineH - (lineH - size)));
				cs.showText(lines.get(i));
				cs.endText();
			}
		}
		return new Placed(a.key(), a.page(), a.x0() + PAD, a.x0() + PAD + maxW, yTop, yTop + block);
	}

	public static Written write(byte[] pdf, List<Stamp> stamps) {
		if (stamps.isEmpty()) {
			return new Written(pdf, List.of());
		}
		try (PDDocument doc = Loader.loadPDF(pdf)) {
			List<Placed> placed = new ArrayList<>();
			PDType0Font font = null;
			for (Stamp s : stamps) {
				SignatureArea a = s.area();
				if (s.png() == null) {
					if (font == null) {
						try (java.io.InputStream ttf = PdfSignatureWriter.class.getResourceAsStream("/fonts/LiberationSans-Regular.ttf")) {
							font = PDType0Font.load(doc, ttf, true);
						}
					}
					placed.add(drawText(doc, font, a, s.lines()));
					continue;
				}
				PDImageXObject image = PDImageXObject.createFromByteArray(doc, s.png(), a.key());
				float availW = a.width() - 2 * PAD;
				float availH = a.height() - 2 * PAD;
				float scale = Math.min(availW / image.getWidth(), availH / image.getHeight());
				float w = image.getWidth() * scale;
				float h = image.getHeight() * scale;
				float x = a.x0() + PAD + (availW - w) / 2f;
				float yTop = a.top() + PAD + (availH - h) / 2f; // from the top of the page
				PDPage page = doc.getPage(a.page() - 1);
				float yPdf = page.getMediaBox().getHeight() - yTop - h;
				try (PDPageContentStream cs = new PDPageContentStream(doc, page, PDPageContentStream.AppendMode.APPEND, true, true)) {
					cs.drawImage(image, x, yPdf, w, h);
				}
				placed.add(new Placed(a.key(), a.page(), x, x + w, yTop, yTop + h));
			}
			ByteArrayOutputStream out = new ByteArrayOutputStream();
			doc.save(out);
			return new Written(out.toByteArray(), placed);
		}
		catch (IOException ex) {
			throw new UncheckedIOException(ex);
		}
	}
}
