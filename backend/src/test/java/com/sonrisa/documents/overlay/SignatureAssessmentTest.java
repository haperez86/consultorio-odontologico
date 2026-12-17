package com.sonrisa.documents.overlay;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sonrisa.documents.overlay.FieldMapConfig.Participant;
import com.sonrisa.documents.overlay.FieldMapConfig.SignatureSpec;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.List;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.junit.jupiter.api.Test;

/**
 * The page decides whether a signature fits: free area is compatible, a too-small or text-occupied area is not, and an
 * area that cannot be located or measured is sent to manual review instead of getting an invented size.
 */
class SignatureAssessmentTest {

	private static final PDType1Font F = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
	private static final PDType1Font B = new PDType1Font(Standard14Fonts.FontName.HELVETICA_BOLD);
	private final FieldFiller filler = new FieldFiller();

	private static final SignatureSpec PATIENT = new SignatureSpec("signature.patient", "Firma:", "FIRMAS",
			"PACIENTE O REPRESENTANTE", 1, Participant.PATIENT);

	private static FieldMapConfig config(SignatureSpec spec) {
		return new FieldMapConfig(List.of("FIRMAS"), List.of("PACIENTE O REPRESENTANTE"), List.of(), List.of(spec));
	}

	@FunctionalInterface
	private interface Page {
		void draw(PDPageContentStream cs) throws IOException;
	}

	private static void text(PDPageContentStream cs, PDType1Font font, float size, float x, float yFromTop, String t) throws IOException {
		cs.beginText();
		cs.setFont(font, size);
		cs.newLineAtOffset(x, PDRectangle.LETTER.getHeight() - yFromTop);
		cs.showText(t);
		cs.endText();
	}

	private static void hline(PDPageContentStream cs, float x0, float x1, float yFromTop) throws IOException {
		cs.setLineWidth(0.5f);
		cs.moveTo(x0, PDRectangle.LETTER.getHeight() - yFromTop);
		cs.lineTo(x1, PDRectangle.LETTER.getHeight() - yFromTop);
		cs.stroke();
	}

	private static byte[] pdf(Page extra) {
		try (PDDocument doc = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
			PDPage page = new PDPage(PDRectangle.LETTER);
			doc.addPage(page);
			try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
				text(cs, B, 11, 60, 320, "FIRMAS");
				text(cs, B, 8, 50, 345, "PACIENTE O REPRESENTANTE LEGAL");
				text(cs, F, 8, 50, 370, "Nombre:");
				hline(cs, 90, 200, 372);
				text(cs, F, 8, 50, 425, "Firma:");
				extra.draw(cs);
			}
			doc.save(out);
			return out.toByteArray();
		}
		catch (IOException ex) {
			throw new UncheckedIOException(ex);
		}
	}

	@Test
	void aFreeAreaIsCompatibleAndItsMeasuredSizeIsReported() {
		byte[] base = pdf(cs -> hline(cs, 80, 200, 440));

		SignatureAssessment a = filler.assessSignatures(base, config(PATIENT)).get(0);

		assertThat(a.status()).isEqualTo("COMPATIBLE");
		assertThat(a.widthPt()).isGreaterThanOrEqualTo(SignatureArea.MIN_WIDTH);
		assertThat(a.heightPt()).isGreaterThanOrEqualTo(SignatureArea.MIN_HEIGHT);
		assertThat(filler.locateSignatures(base, config(PATIENT))).hasSize(1); // the strict API accepts it
	}

	@Test
	void anAreaSmallerThanTheMinimumIsNotCompatible() {
		// a rule just above the label squeezes the band between the rules to a few points
		byte[] base = pdf(cs -> {
			hline(cs, 40, 200, 412);
			hline(cs, 80, 200, 428);
		});

		SignatureAssessment a = filler.assessSignatures(base, config(PATIENT)).get(0);

		assertThat(a.status()).isEqualTo("INSUFFICIENT");
		assertThat(a.heightPt()).isLessThan(SignatureArea.MIN_HEIGHT);
		assertThat(a.reason()).contains("at least 60 x 24 pt");
		assertThatThrownBy(() -> filler.locateSignatures(base, config(PATIENT))).isInstanceOf(FieldLocationException.class)
				.hasMessageContaining("at least 60 x 24 pt");
	}

	@Test
	void textInsideTheAreaMakesItOccupiedAndSaysWhatOccupiesIt() {
		byte[] base = pdf(cs -> {
			hline(cs, 80, 200, 440);
			text(cs, F, 8, 100, 410, "Fecha: __/__/____");
		});

		SignatureAssessment a = filler.assessSignatures(base, config(PATIENT)).get(0);

		assertThat(a.status()).isEqualTo("OCCUPIED");
		assertThat(a.occupiedBy()).containsExactly("DATE");
		assertThat(a.compatible()).isFalse();
		assertThatThrownBy(() -> filler.locateSignatures(base, config(PATIENT))).hasMessageContaining("not empty");
	}

	@Test
	void identifierTextInTheAreaIsToldApartFromADate() {
		byte[] base = pdf(cs -> {
			hline(cs, 80, 200, 440);
			text(cs, F, 8, 100, 410, "Documento: 123");
		});

		assertThat(filler.assessSignatures(base, config(PATIENT)).get(0).occupiedBy()).containsExactly("IDENTIFIER");
	}

	@Test
	void anAreaThatCannotBeLocatedGoesToManualReviewWithoutASize() {
		byte[] base = pdf(cs -> hline(cs, 80, 200, 440));
		SignatureSpec missing = new SignatureSpec("signature.patient", "Sello:", "FIRMAS", "PACIENTE O REPRESENTANTE", 1,
				Participant.PATIENT);

		SignatureAssessment a = filler.assessSignatures(base, config(missing)).get(0);

		assertThat(a.status()).isEqualTo("MANUAL_REVIEW");
		assertThat(a.widthPt()).isNull();
		assertThat(a.heightPt()).isNull();
		assertThatThrownBy(() -> filler.locateSignatures(base, config(missing))).isInstanceOf(FieldLocationException.class);
	}

	@Test
	void everyAreaIsReportedEvenWhenOneFails() {
		byte[] base = pdf(cs -> hline(cs, 80, 200, 440));
		SignatureSpec missing = new SignatureSpec("signature.witness", "Sello:", "FIRMAS", "PACIENTE O REPRESENTANTE", 1,
				Participant.WITNESS);
		FieldMapConfig both = new FieldMapConfig(List.of("FIRMAS"), List.of("PACIENTE O REPRESENTANTE"), List.of(),
				List.of(PATIENT, missing));

		assertThat(filler.assessSignatures(base, both)).extracting(SignatureAssessment::status)
				.containsExactly("COMPATIBLE", "MANUAL_REVIEW");
	}
}
