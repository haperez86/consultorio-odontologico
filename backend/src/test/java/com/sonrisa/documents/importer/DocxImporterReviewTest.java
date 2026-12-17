package com.sonrisa.documents.importer;

import static org.assertj.core.api.Assertions.assertThat;

import com.sonrisa.documents.core.DocumentContent.SignerRole;
import com.sonrisa.documents.importer.ImportReview.DetectedSelection;
import com.sonrisa.documents.importer.ImportReview.SignatureBoxAssessment;
import com.sonrisa.documents.importer.ImportReview.SignerSuggestion;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/** Synthetic fixtures for the importer's field, signer, date, selection and signature-geometry rules. No clinic file is used. */
class DocxImporterReviewTest {

	private static final Map<String, String> MANIFEST = Map.of("nombre", "patient_name", "documento", "patient_document",
			"fecha", "document_date", "cuadrante", "quadrant", "arcada", "dental_arch");

	private static final FieldKeyResolver RESOLVER = label -> Optional.ofNullable(
			MANIFEST.get(FieldClassifier.normalize(label).toLowerCase(java.util.Locale.ROOT)));

	private final DocxImporter importer = new DocxImporter();

	private ImportedTemplate imported(String bodyXml) {
		return importer.importDocx(DocxBuilder.withBody(bodyXml).build(), RESOLVER);
	}

	private static String paragraphs(String... lines) {
		StringBuilder sb = new StringBuilder();
		for (String line : lines) {
			sb.append(DocxBuilder.paragraph(line));
		}
		return sb.toString();
	}

	private static List<String> keys(ImportedTemplate t) {
		return t.fields().stream().map(DetectedField::key).toList();
	}

	// ------------------------------------------------------------------ A. fields

	@Test
	void declarationsThatEndInAColonAreNotFields() {
		ImportedTemplate t = imported(paragraphs("Comprendo que debo:", "Entiendo que los beneficios incluyen:",
				"Se me informó que las alternativas son:", "Declaro haber informado al paciente:", "Nombre: ____"));

		assertThat(keys(t)).containsExactly("patient_name");
		assertThat(t.review().notes()).extracting(ImportReview.ReviewItem::code).containsOnly("SENTENCE");
		assertThat(t.review().notes()).hasSize(4);
		// the printed text is untouched
		assertThat(com.sonrisa.documents.importer.PlainLines.of(t.content().body())).contains("Comprendo que debo:");
	}

	@Test
	void theWordFirmaAloneIsNotATextField() {
		ImportedTemplate t = imported(paragraphs("Firma: ____", "Firma del paciente: ____", "Nombre: ____"));

		assertThat(keys(t)).containsExactly("patient_name");
	}

	@Test
	void concatenatedLabelsOnOneLineAreSeparatedAndFirmaStaysPrinted() {
		ImportedTemplate t = imported(paragraphs("Nombre: ____   Documento: ____   Firma: ____"));

		assertThat(keys(t)).containsExactly("patient_name", "patient_document");
		assertThat(PlainLines.of(t.content().body()).get(0)).contains("Firma:");
	}

	@Test
	void checkboxGlyphsNeverEndUpInAKeyAndTheOptionsStayPrinted() {
		ImportedTemplate t = imported(paragraphs("Arcada: ____   ■ Superior ■ Inferior Cuadrante: ____",
				"■ Ortodoncia fija convencional ■ Otro: ____"));

		assertThat(keys(t)).containsExactly("dental_arch", "quadrant", "otro");
		assertThat(keys(t)).noneMatch(k -> k.contains("\u25A0") || k.contains("superior"));
		assertThat(PlainLines.of(t.content().body()).get(0)).contains("■ Superior ■ Inferior Cuadrante");
		assertThat(t.review().fields()).filteredOn(f -> f.key().equals("otro")).allMatch(f -> !f.recognized());
	}

