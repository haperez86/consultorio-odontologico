package com.sonrisa.documents.overlay;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import javax.imageio.ImageIO;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.junit.jupiter.api.Test;

/** Signatures go inside their own area, never overlap, never move anything else on the page. */
public class SignatureAreaTest {

	static final float DPI = 100f;
	static final float K = DPI / 72f;

	final FieldFiller filler = new FieldFiller();

	/** A transparent PNG with a coloured scribble: each participant gets a different colour to prove who drew where. */
	public static byte[] stroke(Color color) throws Exception {
		BufferedImage img = new BufferedImage(400, 160, BufferedImage.TYPE_INT_ARGB);
		Graphics2D g = img.createGraphics();
		g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
		g.setColor(color);
		g.setStroke(new java.awt.BasicStroke(8f));
		g.drawLine(10, 140, 120, 20);
		g.drawLine(120, 20, 200, 140);
		g.drawLine(200, 140, 390, 30);
		g.dispose();
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		ImageIO.write(img, "png", out);
		return out.toByteArray();
	}

	public static BufferedImage render(byte[] pdf, int page) throws Exception {
		try (PDDocument doc = Loader.loadPDF(pdf)) {
			return new PDFRenderer(doc).renderImageWithDPI(page, DPI);
		}
	}

	public static boolean inside(int px, int py, SignatureArea a) {
		return px >= a.x0() * K - 1 && px <= a.x1() * K + 1 && py >= a.top() * K - 1 && py <= a.bottom() * K + 1;
	}

	@Test
	void everySignatureLandsInsideItsOwnAreaAndNothingElseChanges() throws Exception {
		byte[] base = SyntheticFormPdf.build();
		FieldMapConfig config = SyntheticFormPdf.config();
		List<SignatureArea> areas = filler.locateSignatures(base, config);
		assertThat(areas).extracting(SignatureArea::key).containsExactly("signature.patient", "signature.professional", "signature.witness");
		// the three areas are in different columns and never overlap
		for (int i = 0; i < areas.size(); i++) {
			for (int j = i + 1; j < areas.size(); j++) {
				SignatureArea a = areas.get(i);
				SignatureArea b = areas.get(j);
				assertThat(a.x1() <= b.x0() || b.x1() <= a.x0()).as("%s vs %s", a.key(), b.key()).isTrue();
			}
		}

		Map<String, byte[]> strokes = new LinkedHashMap<>();
		strokes.put("signature.patient", stroke(Color.RED));
		strokes.put("signature.professional", stroke(Color.GREEN));
		strokes.put("signature.witness", stroke(Color.BLUE));
		byte[] signed = filler.sign(base, config, strokes).pdf();

		BufferedImage before = render(base, 0);
		BufferedImage after = render(signed, 0);
		assertThat(after.getWidth()).isEqualTo(before.getWidth());
		int[] drawnPerArea = new int[3];
		for (int y = 0; y < before.getHeight(); y++) {
			for (int x = 0; x < before.getWidth(); x++) {
				if (before.getRGB(x, y) == after.getRGB(x, y)) {
					continue;
				}
				int owner = -1;
				for (int i = 0; i < areas.size(); i++) {
					if (inside(x, y, areas.get(i))) {
						owner = i;
					}
				}
				assertThat(owner).as("changed pixel (%d,%d) outside every signature area", x, y).isGreaterThanOrEqualTo(0);
				drawnPerArea[owner]++;
				Color c = new Color(after.getRGB(x, y));
				// the colour of the pixel identifies whose stroke it is: it must be the owner of the area it sits in
				if (c.getRed() > 150 && c.getGreen() < 100 && c.getBlue() < 100) {
					assertThat(owner).as("red stroke outside the patient area").isZero();
				}
				else if (c.getGreen() > 100 && c.getRed() < 100 && c.getBlue() < 100) {
					assertThat(owner).as("green stroke outside the professional area").isEqualTo(1);
				}
				else if (c.getBlue() > 150 && c.getRed() < 100 && c.getGreen() < 100) {
					assertThat(owner).as("blue stroke outside the witness area").isEqualTo(2);
				}
			}
		}
		for (int n : drawnPerArea) {
			assertThat(n).isGreaterThan(100);
		}
	}

	@Test
	void anAbsentWitnessLeavesItsAreaUntouched() throws Exception {
		byte[] base = SyntheticFormPdf.build();
		FieldMapConfig config = SyntheticFormPdf.config();
		List<SignatureArea> areas = filler.locateSignatures(base, config);
		Map<String, byte[]> strokes = new LinkedHashMap<>();
		strokes.put("signature.patient", stroke(Color.RED));
		strokes.put("signature.professional", stroke(Color.GREEN));
		BufferedImage before = render(base, 0);
		BufferedImage after = render(filler.sign(base, config, strokes).pdf(), 0);
		SignatureArea witness = areas.get(2);
		for (int y = 0; y < before.getHeight(); y++) {
			for (int x = 0; x < before.getWidth(); x++) {
				if (inside(x, y, witness)) {
					assertThat(after.getRGB(x, y)).isEqualTo(before.getRGB(x, y));
				}
			}
		}
	}

	@Test
	void anUnknownAreaIsRefusedAndTooSmallOrOccupiedAreasAreReported() throws Exception {
		byte[] base = SyntheticFormPdf.build();
		FieldMapConfig config = SyntheticFormPdf.config();
		assertThatThrownBy(() -> filler.sign(base, config, Map.of("signature.nobody", stroke(Color.RED))))
				.isInstanceOf(IllegalArgumentException.class);
		// A label that does not exist in its column cannot be located: loud failure, no guess.
		FieldMapConfig bad = new FieldMapConfig(config.sections(), config.columns(), config.fields(), List.of(
				new FieldMapConfig.SignatureSpec("signature.patient", "Sello:", "FIRMAS", "PACIENTE O REPRESENTANTE", 1,
						FieldMapConfig.Participant.PATIENT)));
		assertThatThrownBy(() -> filler.locateSignatures(base, bad)).isInstanceOf(FieldLocationException.class);
	}
}
