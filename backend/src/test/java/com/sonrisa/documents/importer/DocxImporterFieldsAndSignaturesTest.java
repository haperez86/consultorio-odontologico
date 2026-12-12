package com.sonrisa.documents.importer;

import static org.assertj.core.api.Assertions.assertThat;

import com.sonrisa.documents.core.DocumentContent.Align;
import com.sonrisa.documents.core.DocumentContent.Block;
import com.sonrisa.documents.core.DocumentContent.ParagraphBlock;
import com.sonrisa.documents.core.DocumentContent.Run;
import com.sonrisa.documents.core.DocumentContent.SignatureBlock;
import com.sonrisa.documents.core.DocumentContent.SignerRole;
import com.sonrisa.documents.core.DocumentContent.TableBlock;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class DocxImporterFieldsAndSignaturesTest {

	private final DocxImporter importer = new DocxImporter();

	private ImportedTemplate importBody(String bodyXml, FieldKeyResolver resolver) {
		return importer.importDocx(DocxBuilder.withBody(bodyXml).build(), resolver);
	}

	private static ParagraphBlock paragraphOf(Run... runs) {
		return new ParagraphBlock(List.of(runs), Align.LEFT, 0f, 0f);
	}

	/** Signature text box as Word writes it: mc:Choice plus a legacy duplicate in mc:Fallback. */
	private static String signatureBox(String... lines) {
		StringBuilder content = new StringBuilder("<w:txbxContent>");
		for (String line : lines) {
			content.append(DocxBuilder.paragraph(line));
		}
		content.append("</w:txbxContent>");
		return "<w:p><w:r><mc:AlternateContent><mc:Choice Requires=\"wps\"><w:drawing><wp:anchor>"
				+ "<wp:extent cx=\"2540000\" cy=\"635000\"/><a:graphic><a:graphicData><wps:wsp><wps:txbx>" + content
				+ "</wps:txbx></wps:wsp></a:graphicData></a:graphic></wp:anchor></w:drawing></mc:Choice>"
				+ "<mc:Fallback><w:pict><v:shape><v:textbox>" + content + "</v:textbox></v:shape></w:pict>"
				+ "</mc:Fallback></mc:AlternateContent></w:r></w:p>";
	}

	@Test
	void signatureBoxIsProcessedOnceDespiteTheFallbackDuplicate() {
		ImportedTemplate result = importBody(DocxBuilder.paragraph("Texto sintetico")
				+ signatureBox("____________________", "Firma del paciente"), label -> Optional.empty());

		assertThat(result.content().body()).containsExactly(paragraphOf(Run.of("Texto sintetico")),
				new SignatureBlock(SignerRole.PATIENT, "Firma del paciente"));
		assertThat(result.signers()).containsExactly(new DetectedSigner(SignerRole.PATIENT, "Firma del paciente", false));
		assertThat(result.fields()).isEmpty();
	}

	@Test
	void infersRolesFromTheCaptionAndReportsOptionalMentions() {
		ImportedTemplate result = importBody(signatureBox("______", "Firma del testigo (opcional)")
				+ signatureBox("______", "FIRMA DEL TESTIGO") + signatureBox("______", "Firma del odontólogo")
				+ signatureBox("______", "Firma del ortodoncista") + signatureBox("______", "Firma del representante legal")
				+ signatureBox("______", "Firma del acudiente") + signatureBox("______", "Firma del profesional")
				+ signatureBox("______", "Firma"), label -> Optional.empty());

		assertThat(result.signers()).containsExactly(
				new DetectedSigner(SignerRole.WITNESS, "Firma del testigo (opcional)", true),
				new DetectedSigner(SignerRole.WITNESS, "FIRMA DEL TESTIGO", false),
				new DetectedSigner(SignerRole.DENTIST, "Firma del odontólogo", false),
				new DetectedSigner(SignerRole.ORTHODONTIST, "Firma del ortodoncista", false),
				new DetectedSigner(SignerRole.LEGAL_REPRESENTATIVE, "Firma del representante legal", false),
				new DetectedSigner(SignerRole.LEGAL_REPRESENTATIVE, "Firma del acudiente", false),
				new DetectedSigner(SignerRole.DENTIST, "Firma del profesional", false),
				new DetectedSigner(SignerRole.PATIENT, "Firma", false));
		assertThat(result.content().body()).hasSize(8).allMatch(b -> b instanceof SignatureBlock);
		assertThat(result.content().body().get(0))
				.isEqualTo(new SignatureBlock(SignerRole.WITNESS, "Firma del testigo (opcional)"));
	}

	@Test
	void textBoxWithoutASignatureIsConvertedLikeNormalContent() {
		String box = "<w:p><w:r><w:drawing><wp:anchor><wp:extent cx=\"635000\" cy=\"635000\"/><a:graphic><a:graphicData>"
				+ "<wps:wsp><wps:txbx><w:txbxContent>" + DocxBuilder.paragraph("Nota sintetica")
				+ "</w:txbxContent></wps:txbx></wps:wsp></a:graphicData></a:graphic></wp:anchor></w:drawing></w:r></w:p>";

		ImportedTemplate result = importBody(box, label -> Optional.empty());

		assertThat(result.content().body()).containsExactly(paragraphOf(Run.of("Nota sintetica")));
		assertThat(result.signers()).isEmpty();
	}

	@Test
	void legacyVmlTextBoxWithoutAlternateContentIsReadOnce() {
		String box = "<w:p><w:r><w:pict><v:shape><v:textbox><w:txbxContent>" + DocxBuilder.paragraph("______")
				+ DocxBuilder.paragraph("Firma del paciente") + "</w:txbxContent></v:textbox></v:shape></w:pict></w:r></w:p>";

		ImportedTemplate result = importBody(box, label -> Optional.empty());

		assertThat(result.content().body()).containsExactly(new SignatureBlock(SignerRole.PATIENT, "Firma del paciente"));
	}

	@Test
	void labelFollowedByUnderscoresBecomesAField() {
		ImportedTemplate result = importBody("<w:p><w:r><w:t>Nombre del paciente:</w:t></w:r><w:r><w:t> ____________</w:t></w:r></w:p>"
				+ "<w:p><w:r><w:t>Ciudad:</w:t></w:r></w:p>" + "<w:p><w:r><w:t>Barrio: ....</w:t></w:r></w:p>",
				label -> Optional.empty());

		assertThat(result.content().body()).containsExactly(
				paragraphOf(Run.of("Nombre del paciente: "), Run.field("nombre_del_paciente")),
				paragraphOf(Run.of("Ciudad: "), Run.field("ciudad")), paragraphOf(Run.of("Barrio: "), Run.field("barrio")));
		assertThat(result.fields()).containsExactly(new DetectedField("nombre_del_paciente", "Nombre del paciente", 0),
				new DetectedField("ciudad", "Ciudad", 1), new DetectedField("barrio", "Barrio", 2));
	}

	@Test
	void resolverKeyOverridesTheSlugAndInvalidKeysAreIgnored() {
		FieldKeyResolver resolver = label -> switch (label) {
			case "Nombre del paciente" -> Optional.of("patient_full_name");
			case "Ciudad" -> Optional.of("Not A Valid Key");
			default -> Optional.empty();
		};

		ImportedTemplate result = importBody(DocxBuilder.paragraph("Nombre del paciente: ______")
				+ DocxBuilder.paragraph("Ciudad: ______"), resolver);

		assertThat(result.content().body()).containsExactly(
				paragraphOf(Run.of("Nombre del paciente: "), Run.field("patient_full_name")),
				paragraphOf(Run.of("Ciudad: "), Run.field("ciudad")));
		assertThat(result.fields()).extracting(DetectedField::key).containsExactly("patient_full_name", "ciudad");
	}

	@Test
	void duplicateLabelsGetNumericSuffixes() {
		ImportedTemplate result = importBody(DocxBuilder.paragraph("Telefono: ____") + DocxBuilder.paragraph("Telefono: ____")
				+ DocxBuilder.paragraph("Telefono: ____"), label -> Optional.empty());

		assertThat(result.fields()).extracting(DetectedField::key).containsExactly("telefono", "telefono_2", "telefono_3");
		assertThat(result.fields()).extracting(DetectedField::label).containsOnly("Telefono");
		assertThat(result.fields()).extracting(DetectedField::position).containsExactly(0, 1, 2);
	}

	@Test
	void slugsAreAsciiSnakeCaseAndNeverStartWithADigit() {
		ImportedTemplate result = importBody(DocxBuilder.paragraph("Año de nacimiento: ____")
				+ DocxBuilder.paragraph("2do apellido: ____"), label -> Optional.empty());

		assertThat(result.fields()).extracting(DetectedField::key).containsExactly("ano_de_nacimiento", "f_2do_apellido");
		assertThat(result.fields()).allSatisfy(f -> assertThat(f.key()).matches("^[a-z][a-z0-9_]{0,59}$"));
	}

	@Test
	void veryLongLabelsStillProduceValidKeysWithRoomForTheSuffix() {
		String label = "Campo " + "extraordinariamente ".repeat(3).trim();
		ImportedTemplate result = importBody(DocxBuilder.paragraph(label + ": ____") + DocxBuilder.paragraph(label + ": ____"),
				l -> Optional.empty());

		assertThat(result.fields()).hasSize(2);
		assertThat(result.fields()).allSatisfy(f -> assertThat(f.key()).matches("^[a-z][a-z0-9_]{0,59}$"));
		assertThat(result.fields().get(1).key()).endsWith("_2").hasSize(60);
	}

	@Test
	void severalLabelsInOneParagraphAndInTableCells() {
		ImportedTemplate result = importBody(DocxBuilder.paragraph("Edad: ____ Peso: ____")
				+ "<w:tbl><w:tr><w:tc>" + DocxBuilder.paragraph("Talla: ______") + "</w:tc><w:tc>"
				+ DocxBuilder.paragraph("Cedula:") + "</w:tc></w:tr></w:tbl>", label -> Optional.empty());

		List<Block> body = result.content().body();
		assertThat(body.get(0)).isEqualTo(paragraphOf(Run.of("Edad: "), Run.field("edad"), Run.of("   Peso: "),
				Run.field("peso")));
		TableBlock table = (TableBlock) body.get(1);
		assertThat(table.rows().get(0).get(0).blocks()).containsExactly(paragraphOf(Run.of("Talla: "), Run.field("talla")));
		assertThat(table.rows().get(0).get(1).blocks()).containsExactly(paragraphOf(Run.of("Cedula: "), Run.field("cedula")));
		assertThat(result.fields()).extracting(DetectedField::key).containsExactly("edad", "peso", "talla", "cedula");
	}

	@Test
	void doesNotInventFieldsForProseOrFilledValues() {
		ImportedTemplate result = importBody(DocxBuilder.paragraph("Texto sintetico: valor ya escrito")
				+ DocxBuilder.paragraph("Texto sintetico sin dos puntos ____") + DocxBuilder.paragraph("10:30"),
				label -> Optional.empty());

		assertThat(result.fields()).isEmpty();
		assertThat(result.content().body()).extracting(b -> ((ParagraphBlock) b).runs().stream()
				.anyMatch(r -> r.fieldKey() != null)).containsOnly(false);
	}

	@Test
	void headerAndFooterTextIsNotScannedForFields() {
		String sect = "<w:sectPr><w:headerReference w:type=\"default\" r:id=\"rIdH\"/></w:sectPr>";
		byte[] docx = DocxBuilder.withBody(DocxBuilder.paragraph("Cuerpo") + sect)
				.part("word/_rels/document.xml.rels", DocxBuilder.relationships("rIdH",
						"http://schemas.openxmlformats.org/officeDocument/2006/relationships/header", "header1.xml"))
				.part("word/header1.xml", "<w:hdr " + DocxBuilder.NAMESPACES
						+ "><w:p><w:r><w:t>Fecha: ____</w:t></w:r></w:p></w:hdr>")
				.build();

		ImportedTemplate result = importer.importDocx(docx, label -> Optional.empty());

		assertThat(result.fields()).isEmpty();
		assertThat(result.content().header()).containsExactly(paragraphOf(Run.of("Fecha: ____")));
	}

	@Test
	void nullResolverIsTreatedAsNoOverrides() {
		ImportedTemplate result = importBody(DocxBuilder.paragraph("Ciudad: ____"), null);

		assertThat(result.fields()).extracting(DetectedField::key).containsExactly("ciudad");
	}
}