	@Test
	void keysAreUniqueAndRecognisedFieldsAreDistinguishedFromUnrecognisedOnes() {
		ImportedTemplate t = imported(paragraphs("Nombre: ____", "Nombre: ____", "Diente(s) a tratar: ____", "Diente(s) a tratar: ____"));

		assertThat(keys(t)).containsExactly("patient_name", "diente_s_a_tratar", "diente_s_a_tratar_2");
		assertThat(t.review().fields()).extracting(ImportReview.FieldReview::recognized).containsExactly(true, false, false);
	}

	// ------------------------------------------------------------------ C. dates

	@Test
	void dateBlanksInEveryPrintedVariantBecomeDateFields() {
		ImportedTemplate t = imported(paragraphs("Fecha: __/__/____", "Fecha de ingreso:  /  /  ",
				"Fecha de control: DD/MM/AAAA", "Fecha de alta: dd/mm/aa"));

		assertThat(t.review().fields()).extracting(ImportReview.FieldReview::type).containsOnly("DATE");
		assertThat(keys(t)).containsExactly("document_date", "fecha_de_ingreso", "fecha_de_control", "fecha_de_alta");
		assertThat(t.review().dates()).extracting(ImportReview.DetectedDate::format)
				.containsExactly("SEGMENTED_BLANK", "SEGMENTED_BLANK", "PATTERN", "PATTERN");
	}

	@Test
	void aPrePrintedDateIsContentNotABlank() {
		ImportedTemplate t = imported(paragraphs("Fecha: 12/03/2024"));

		assertThat(t.fields()).isEmpty();
		assertThat(t.review().dates()).isEmpty();
	}

	// ------------------------------------------------------------------ D. selections

	@Test
	void authorizeOrNotAuthorizeIsOneSelectionWithoutADefault() {
		ImportedTemplate t = imported(paragraphs("AUTORIZACIÓN PARA REGISTROS CLÍNICOS", "NO AUTORIZO", "AUTORIZO",
				"AUTORIZACIÓN PARA USO ACADÉMICO", "AUTORIZO ■  NO AUTORIZO"));

		assertThat(t.review().selections()).hasSize(2);
		assertThat(t.review().selections()).extracting(DetectedSelection::kind).containsOnly("AUTHORIZATION");
		assertThat(t.review().selections()).extracting(DetectedSelection::label)
				.containsExactly("AUTORIZACIÓN PARA REGISTROS CLÍNICOS", "AUTORIZACIÓN PARA USO ACADÉMICO");
		assertThat(t.review().selections().get(0).options()).containsExactly("NO AUTORIZO", "AUTORIZO");
		assertThat(keys(t)).isEmpty(); // not independent text fields
	}

	@Test
	void upperOrLowerArchIsOneSelection() {
		ImportedTemplate t = imported(paragraphs("Arcada:               ■ Superior            ■ Inferior"));

		assertThat(t.review().selections()).singleElement().satisfies(s -> {
			assertThat(s.kind()).isEqualTo("ARCH");
			assertThat(s.label()).isEqualTo("Arcada");
			assertThat(s.options()).containsExactly("Superior", "Inferior");
		});
	}

	@Test
	void yesNoLinesAreOneSelection() {
		ImportedTemplate t = imported(paragraphs("¿Es alérgico a la anestesia?", "Sí", "No"));

		assertThat(t.review().selections()).singleElement().satisfies(s -> {
			assertThat(s.kind()).isEqualTo("YES_NO");
			assertThat(s.options()).containsExactly("Sí", "No");
		});
	}

	@Test
	void aSingleOptionWordIsNotASelection() {
		assertThat(imported(paragraphs("No")).review().selections()).isEmpty();
	}

	// ------------------------------------------------------------------ B. signers

	private static String cell(String... lines) {
		return "<w:tc><w:tcPr><w:tcW w:w=\"3000\" w:type=\"dxa\"/></w:tcPr>" + paragraphs(lines) + "</w:tc>";
	}

	private static String table(String... rows) {
		StringBuilder sb = new StringBuilder("<w:tbl><w:tblPr/><w:tblGrid><w:gridCol w:w=\"3000\"/><w:gridCol w:w=\"3000\"/>"
				+ "<w:gridCol w:w=\"3000\"/></w:tblGrid>");
		for (String row : rows) {
			sb.append("<w:tr>").append(row).append("</w:tr>");
		}
		return sb.append("</w:tbl>").toString();
	}

