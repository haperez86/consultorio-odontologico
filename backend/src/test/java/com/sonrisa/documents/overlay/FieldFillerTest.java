package com.sonrisa.documents.overlay;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.junit.jupiter.api.Test;


class FieldFillerTest {

	private final FieldFiller filler = new FieldFiller();
	private final byte[] base = SyntheticFormPdf.build();
	private final FieldMapConfig config = SyntheticFormPdf.config();

	private static Map<String, String> allValues() {
		Map<String, String> v = new LinkedHashMap<>();
		v.put("patient.name", "PACIENTE_PRUEBA Núñez");
		v.put("patient.document", "PACIENTE_DOC_1");
		v.put("patient.phone", "PACIENTE_TEL");
		v.put("professional.name", "ODONTOLOGO_PRUEBA");
		v.put("professional.registry", "ODONTOLOGO_RP");
		v.put("sign.patient.name", "PACIENTE_FIRMA");
		v.put("sign.patient.document", "PACIENTE_DF");
		v.put("sign.professional.name", "ODONTOLOGO_FIRMA");
		v.put("sign.professional.document", "ODONTOLOGO_DF");
		v.put("sign.witness.name", "TESTIGO_FIRMA");
		v.put("sign.witness.document", "TESTIGO_DF");
		return v;
	}

	/** A rule drawn for the first label, close enough above the second one to look like its blank too. */
	private static byte[] stackedLabels(String secondLine) throws IOException {
		try (PDDocument doc = new PDDocument(); var out = new java.io.ByteArrayOutputStream()) {
			var page = new org.apache.pdfbox.pdmodel.PDPage(org.apache.pdfbox.pdmodel.common.PDRectangle.LETTER);
			doc.addPage(page);
			try (var cs = new org.apache.pdfbox.pdmodel.PDPageContentStream(doc, page)) {
				SyntheticFormPdf.text(cs, SyntheticFormPdf.F, 9, 60, 130, "Nombre completo:");
				SyntheticFormPdf.hline(cs, 250, 500, 141);
				SyntheticFormPdf.text(cs, SyntheticFormPdf.F, 9, 60, 150, secondLine);
			}
			doc.save(out);
			return out.toByteArray();
		}
	}

	private static FieldMapConfig stackedConfig() {
		var name = new FieldMapConfig.FieldSpec("patient.name", "Nombre completo:", null, null, 1,
				FieldMapConfig.Participant.PATIENT, FieldMapConfig.Source.PATIENT, true);
		var document = new FieldMapConfig.FieldSpec("patient.document", "Documento:", null, null, 1,
				FieldMapConfig.Participant.PATIENT, FieldMapConfig.Source.PATIENT, true);
		return new FieldMapConfig(List.of(), List.of(), List.of(name, document), List.of());
	}

	@Test
	void theFieldsOwnUnderscoresWinOverAFartherRuleOfTheRowAbove() throws IOException {
		List<FieldPlacement> p = filler.locate(stackedLabels("Documento: ______________________________"), stackedConfig());
		assertThat(p.get(0).kind()).isEqualTo(FieldPlacement.Kind.LINE);
		assertThat(p.get(0).lineY()).isEqualTo(141f);
		assertThat(p.get(1).kind()).isEqualTo(FieldPlacement.Kind.UNDERSCORES);
	}

	@Test
	void twoValuesOnTheSameBlankAreRejectedInsteadOfPrintedOnTopOfEachOther() throws IOException {
		byte[] form = stackedLabels("Documento:");
		assertThatThrownBy(() -> filler.fill(form, stackedConfig(), Map.of("patient.name", "Paciente Ficticio", "patient.document", "CC 1")))
				.isInstanceOf(IllegalStateException.class).hasMessageContaining("overlaps another value");
	}

	@Test
	void locatesEveryBlankByContextEvenWhenLabelsRepeat() {
		List<FieldPlacement> p = filler.locate(base, config);
		Map<String, FieldPlacement> byKey = new LinkedHashMap<>();
		p.forEach(x -> byKey.put(x.key(), x));
		assertThat(byKey.get("patient.name").kind()).isEqualTo(FieldPlacement.Kind.LINE);
		assertThat(byKey.get("patient.name").x0()).isBetween(200f, 215f);
		assertThat(byKey.get("patient.name").lineY()).isEqualTo(127f);
		assertThat(byKey.get("patient.phone").kind()).isEqualTo(FieldPlacement.Kind.UNDERSCORES);
		// "Nombre:" exists five times; each key lands in its own column / section
		assertThat(byKey.get("professional.name").lineY()).isEqualTo(237f);
		assertThat(byKey.get("sign.patient.name").x0()).isBetween(85f, 100f);
		assertThat(byKey.get("sign.professional.name").x0()).isBetween(265f, 280f);
		assertThat(byKey.get("sign.witness.name").x0()).isBetween(445f, 460f);
		assertThat(byKey.get("sign.witness.name").x1()).isLessThanOrEqualTo(560f);
	}

	@Test
	void fillsInPlaceKeepingEveryOtherPixelOfTheOriginal() throws IOException {
		FieldFiller.Filled out = filler.fill(base, config, allValues());
		try (PDDocument a = Loader.loadPDF(base); PDDocument b = Loader.loadPDF(out.pdf())) {
			assertThat(b.getNumberOfPages()).isEqualTo(a.getNumberOfPages());
			BufferedImage ia = new PDFRenderer(a).renderImageWithDPI(0, 72);
			BufferedImage ib = new PDFRenderer(b).renderImageWithDPI(0, 72);
			int changedOutside = 0;
			for (int y = 0; y < ia.getHeight(); y++) {
				for (int x = 0; x < ia.getWidth(); x++) {
					if (ia.getRGB(x, y) != ib.getRGB(x, y) && !insideAnyValue(out, x, y)) {
						changedOutside++;
					}
				}
			}
			assertThat(changedOutside).as("pixels changed outside the written values").isZero();
		}
	}

