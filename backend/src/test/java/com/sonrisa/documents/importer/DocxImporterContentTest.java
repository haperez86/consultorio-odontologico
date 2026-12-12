package com.sonrisa.documents.importer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sonrisa.documents.core.DocumentContent;
import com.sonrisa.documents.core.DocumentContent.Align;
import com.sonrisa.documents.core.DocumentContent.Block;
import com.sonrisa.documents.core.DocumentContent.Cell;
import com.sonrisa.documents.core.DocumentContent.ControlTarget;
import com.sonrisa.documents.core.DocumentContent.ImageBlock;
import com.sonrisa.documents.core.DocumentContent.PageBreakBlock;
import com.sonrisa.documents.core.DocumentContent.PageSpec;
import com.sonrisa.documents.core.DocumentContent.ParagraphBlock;
import com.sonrisa.documents.core.DocumentContent.Run;
import com.sonrisa.documents.core.DocumentContent.SessionControlBlock;
import com.sonrisa.documents.core.DocumentContent.TableBlock;
import com.sonrisa.documents.importer.InvalidDocxException.Reason;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class DocxImporterContentTest {

	private static final String IMAGE_TYPE = "http://schemas.openxmlformats.org/officeDocument/2006/relationships/image";
	private static final String HEADER_TYPE = "http://schemas.openxmlformats.org/officeDocument/2006/relationships/header";
	private static final String FOOTER_TYPE = "http://schemas.openxmlformats.org/officeDocument/2006/relationships/footer";

	private final DocxImporter importer = new DocxImporter();

	private ImportedTemplate importBody(String bodyXml) {
		return importer.importDocx(DocxBuilder.withBody(bodyXml).build(), label -> Optional.empty());
	}

	private static String drawing(String relId, long cx, long cy) {
		return "<w:r><w:drawing><wp:inline><wp:extent cx=\"" + cx + "\" cy=\"" + cy + "\"/><a:graphic><a:graphicData>"
				+ "<pic:pic><pic:blipFill><a:blip r:embed=\"" + relId + "\"/></pic:blipFill></pic:pic>"
				+ "</a:graphicData></a:graphic></wp:inline></w:drawing></w:r>";
	}

	@Test
	void convertsRunsFormattingAlignmentSpacingAndIndent() {
		ImportedTemplate result = importBody("<w:p><w:pPr><w:jc w:val=\"both\"/><w:spacing w:after=\"240\"/>"
				+ "<w:ind w:left=\"720\"/></w:pPr><w:r><w:rPr><w:b/><w:i/><w:u w:val=\"single\"/><w:sz w:val=\"24\"/>"
				+ "</w:rPr><w:t>Texto sintetico</w:t></w:r><w:r><w:t xml:space=\"preserve\"> normal</w:t><w:tab/><w:br/>"
				+ "<w:t>fin</w:t></w:r></w:p>");

		assertThat(result.content().body()).containsExactly(new ParagraphBlock(List.of(
				new Run("Texto sintetico", true, true, true, 12f, null),
				new Run(" normal \nfin", false, false, false, null, null)), Align.JUSTIFY, 12f, 36f));
		assertThat(result.fields()).isEmpty();
		assertThat(result.signers()).isEmpty();
		assertThat(result.hasSessionControls()).isFalse();
	}

	@Test
	void mapsEveryAlignmentValue() {
		ImportedTemplate result = importBody(
				"<w:p><w:pPr><w:jc w:val=\"center\"/></w:pPr><w:r><w:t>Uno</w:t></w:r></w:p>"
						+ "<w:p><w:pPr><w:jc w:val=\"right\"/></w:pPr><w:r><w:t>Dos</w:t></w:r></w:p>"
						+ "<w:p><w:pPr><w:jc w:val=\"left\"/></w:pPr><w:r><w:t>Tres</w:t></w:r></w:p>");

		assertThat(result.content().body()).extracting(b -> ((ParagraphBlock) b).align())
				.containsExactly(Align.CENTER, Align.RIGHT, Align.LEFT);
	}

	@Test
	void pageBreaksBecomeBlocksInDocumentOrder() {
		ImportedTemplate result = importBody(DocxBuilder.paragraph("Antes")
				+ "<w:p><w:r><w:br w:type=\"page\"/></w:r></w:p>"
				+ "<w:p><w:pPr><w:pageBreakBefore/></w:pPr><w:r><w:t>Despues</w:t></w:r></w:p>");

		assertThat(result.content().body()).containsExactly(
				new ParagraphBlock(List.of(Run.of("Antes")), Align.LEFT, 0f, 0f),
				new PageBreakBlock(),
				new PageBreakBlock(),
				new ParagraphBlock(List.of(Run.of("Despues")), Align.LEFT, 0f, 0f));
	}

	@Test
	void emptyParagraphsSeparateContentAndRunsOfThreeCollapse() {
		String empty = "<w:p/>";
		ImportedTemplate result = importBody(empty + DocxBuilder.paragraph("Uno") + empty + empty
				+ DocxBuilder.paragraph("Dos") + empty + empty + empty + empty + DocxBuilder.paragraph("Tres") + empty);

		List<Block> body = result.content().body();
		assertThat(body).hasSize(6);
		assertThat(body.stream().map(b -> ((ParagraphBlock) b).runs().isEmpty()).toList())
				.containsExactly(false, true, true, false, true, false);
	}

	@Test
	void usesLetterWhenThereIsNoSectionAndReadsPageGeometryFromTheLastSection() {
		assertThat(importBody(DocxBuilder.paragraph("Uno")).content().page()).isEqualTo(PageSpec.letter());

		ImportedTemplate sized = importBody(DocxBuilder.paragraph("Uno")
				+ "<w:sectPr><w:pgSz w:w=\"12240\" w:h=\"15840\"/><w:pgMar w:top=\"1440\" w:right=\"1080\" "
				+ "w:bottom=\"1200\" w:left=\"1000\"/></w:sectPr>");
		assertThat(sized.content().page()).isEqualTo(new PageSpec(612f, 792f, 50f, 54f, 72f, 60f));

		ImportedTemplate a4 = importBody(DocxBuilder.paragraph("Uno")
				+ "<w:sectPr><w:pgSz w:w=\"11906\" w:h=\"16838\"/></w:sectPr>");
		assertThat(a4.content().page().width()).isEqualTo(595.3f);
		assertThat(a4.content().page().marginLeft()).isEqualTo(PageSpec.letter().marginLeft());
	}

	@Test
	void readsHeaderWithImageAndFooterFromTheFinalSection() throws Exception {
		String sect = "<w:sectPr><w:headerReference w:type=\"default\" r:id=\"rIdH\"/>"
				+ "<w:footerReference w:type=\"default\" r:id=\"rIdF\"/><w:pgSz w:w=\"12240\" w:h=\"15840\"/>"
				+ "<w:pgMar w:top=\"1440\" w:right=\"1080\" w:bottom=\"1200\" w:left=\"1080\"/></w:sectPr>";
		byte[] docx = DocxBuilder.withBody(DocxBuilder.paragraph("Cuerpo") + sect).part("word/_rels/document.xml.rels",
				DocxBuilder.relationships("rIdH", HEADER_TYPE, "header1.xml", "rIdF", FOOTER_TYPE, "footer1.xml"))
				.part("word/header1.xml", "<w:hdr " + DocxBuilder.NAMESPACES + "><w:p><w:pPr><w:jc w:val=\"center\"/>"
						+ "</w:pPr>" + drawing("rId1", 1270000, 635000) + "</w:p></w:hdr>")
				.part("word/_rels/header1.xml.rels", DocxBuilder.relationships("rId1", IMAGE_TYPE, "media/logo.png"))
				.part("word/media/logo.png", DocxBuilder.PNG)
				.part("word/footer1.xml", "<w:ftr " + DocxBuilder.NAMESPACES
						+ "><w:p><w:r><w:t>Pie sintetico</w:t></w:r></w:p></w:ftr>")
				.build();

		ImportedTemplate result = importer.importDocx(docx, label -> Optional.empty());

		String sha = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(DocxBuilder.PNG));
		String ref = "img-" + sha.substring(0, 12);
		assertThat(result.content().header()).containsExactly(new ImageBlock(ref, 100f, 50f, Align.CENTER));
		assertThat(result.content().footer())
				.containsExactly(new ParagraphBlock(List.of(Run.of("Pie sintetico")), Align.LEFT, 0f, 0f));
		assertThat(result.content().body()).hasSize(1);
		assertThat(result.content().page().marginTop()).isEqualTo(72f);
		assertThat(result.images()).containsOnlyKeys(ref);
		ImportedImage image = result.images().get(ref);
		assertThat(image.contentType()).isEqualTo("image/png");
		assertThat(image.sha256()).isEqualTo(sha);
		assertThat(image.bytes()).isEqualTo(DocxBuilder.PNG);
	}

	@Test
	void prefersDefaultHeaderOverFirstAndFallsBackToFirst() {
		String onlyFirst = "<w:sectPr><w:headerReference w:type=\"first\" r:id=\"rIdA\"/></w:sectPr>";
		String both = "<w:sectPr><w:headerReference w:type=\"first\" r:id=\"rIdA\"/>"
				+ "<w:headerReference w:type=\"default\" r:id=\"rIdB\"/></w:sectPr>";
		java.util.function.Function<String, ImportedTemplate> run = sect -> importer.importDocx(
				DocxBuilder.withBody(DocxBuilder.paragraph("Cuerpo") + sect)
						.part("word/_rels/document.xml.rels", DocxBuilder.relationships("rIdA", HEADER_TYPE,
								"headerA.xml", "rIdB", HEADER_TYPE, "headerB.xml"))
						.part("word/headerA.xml", "<w:hdr " + DocxBuilder.NAMESPACES
								+ "><w:p><w:r><w:t>Primero</w:t></w:r></w:p></w:hdr>")
						.part("word/headerB.xml", "<w:hdr " + DocxBuilder.NAMESPACES
								+ "><w:p><w:r><w:t>Predeterminado</w:t></w:r></w:p></w:hdr>")
						.build(),
				label -> Optional.empty());

		assertThat(run.apply(onlyFirst).content().header()).containsExactly(
				new ParagraphBlock(List.of(Run.of("Primero")), Align.LEFT, 0f, 0f));
		assertThat(run.apply(both).content().header()).containsExactly(
				new ParagraphBlock(List.of(Run.of("Predeterminado")), Align.LEFT, 0f, 0f));
	}

	@Test
	void acceptsJpegAndRejectsOtherImageBytes() {
		String body = "<w:p>" + drawing("rId1", 635000, 635000) + "</w:p>";
		ImportedTemplate jpeg = importer.importDocx(DocxBuilder.withBody(body)
				.part("word/_rels/document.xml.rels", DocxBuilder.relationships("rId1", IMAGE_TYPE, "media/a.jpg"))
				.part("word/media/a.jpg", DocxBuilder.JPEG).build(), label -> Optional.empty());
		assertThat(jpeg.images().values()).singleElement().satisfies(image -> {
			assertThat(image.contentType()).isEqualTo("image/jpeg");
			assertThat(image.ref()).startsWith("img-").hasSize(16);
		});
		assertThat(jpeg.content().body()).singleElement().isInstanceOf(ImageBlock.class);

		byte[] gif = "GIF89a synthetic".getBytes(StandardCharsets.US_ASCII);
		byte[] docx = DocxBuilder.withBody(body)
				.part("word/_rels/document.xml.rels", DocxBuilder.relationships("rId1", IMAGE_TYPE, "media/a.gif"))
				.part("word/media/a.gif", gif).build();
		assertThatThrownBy(() -> importer.importDocx(docx, label -> Optional.empty()))
				.isInstanceOfSatisfying(InvalidDocxException.class,
						e -> assertThat(e.getReason()).isEqualTo(Reason.UNSUPPORTED_IMAGE));
	}

	@Test
	void enforcesImageCountLimit() {
		DocxLimits limits = new DocxLimits(10_000_000, 200, 1_000_000, 5_000_000, 100, 1000, 1, 1_000_000);
		byte[] otherPng = { (byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 9, 9, 9 };
		byte[] docx = DocxBuilder.withBody("<w:p>" + drawing("rId1", 635000, 635000) + drawing("rId2", 635000, 635000)
				+ "</w:p>")
				.part("word/_rels/document.xml.rels", DocxBuilder.relationships("rId1", IMAGE_TYPE, "media/a.png",
						"rId2", IMAGE_TYPE, "media/b.png"))
				.part("word/media/a.png", DocxBuilder.PNG).part("word/media/b.png", otherPng).build();

		assertThatThrownBy(() -> new DocxImporter(limits).importDocx(docx, label -> Optional.empty()))
				.isInstanceOfSatisfying(InvalidDocxException.class,
						e -> assertThat(e.getReason()).isEqualTo(Reason.UNSUPPORTED_IMAGE));
	}

	@Test
	void convertsTablesWithGridSpanAndHeaderFlag() {
		ImportedTemplate result = importBody("<w:tbl><w:tblGrid><w:gridCol w:w=\"2000\"/><w:gridCol w:w=\"4000\"/>"
				+ "</w:tblGrid><w:tr><w:trPr><w:tblHeader/></w:trPr><w:tc><w:tcPr><w:gridSpan w:val=\"2\"/></w:tcPr>"
				+ DocxBuilder.paragraph("Titulo sintetico") + "</w:tc></w:tr><w:tr><w:tc>"
				+ DocxBuilder.paragraph("Celda A") + "</w:tc><w:tc>" + DocxBuilder.paragraph("Celda B")
				+ "</w:tc></w:tr></w:tbl>");

		TableBlock table = (TableBlock) result.content().body().get(0);
		assertThat(table.columnWeights()).containsExactly(2000f, 4000f);
		assertThat(table.repeatHeader()).isTrue();
		assertThat(table.rows()).hasSize(2);
		assertThat(table.rows().get(0)).extracting(Cell::colSpan).containsExactly(2);
		assertThat(table.rows().get(1)).extracting(Cell::colSpan).containsExactly(1, 1);
		assertThat(table.rows().get(1).get(1).blocks())
				.containsExactly(new ParagraphBlock(List.of(Run.of("Celda B")), Align.LEFT, 0f, 0f));
	}

	@Test
	void skipsTablesNestedBeyondTheDepthLimitWithAWarning() {
		String inner = "<w:tbl><w:tr><w:tc>" + DocxBuilder.paragraph("Profundo") + "</w:tc></w:tr></w:tbl>";
		String body = inner;
		for (int i = 0; i < 5; i++) {
			body = "<w:tbl><w:tr><w:tc>" + body + "</w:tc></w:tr></w:tbl>";
		}

		ImportedTemplate result = importBody(body);

		assertThat(result.warnings()).contains("nesting too deep, content skipped: w:tbl");
		assertThat(result.content().body()).hasSize(1);
	}

	@Test
	void modelsTheSessionControlTableWithToothTarget() {
		ImportedTemplate result = importBody(controlTable("DIENTE"));

		assertThat(result.content().body()).containsExactly(new SessionControlBlock(
				List.of("FECHA", "PROCEDIMIENTO", "DIENTE", "FIRMA PACIENTE"), ControlTarget.TOOTH, 3));
		assertThat(result.hasSessionControls()).isTrue();
	}

	@Test
	void modelsTheSessionControlTableWithWireTarget() {
		ImportedTemplate result = importBody(controlTable("ALAMBRE"));

		assertThat(result.content().body()).containsExactly(new SessionControlBlock(
				List.of("FECHA", "PROCEDIMIENTO", "ALAMBRE", "FIRMA PACIENTE"), ControlTarget.WIRE, 3));
		assertThat(result.hasSessionControls()).isTrue();
	}

	@Test
	void tableWithoutTheControlColumnsIsAnOrdinaryTable() {
		ImportedTemplate result = importBody("<w:tbl><w:tr><w:tc>" + DocxBuilder.paragraph("Fecha") + "</w:tc><w:tc>"
				+ DocxBuilder.paragraph("Otro") + "</w:tc></w:tr></w:tbl>");

		assertThat(result.content().body()).singleElement().isInstanceOf(TableBlock.class);
		assertThat(result.hasSessionControls()).isFalse();
	}

	@Test
	void collectsUnsupportedElementNamesWithoutDocumentText() {
		ImportedTemplate result = importBody("<w:p><w:r><w:t>Texto sintetico</w:t></w:r><w:foo/><w:foo/></w:p>"
				+ "<w:altChunk/>");

		assertThat(result.warnings()).containsExactly("unsupported element skipped: w:foo",
				"unsupported element skipped: w:altChunk");
	}

	@Test
	void enforcesTheBlockLimit() {
		DocxLimits limits = new DocxLimits(10_000_000, 200, 1_000_000, 5_000_000, 100, 3, 20, 1_000_000);
		byte[] docx = DocxBuilder.withBody(DocxBuilder.paragraph("A") + DocxBuilder.paragraph("B")
				+ DocxBuilder.paragraph("C") + DocxBuilder.paragraph("D")).build();

		assertThatThrownBy(() -> new DocxImporter(limits).importDocx(docx, label -> Optional.empty()))
				.isInstanceOfSatisfying(InvalidDocxException.class,
						e -> assertThat(e.getReason()).isEqualTo(Reason.TOO_MANY_BLOCKS));
	}

	@Test
	void sameBytesProduceTheSameContentAndImageRefs() {
		byte[] docx = DocxBuilder.withBody(DocxBuilder.paragraph("Uno") + "<w:p>" + drawing("rId1", 635000, 635000)
				+ "</w:p><w:p><w:r><w:t>Nombre:</w:t></w:r><w:r><w:t>_____</w:t></w:r></w:p>" + controlTable("DIENTE"))
				.part("word/_rels/document.xml.rels", DocxBuilder.relationships("rId1", IMAGE_TYPE, "media/a.png"))
				.part("word/media/a.png", DocxBuilder.PNG).build();

		ImportedTemplate first = importer.importDocx(docx, label -> Optional.empty());
		ImportedTemplate second = new DocxImporter().importDocx(docx.clone(), label -> Optional.empty());

		DocumentContent a = first.content();
		assertThat(second.content()).isEqualTo(a);
		assertThat(second.images()).isEqualTo(first.images());
		assertThat(second.images().keySet()).containsExactlyElementsOf(first.images().keySet());
		assertThat(second.fields()).isEqualTo(first.fields());
		assertThat(second.warnings()).isEqualTo(first.warnings());
	}

	private static String controlTable(String thirdHeader) {
		StringBuilder rows = new StringBuilder("<w:tr>");
		for (String header : new String[] { "FECHA", "PROCEDIMIENTO", thirdHeader, "FIRMA PACIENTE" }) {
			rows.append("<w:tc>").append(DocxBuilder.paragraph(header)).append("</w:tc>");
		}
		rows.append("</w:tr>");
		for (int i = 0; i < 3; i++) {
			rows.append("<w:tr><w:tc><w:p/></w:tc><w:tc><w:p/></w:tc><w:tc><w:p/></w:tc><w:tc><w:p/></w:tc></w:tr>");
		}
		return "<w:tbl>" + rows + "</w:tbl>";
	}
}
