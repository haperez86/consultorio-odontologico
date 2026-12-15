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

/**
 * Marks the printed glyph of every confirmed option. The original page is never rebuilt: the mark is appended on top of
 * the glyph, a thin frame around it with a white cross inside, so "marked" reads as a checked box. The notation is a
 * proposal the clinic must still approve; the position is exact (the glyph of the option) and nothing else is touched.
 */
public final class SelectionMarkWriter {

	/** Frame margin around the glyph, in points. The mark never leaves this box. */
	public static final float MARGIN = 1.5f;

	private SelectionMarkWriter() {
	}

	/** Where a mark was drawn (page coordinates from the top-left), for verification. */
	public record DrawnMark(String key, int page, float x0, float x1, float top, float bottom) {
	}

	public record Written(byte[] pdf, List<DrawnMark> marks) {
	}

	/** The square occupied by the glyph: its width, centred on the text line. */
	static float[] glyphBox(SelectionPlacement p) {
		float side = p.x1() - p.x0();
		float center = (p.top() + p.bottom()) / 2f;
		return new float[] { p.x0(), p.x0() + side, center - side / 2f, center + side / 2f };
	}

	public static Written write(byte[] pdf, List<SelectionPlacement> selected) {
		if (selected.isEmpty()) {
			return new Written(pdf, List.of());
		}
		try (PDDocument doc = Loader.loadPDF(pdf); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
			List<DrawnMark> marks = new ArrayList<>();
			for (SelectionPlacement p : selected) {
				PDPage page = doc.getPage(p.page() - 1);
				float height = page.getMediaBox().getHeight();
				float[] g = glyphBox(p);
				try (PDPageContentStream cs = new PDPageContentStream(doc, page, PDPageContentStream.AppendMode.APPEND, true, true)) {
					float x0 = g[0] - MARGIN;
					float x1 = g[1] + MARGIN;
					float yb = height - (g[3] + MARGIN);
					float yt = height - (g[2] - MARGIN);
					cs.setStrokingColor(0f, 0f, 0f);
					cs.setLineWidth(0.8f);
					cs.addRect(x0, yb, x1 - x0, yt - yb);
					cs.stroke();
					// white cross inside the printed square
					cs.setStrokingColor(1f, 1f, 1f);
					cs.setLineWidth(0.9f);
					float inset = 1.0f;
					cs.moveTo(g[0] + inset, height - (g[2] + inset));
					cs.lineTo(g[1] - inset, height - (g[3] - inset));
					cs.moveTo(g[0] + inset, height - (g[3] - inset));
					cs.lineTo(g[1] - inset, height - (g[2] + inset));
					cs.stroke();
				}
				marks.add(new DrawnMark(p.key(), p.page(), g[0] - MARGIN, g[1] + MARGIN, g[2] - MARGIN, g[3] + MARGIN));
			}
			doc.save(out);
			return new Written(out.toByteArray(), marks);
		}
		catch (IOException ex) {
			throw new UncheckedIOException(ex);
		}
	}
}