	private ImportedTemplate pediatric() {
		return imported(paragraphs("DATOS DEL PACIENTE", "Nombre: ____") + table(
				cell("PADRE MADRE O REPRESENTANTE LEGAL") + cell("ODONTÓLOGO TRATANTE") + cell("TESTIGO (OPCIONAL)"),
				cell("Nombre: ____") + cell("Nombre: ____") + cell("Nombre: ____"),
				cell("Documento: ____") + cell("Registro profesional: ____") + cell("Documento: ____"),
				cell("Firma: ") + cell("Firma: ") + cell("Firma: ")));
	}

	@Test
	void pediatricRepresentativeDentistAndWitnessAreSeparateSignersAndNobodyIsAssumedToBeThePatient() {
		List<SignerSuggestion> signers = pediatric().review().signers();

		assertThat(signers).extracting(SignerSuggestion::role).containsExactlyInAnyOrder(SignerRole.LEGAL_REPRESENTATIVE,
				SignerRole.DENTIST, SignerRole.WITNESS);
		assertThat(signers).noneMatch(s -> s.role() == SignerRole.PATIENT);
		assertThat(signers).filteredOn(s -> s.role() == SignerRole.WITNESS).allMatch(SignerSuggestion::optionalMention);
	}

	@Test
	void theNameUnderEachSignerBelongsToThatSignerAndNotToThePatient() {
		ImportedTemplate t = pediatric();

		assertThat(keys(t)).contains("patient_name", "representative_name", "dentist_name", "witness_name",
				"representative_document", "witness_document");
		assertThat(keys(t).stream().filter(k -> k.equals("patient_name"))).hasSize(1);
	}

	@Test
	void witnessIsIdentifiedWithoutImposingObligation() {
		SignerSuggestion witness = pediatric().review().signers().stream().filter(s -> s.role() == SignerRole.WITNESS)
				.findFirst().orElseThrow();

		assertThat(witness.optionalMention()).isTrue(); // only what is printed: the clinic decides whether it is required
		assertThat(pediatric().signers()).isEmpty(); // nothing was turned into a signature block or a mandatory signer
	}

	@Test
	void patientOrRepresentativeHeadingIsAnAmbiguousSuggestion() {
		ImportedTemplate t = imported(paragraphs("PACIENTE O REPRESENTANTE LEGAL", "Nombre: ____", "Firma: "));

		assertThat(t.review().signers()).singleElement().satisfies(s -> {
			assertThat(s.role()).isEqualTo(SignerRole.PATIENT);
			assertThat(s.alternative()).isEqualTo(SignerRole.LEGAL_REPRESENTATIVE);
			assertThat(s.confident()).isFalse();
		});
	}

	@Test
	void concatenatedIdentifierLabelsInASignatureBoxAreNotTheSignerTitle() {
		ImportedTemplate t = imported(paragraphs("ODONTÓLOGO TRATANTE") + signatureBox("", 8000000, 800000,
				"Nombre:", "Registro profesional:", "Firma:", "Fecha: / /"));

		assertThat(t.content().body()).anySatisfy(b -> assertThat(b).isEqualTo(
				new com.sonrisa.documents.core.DocumentContent.SignatureBlock(SignerRole.DENTIST, "ODONTÓLOGO TRATANTE")));
		assertThat(t.signers()).singleElement().satisfies(s -> assertThat(s.label()).doesNotContain("Nombre", "Registro"));
		assertThat(t.review().notes()).anySatisfy(n -> {
			assertThat(n.code()).isEqualTo("SIGNATURE_IDENTIFIERS");
			assertThat(n.text()).contains("Nombre").contains("Registro profesional").contains("Fecha");
		});
	}

	@Test
	void aBoxTitledFirmasIsASectionTitleNotASigner() {
		ImportedTemplate t = imported(signatureBox("FIRMAS", 6858000, 304800, null));

		assertThat(t.signers()).isEmpty();
		assertThat(t.review().signatureBoxes()).isEmpty();
	}