	private static boolean insideAnyValue(FieldFiller.Filled out, int x, int y) {
		return out.drawn().stream().anyMatch(d -> x >= d.x0() - 2 && x <= d.x1() + 2 && y >= d.baseline() - d.size() && y <= d.baseline() + 4);
	}

	@Test
	void repeatedLabelsNeverCrossContaminate() throws IOException {
		FieldFiller.Filled out = filler.fill(base, config, allValues());
		try (PDDocument doc = Loader.loadPDF(out.pdf())) {
			List<PageGeometry.Run> runs = GeometryExtractor.extract(doc).get(0).runs();
			assertThat(columnOf(runs, "PACIENTE_FIRMA")).isLessThan(230f);
			assertThat(columnOf(runs, "ODONTOLOGO_FIRMA")).isBetween(230f, 410f);
			assertThat(columnOf(runs, "TESTIGO_FIRMA")).isGreaterThanOrEqualTo(410f);
			assertThat(yOf(runs, "PACIENTE_PRUEBA")).isLessThan(200f);
			assertThat(yOf(runs, "ODONTOLOGO_PRUEBA")).isBetween(210f, 300f);
		}
	}

	private static float columnOf(List<PageGeometry.Run> runs, String token) {
		return runs.stream().filter(r -> r.text().contains(token)).findFirst().orElseThrow().x0();
	}

	private static float yOf(List<PageGeometry.Run> runs, String token) {
		return runs.stream().filter(r -> r.text().contains(token)).findFirst().orElseThrow().baseline();
	}

	@Test
	void emptyOptionalFieldsLeaveNoResidue() throws IOException {
		Map<String, String> v = allValues();
		v.remove("sign.witness.name");
		v.remove("sign.witness.document");
		v.remove("patient.phone");
		FieldFiller.Filled out = filler.fill(base, config, v);
		try (PDDocument doc = Loader.loadPDF(out.pdf())) {
			String text = new org.apache.pdfbox.text.PDFTextStripper().getText(doc);
			assertThat(text).doesNotContain("TESTIGO_").doesNotContain("PACIENTE_TEL");
		}
		assertThat(out.drawn()).extracting(PdfFieldWriter.DrawnValue::key).doesNotContain("sign.witness.name");
	}

	@Test
	void missingRequiredValuesAreListedAndNothingIsWritten() {
		Map<String, String> v = allValues();
		v.put("patient.document", "  ");
		v.remove("professional.registry");
		assertThatThrownBy(() -> filler.fill(base, config, v)).isInstanceOfSatisfying(FieldValueException.class, e -> {
			assertThat(e.kind()).isEqualTo(FieldValueException.Kind.MISSING_REQUIRED);
			assertThat(e.fields()).containsExactlyInAnyOrder("Documento de identidad", "Registro profesional");
		});
	}

	@Test
	void aValueThatDoesNotFitIsRejectedInsteadOfTruncated() {
		Map<String, String> v = allValues();
		v.put("sign.witness.name", "TESTIGO_".repeat(30));
		assertThatThrownBy(() -> filler.fill(base, config, v)).isInstanceOfSatisfying(FieldValueException.class,
				e -> assertThat(e.kind()).isEqualTo(FieldValueException.Kind.DOES_NOT_FIT));
	}

	@Test
	void aLongButFittingValueShrinksTheFont() {
		Map<String, String> v = allValues();
		v.put("sign.patient.name", "María Núñez-Peña O'Brien");
		FieldFiller.Filled out = filler.fill(base, config, v);
		var d = out.drawn().stream().filter(x -> x.key().equals("sign.patient.name")).findFirst().orElseThrow();
		assertThat(d.size()).isLessThan(PdfFieldWriter.MAX_SIZE).isGreaterThanOrEqualTo(PdfFieldWriter.MIN_SIZE);
	}

	@Test
	void unknownKeysAndUndrawableCharactersAreRejected() {
		Map<String, String> v = allValues();
		v.put("patient.shoe_size", "42");
		assertThatThrownBy(() -> filler.fill(base, config, v)).isInstanceOfSatisfying(FieldValueException.class,
				e -> assertThat(e.kind()).isEqualTo(FieldValueException.Kind.UNKNOWN_KEY));
		Map<String, String> w = allValues();
		w.put("patient.name", "日本語");
		assertThatThrownBy(() -> filler.fill(base, config, w)).isInstanceOfSatisfying(FieldValueException.class,
				e -> assertThat(e.kind()).isEqualTo(FieldValueException.Kind.UNSUPPORTED_CHARACTER));
	}

	@Test
	void aFieldThatCannotBeFoundFailsLoudly() {
		FieldMapConfig bad = new FieldMapConfig(config.sections(), config.columns(), List.of(
				new FieldMapConfig.FieldSpec("x.y", "Etiqueta inexistente:", "FIRMAS", null, 1,
						FieldMapConfig.Participant.PATIENT, FieldMapConfig.Source.MANUAL, false)));
		assertThatThrownBy(() -> filler.locate(base, bad)).isInstanceOf(FieldLocationException.class);
	}
}