	// ------------------------------------------------------------------ E. geometry of signature boxes

	/** A signature text box with a declared extent (EMU); {@code lines} are its paragraphs, an empty string meaning the rule. */
	private static String signatureBox(String title, long cx, long cy, String... lines) {
		StringBuilder content = new StringBuilder("<w:txbxContent>");
		if (!title.isEmpty()) {
			content.append(paragraphXml(title, 20));
		}
		if (lines != null) {
			content.append(paragraphXml("____________", 20));
			for (String line : lines) {
				content.append(paragraphXml(line, 20));
			}
		}
		content.append("</w:txbxContent>");
		String extent = cx > 0 ? "<wp:extent cx=\"" + cx + "\" cy=\"" + cy + "\"/>" : "";
		return "<w:p><w:r><w:drawing><wp:anchor>" + extent + "<a:graphic><a:graphicData><wps:wsp><wps:txbx>" + content
				+ "</wps:txbx></wps:wsp></a:graphicData></a:graphic></wp:anchor></w:drawing></w:r></w:p>";
	}

	private static String paragraphXml(String text, int halfPoints) {
		return "<w:p><w:r><w:rPr><w:sz w:val=\"" + halfPoints + "\"/></w:rPr><w:t>" + text + "</w:t></w:r></w:p>";
	}

	private SignatureBoxAssessment assessed(String box) {
		return imported(box).review().signatureBoxes().get(0);
	}

	@Test
	void aBoxWithNoMeasurableSpaceGoesToManualReviewWithoutAnInventedSize() {
		SignatureBoxAssessment a = assessed(signatureBox("Firma del paciente", 0, 0, (String[]) null));

		assertThat(a.status()).isEqualTo("MANUAL_REVIEW");
		assertThat(a.widthPt()).isNull();
		assertThat(a.freeHeightPt()).isNull();
	}

	@Test
	void aBoxSmallerThanTheMinimumIsInsufficient() {
		// 50 x 20 pt
		SignatureBoxAssessment a = assessed(signatureBox("Firma del paciente", 50 * 12700L, 20 * 12700L, (String[]) null));

		assertThat(a.status()).isEqualTo("INSUFFICIENT");
	}

	@Test
	void textThatOccupiesTheBoxLeavesNoCompatibleArea() {
		// 200 x 40 pt with 3 lines of 12 pt text leaves about 4 pt
		SignatureBoxAssessment a = assessed(signatureBox("Firma del paciente", 200 * 12700L, 40 * 12700L, "Nombre:", "Documento:"));

		assertThat(a.status()).isEqualTo("OCCUPIED");
		assertThat(a.freeHeightPt()).isLessThan(24f);
	}

	@Test
	void aBoxWithEnoughFreeRoomIsOnlyPlausibleUntilTheRenderedPageConfirmsIt() {
		// 200 x 90 pt with a single caption line
		SignatureBoxAssessment a = assessed(signatureBox("Firma del paciente", 200 * 12700L, 90 * 12700L, (String[]) null));

		assertThat(a.status()).isEqualTo("PLAUSIBLE");
		assertThat(a.widthPt()).isEqualTo(200f);
		assertThat(a.freeHeightPt()).isGreaterThanOrEqualTo(24f);
	}

	@Test
	void aBoxWithoutDeclaredFontSizeCannotBeMeasuredAndGoesToManualReview() {
		String box = "<w:p><w:r><w:drawing><wp:anchor><wp:extent cx=\"2540000\" cy=\"1270000\"/><a:graphic><a:graphicData><wps:wsp>"
				+ "<wps:txbx><w:txbxContent>" + DocxBuilder.paragraph("____________") + DocxBuilder.paragraph("Firma del paciente")
				+ "</w:txbxContent></wps:txbx></wps:wsp></a:graphicData></a:graphic></wp:anchor></w:drawing></w:r></w:p>";

		assertThat(assessed(box).status()).isEqualTo("MANUAL_REVIEW");
	}
}
