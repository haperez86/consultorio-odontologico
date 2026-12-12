package com.sonrisa.documents.importer;

import static org.assertj.core.api.Assertions.assertThat;

import com.sonrisa.documents.core.DocumentContent;
import com.sonrisa.documents.core.DocumentContent.Block;
import com.sonrisa.documents.core.DocumentContent.ParagraphBlock;
import com.sonrisa.documents.core.DocumentContent.SessionControlBlock;
import com.sonrisa.documents.core.DocumentContent.SignatureBlock;
import com.sonrisa.documents.core.DocumentContent.SignerRole;
import com.sonrisa.documents.core.DocumentContent.TableBlock;
import com.sonrisa.documents.importer.FidelityFixtures.Fixture;
import com.sonrisa.documents.render.PdfDocumentRenderer;
import com.sonrisa.documents.render.PdfDocumentRenderer.RenderContext;
import com.sonrisa.documents.render.PdfDocumentRenderer.SessionRow;
import com.sonrisa.documents.render.PdfDocumentRenderer.SignatureView;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.openpdf.text.pdf.PdfReader;
import org.openpdf.text.pdf.parser.PdfTextExtractor;
import tools.jackson.databind.json.JsonMapper;

/**
 * Fidelity suite: 14 synthetic DOCX files with the structural classes of the clinic formats go through the real
 * importer and the real renderer. Only invented text is used; the DOCX and PDF of every fixture are also written to
 * {@code target/fidelity/} (never committed) so a person can compare them side by side.
 */
class DocumentFidelityTest {

	private static final Path OUT = Path.of("target", "fidelity");
	private static final Pattern PLACEMENT = Pattern
			.compile("([-\\d.]+)\\s+0\\s+0\\s+([-\\d.]+)\\s+([-\\d.]+)\\s+([-\\d.]+)\\s+cm\\s*\\n?\\s*/\\S+\\s+Do");

	private final DocxImporter importer = new DocxImporter();
	private final PdfDocumentRenderer renderer = new PdfDocumentRenderer();

	static List<Fixture> fixtures() {
		return FidelityFixtures.all();
	}

	// ---------------------------------------------------------------- helpers

	private static String sessionName(SignerRole role) {
		return "Persona Sintetica " + role;
	}

	private RenderContext context(ImportedTemplate imported, int sessionRows) {
		Map<String, byte[]> images = new HashMap<>();
		imported.images().forEach((ref, image) -> images.put(ref, image.bytes()));
		Map<SignerRole, SignatureView> signatures = new EnumMap<>(SignerRole.class);
		for (SignerRole role : SignerRole.values()) {
			signatures.put(role, new SignatureView(sessionName(role), "CC 000000", "2026-12-12 10:00 UTC", null));
		}
		List<SessionRow> rows = new ArrayList<>();
		for (int i = 1; i <= sessionRows; i++) {
			rows.add(new SessionRow("2026-12-0" + i, "Control sintetico " + i, "1" + i, null));
		}
		return new RenderContext(Map.of(), signatures, rows, images, "Doc 00000000 | SHA-256 aaaaaaaa");
	}

	private static List<String> pages(byte[] pdf) throws Exception {
		PdfReader reader = new PdfReader(pdf);
		PdfTextExtractor extractor = new PdfTextExtractor(reader);
		List<String> texts = new ArrayList<>();
		for (int i = 1; i <= reader.getNumberOfPages(); i++) {
			texts.add(extractor.getTextFromPage(i));
		}
		return texts;
	}

	private static int pageContaining(List<String> pages, String needle) {
		for (int i = 0; i < pages.size(); i++) {
			if (pages.get(i).contains(needle)) {
				return i;
			}
		}
		return -1;
	}

	private static void write(String name, byte[] docx, byte[] pdf) throws Exception {
		Files.createDirectories(OUT);
		Files.write(OUT.resolve(name + ".docx"), docx);
		Files.write(OUT.resolve(name + ".pdf"), pdf);
	}

	private static void assertLetterPages(byte[] pdf) throws Exception {
		assertThat(new String(pdf, 0, 5, StandardCharsets.ISO_8859_1)).isEqualTo("%PDF-");
		PdfReader reader = new PdfReader(pdf);
		for (int i = 1; i <= reader.getNumberOfPages(); i++) {
			assertThat(reader.getPageSize(i).getWidth()).as("page %d width", i).isEqualTo(612f);
			assertThat(reader.getPageSize(i).getHeight()).as("page %d height", i).isEqualTo(792f);
		}
	}

	/** Placements {@code [width, height, x, y]} of every image drawn on a page (from its content stream). */
	private static List<float[]> imagePlacements(PdfReader reader, int page) throws Exception {
		String content = new String(reader.getPageContent(page), StandardCharsets.ISO_8859_1);
		Matcher m = PLACEMENT.matcher(content);
		List<float[]> result = new ArrayList<>();
		while (m.find()) {
			if (Float.parseFloat(m.group(1)) <= 2f) {
				continue;
			}
			result.add(new float[] { Float.parseFloat(m.group(1)), Float.parseFloat(m.group(2)),
					Float.parseFloat(m.group(3)), Float.parseFloat(m.group(4)) });
		}
		return result;
	}

	// ---------------------------------------------------------------- the 14 fixtures

	@ParameterizedTest(name = "{0}")
	@MethodSource("fixtures")
	void fixtureImportsAndRendersFaithfully(Fixture fixture) throws Exception {
		byte[] docx = FidelityFixtures.docx(fixture);
		ImportedTemplate imported = importer.importDocx(docx, label -> Optional.empty());
		assertThat(imported.hasSessionControls()).isEqualTo(fixture.withControls());
		assertThat(imported.signers()).extracting(DetectedSigner::label)
				.containsExactlyElementsOf(fixture.signatureCaptions());

		byte[] pdf = renderer.render(imported.content(), context(imported, 3));
		write(fixture.name(), docx, pdf);

		assertLetterPages(pdf);
		List<String> pages = pages(pdf);
		assertThat(pages.size()).as("page count").isBetween(fixture.minPages(), fixture.maxPages());
		String all = String.join("\n", pages);

		// Header, footer and "Página X de Y" on every page.
		for (int i = 0; i < pages.size(); i++) {
			assertThat(pages.get(i)).as("page %d", i + 1).contains(FidelityFixtures.HEADER_TEXT)
					.contains(FidelityFixtures.FOOTER_TEXT).contains("Página " + (i + 1) + " de " + pages.size());
		}

		// Expected text, in document order. The extractor follows the content stream, which OpenPDF does not write in
		// reading order inside a page, so the order is verified page by page (never going back to an earlier page).
		int cursor = 0;
		for (String marker : fixture.orderedMarkers()) {
			int at = -1;
			for (int i = cursor; i < pages.size() && at < 0; i++) {
				if (pages.get(i).contains(marker)) {
					at = i;
				}
			}
			assertThat(at).as("marker '%s' on page >= %d", marker, cursor + 1).isGreaterThanOrEqualTo(0);
			cursor = at;
		}

		// List labels computed from numbering.xml.
		switch (fixture.kind()) {
			case HISTORY, PROCEDURE, SPECIAL -> {
				assertThat(all).containsPattern("1\\.\\s*(Elemento|Riesgo) numerado uno");
				assertThat(all).containsPattern("2\\.\\s*(Elemento|Riesgo) numerado dos");
			}
			default -> {
			}
		}
		if (fixture.kind() == FidelityFixtures.Kind.HISTORY || fixture.kind() == FidelityFixtures.Kind.PROCEDURE) {
			assertThat(all).containsPattern("a\\)\\s*(Sub elemento letra|Detalle con letra)");
		}

		// Letters with accents and the inverted marks survive (WinAnsi), and the check-box glyph is drawn with a font.
		if (fixture.kind() == FidelityFixtures.Kind.HISTORY || fixture.variant() == 1) {
			assertThat(all).contains("acción", "ñandú", "¿pregunta?", "¡aviso!");
		}
		if (fixture.kind() == FidelityFixtures.Kind.HISTORY || fixture.kind() == FidelityFixtures.Kind.ANESTHESIA
				|| fixture.kind() == FidelityFixtures.Kind.SPECIAL) {
			assertThat(new String(pdf, StandardCharsets.ISO_8859_1)).contains("ZapfDingbats");
		}

		// Conditions table of the history form: the header row repeats on every page that shows its rows.
		if (fixture.kind() == FidelityFixtures.Kind.HISTORY) {
			int pagesWithRows = 0;
			for (String page : pages) {
				if (page.contains(FidelityFixtures.TABLE_ROW)) {
					pagesWithRows++;
					assertThat(page).contains(FidelityFixtures.TABLE_HEADER);
				}
			}
			assertThat(pagesWithRows).isGreaterThanOrEqualTo(2);
			assertThat(all).contains("Valor uno", "Valor dos", "Valor tres", "Observacion sintetica");
			assertThat(imagePlacements(new PdfReader(pdf), 1)).isNotEmpty();
		}

		// Signature blocks are never cut: caption and the signer printed under the line share a page.
		for (String caption : fixture.signatureCaptions()) {
			if (!all.contains(caption)) {
				continue;
			}
			int page = pageContaining(pages, caption);
			SignerRole role = roleOf(imported, caption);
			assertThat(pages.get(page)).as("signer under '%s'", caption).contains(sessionName(role));
		}

		// Session-control table: header and every recorded row on one page, never cut.
		if (fixture.withControls()) {
			int headerPage = pageContaining(pages, "FECHA");
			assertThat(headerPage).isGreaterThanOrEqualTo(0);
			for (int i = 1; i <= 3; i++) {
				assertThat(pages.get(headerPage)).contains("Control sintetico " + i);
			}
			String targetHeader = fixture.target() == DocumentContent.ControlTarget.WIRE ? "ALAMBRE" : "DIENTE";
			assertThat(pages.get(headerPage)).contains(targetHeader);
		}
	}

	private static SignerRole roleOf(ImportedTemplate imported, String caption) {
		return imported.content().body().stream().filter(b -> b instanceof SignatureBlock s && s.label().equals(caption))
				.map(b -> ((SignatureBlock) b).role()).findFirst().orElseThrow();
	}

	// ---------------------------------------------------------------- importer detail

	@Test
	void importerReadsListsShadingBordersMergesAndFonts() {
		ImportedTemplate imported = importer.importDocx(FidelityFixtures.docx(FidelityFixtures.all().get(0)),
				label -> Optional.empty());
		List<Block> body = imported.content().body();

		List<String> labels = body.stream().filter(b -> b instanceof ParagraphBlock p && p.list() != null)
				.map(b -> ((ParagraphBlock) b).list().label()).collect(Collectors.toList());
		assertThat(labels).startsWith("1.", "a)", "b)", "2.");
		ParagraphBlock numbered = (ParagraphBlock) body.stream()
				.filter(b -> b instanceof ParagraphBlock p && p.list() != null && p.list().label().equals("1.")).findFirst()
				.orElseThrow();
		assertThat(numbered.indentPt()).isEqualTo(36f);
		assertThat(numbered.firstLineIndentPt()).isEqualTo(-18f);
		assertThat(numbered.runs().get(0).fontFamily()).isEqualTo("serif");

		ParagraphBlock title = (ParagraphBlock) body.get(0);
		assertThat(title.runs().get(0).fontFamily()).isEqualTo("sans");
		assertThat(title.runs().get(0).colorHex()).isEqualTo("1F3864");
		assertThat(title.spaceBeforePt()).isEqualTo(6f);

		List<TableBlock> tables = body.stream().filter(b -> b instanceof TableBlock).map(b -> (TableBlock) b).toList();
		TableBlock conditions = tables.stream().filter(t -> t.rows().size() == 46).findFirst().orElseThrow();
		assertThat(conditions.headerRows()).isEqualTo(1);
		assertThat(conditions.widthPt()).isEqualTo(430f);
		assertThat(conditions.rows().get(0).get(0).shadingHex()).isEqualTo("D9D9D9");
		assertThat(conditions.rows().get(1).get(0).borders().top()).isEqualTo(0.5f);
		assertThat(conditions.rows().get(1).get(0).borders().left()).isEqualTo(1f);
		assertThat(conditions.noSplitRows()).contains(0, 1, 45);

		TableBlock exam = tables.stream().filter(t -> t.rows().size() == 4).findFirst().orElseThrow();
		assertThat(exam.rows().get(1).get(0).rowSpan()).isEqualTo(3);
		assertThat(exam.rows().get(1).get(0).vAlign()).isEqualTo(DocumentContent.VAlign.CENTER);
		assertThat(exam.rows().get(2)).hasSize(2);
		assertThat(exam.rows().get(0).get(0).colSpan()).isEqualTo(3);

		// The two-column list table has no borders at all (layout table), unlike the bordered ones.
		TableBlock layout = tables.stream().filter(t -> t.rows().size() == 3).findFirst().orElseThrow();
		assertThat(layout.rows().get(0).get(0).borders().top()).isZero();
		assertThat(body).anyMatch(b -> b instanceof SessionControlBlock);
		assertThat(imported.images()).hasSize(3);
	}

	@Test
	void tableStyleSuppliesBordersWhenTheTableHasNone() {
		FidelityFixtures.Fixture procedure = FidelityFixtures.all().get(1);
		ImportedTemplate imported = importer.importDocx(FidelityFixtures.docx(procedure), label -> Optional.empty());
		TableBlock styled = imported.content().body().stream().filter(b -> b instanceof TableBlock)
				.map(b -> (TableBlock) b).findFirst().orElseThrow();
		assertThat(styled.rows().get(1).get(0).borders().top()).isEqualTo(0.5f);
		assertThat(styled.rows().get(0).get(0).shadingHex()).isEqualTo("D9D9D9");
	}

	// ---------------------------------------------------------------- multi page

	@Test
	void longDocumentContinuesTheTableWithItsHeaderAndKeepsTheSignatureWhole() throws Exception {
		byte[] docx = FidelityFixtures.multiPage();
		ImportedTemplate imported = importer.importDocx(docx, label -> Optional.empty());
		byte[] pdf = renderer.render(imported.content(), context(imported, 0));
		write("multi-page", docx, pdf);

		assertLetterPages(pdf);
		List<String> pages = pages(pdf);
		assertThat(pages.size()).isGreaterThanOrEqualTo(3);
		int pagesWithRows = 0;
		for (String page : pages) {
			assertThat(page).contains(FidelityFixtures.HEADER_TEXT).contains(FidelityFixtures.FOOTER_TEXT);
			if (page.contains("Detalle sintetico de la fila")) {
				pagesWithRows++;
				assertThat(page).as("repeated table header").contains("REFERENCIA");
			}
		}
		assertThat(pagesWithRows).isGreaterThanOrEqualTo(2);
		String all = String.join("\n", pages);
		for (int i = 1; i <= 60; i++) {
			assertThat(all).contains("Ref " + i);
		}
		int signaturePage = pageContaining(pages, "Firma del paciente");
		assertThat(signaturePage).isGreaterThanOrEqualTo(0);
		assertThat(pages.get(signaturePage)).contains(sessionName(SignerRole.PATIENT));
		// Rows are not split: every "Ref n" cell shares its page with its detail text.
		for (int i = 1; i <= 60; i++) {
			int refPage = pageContaining(pages, "Ref " + i + "\n");
			int detailPage = pageContaining(pages, "fila " + i + "\n");
			if (refPage >= 0 && detailPage >= 0) {
				assertThat(refPage).isEqualTo(detailPage);
			}
		}
	}

	// ---------------------------------------------------------------- images

	@Test
	void headerLogoRepeatsOnEveryPageAndBodyImageIsScaledInsideTheMargins() throws Exception {
		FidelityFixtures.Fixture history = FidelityFixtures.all().get(0);
		byte[] docx = FidelityFixtures.docx(history);
		ImportedTemplate imported = importer.importDocx(docx, label -> Optional.empty());
		byte[] pdf = renderer.render(imported.content(), context(imported, 3));
		PdfReader reader = new PdfReader(pdf);
		float left = imported.content().page().marginLeft();
		float right = imported.content().page().width() - imported.content().page().marginRight();

		int bodyImages = 0;
		for (int page = 1; page <= reader.getNumberOfPages(); page++) {
			List<float[]> placements = imagePlacements(reader, page);
			// header logo (top band) and footer seal (bottom band) are on every page
			assertThat(placements).as("page %d images", page).anyMatch(p -> p[3] > 700f);
			assertThat(placements).as("page %d footer image", page).anyMatch(p -> p[3] < 120f);
			for (float[] p : placements) {
				assertThat(p[2]).as("image x").isGreaterThanOrEqualTo(left - 1f);
				assertThat(p[2] + p[0]).as("image right edge").isLessThanOrEqualTo(right + 1f);
				if (p[3] > 120f && p[3] < 700f) {
					bodyImages++;
					assertThat(p[0]).isLessThanOrEqualTo(right - left + 1f);
				}
			}
		}
		assertThat(bodyImages).isEqualTo(1);
	}

	@Test
	void anOversizedBodyImageIsScaledDownToTheTextWidth() throws Exception {
		DocumentContent content = new DocumentContent(DocumentContent.PageSpec.letter(), List.of(), List.of(),
				List.of(new DocumentContent.ImageBlock("big", 900f, 600f, DocumentContent.Align.CENTER)));
		byte[] pdf = renderer.render(content, new RenderContext(Map.of(), Map.of(), List.of(),
				Map.of("big", FidelityFixtures.png(java.awt.Color.DARK_GRAY, 900, 600, "GRANDE")), null));
		List<float[]> placements = imagePlacements(new PdfReader(pdf), 1);
		assertThat(placements).hasSize(1);
		assertThat(placements.get(0)[0]).isLessThanOrEqualTo(504.5f);
		assertThat(placements.get(0)[0] / placements.get(0)[1]).isCloseTo(1.5f, org.assertj.core.data.Offset.offset(0.02f));
	}

	// ---------------------------------------------------------------- backward compatibility

	private static final String LEGACY_JSON = "{\"page\":{\"width\":612.0,\"height\":792.0,\"marginLeft\":54.0,"
			+ "\"marginRight\":54.0,\"marginTop\":90.0,\"marginBottom\":60.0},\"header\":[],\"footer\":[],\"body\":["
			+ "{\"type\":\"paragraph\",\"runs\":[{\"text\":\"Titulo antiguo\",\"bold\":true,\"italic\":false,"
			+ "\"underline\":false,\"sizePt\":14.0,\"fieldKey\":null}],\"align\":\"CENTER\",\"spaceAfterPt\":6.0,"
			+ "\"indentPt\":0.0},"
			+ "{\"type\":\"paragraph\",\"runs\":[{\"text\":\"Nombre: \",\"bold\":false,\"italic\":false,\"underline\":false,"
			+ "\"sizePt\":null,\"fieldKey\":null},{\"text\":null,\"bold\":false,\"italic\":false,\"underline\":true,"
			+ "\"sizePt\":null,\"fieldKey\":\"patient_name\"}],\"align\":\"LEFT\",\"spaceAfterPt\":0.0,\"indentPt\":18.0},"
			+ "{\"type\":\"table\",\"columnWeights\":[1.0,2.0],\"rows\":[[{\"blocks\":[{\"type\":\"paragraph\",\"runs\":["
			+ "{\"text\":\"Celda A\",\"bold\":true,\"italic\":false,\"underline\":false,\"sizePt\":null,\"fieldKey\":null}],"
			+ "\"align\":\"LEFT\",\"spaceAfterPt\":0.0,\"indentPt\":0.0}],\"colSpan\":1},{\"blocks\":[{\"type\":\"paragraph\","
			+ "\"runs\":[{\"text\":\"Celda B\",\"bold\":false,\"italic\":false,\"underline\":false,\"sizePt\":null,"
			+ "\"fieldKey\":null}],\"align\":\"LEFT\",\"spaceAfterPt\":0.0,\"indentPt\":0.0}],\"colSpan\":1}],"
			+ "[{\"blocks\":[{\"type\":\"paragraph\",\"runs\":[{\"text\":\"Fila dos\",\"bold\":false,\"italic\":false,"
			+ "\"underline\":false,\"sizePt\":null,\"fieldKey\":null}],\"align\":\"LEFT\",\"spaceAfterPt\":0.0,"
			+ "\"indentPt\":0.0}],\"colSpan\":2}]],\"repeatHeader\":true},"
			+ "{\"type\":\"session_controls\",\"headers\":[\"FECHA\",\"PROCEDIMIENTO\",\"DIENTE\",\"FIRMA PACIENTE\"],"
			+ "\"target\":\"TOOTH\",\"minRows\":3},"
			+ "{\"type\":\"signature\",\"role\":\"PATIENT\",\"label\":\"Firma antigua\"},"
			+ "{\"type\":\"page_break\"}]}";

	@Test
	void contentStoredBeforeTheNewFieldsStillDeserializesAndRenders() throws Exception {
		DocumentContent legacy = JsonMapper.builder().build().readValue(LEGACY_JSON, DocumentContent.class);

		ParagraphBlock title = (ParagraphBlock) legacy.body().get(0);
		assertThat(title.list()).isNull();
		assertThat(title.keepWithNext()).isNull();
		assertThat(title.lineMultiple()).isNull();
		assertThat(title.runs().get(0).fontFamily()).isNull();
		assertThat(title.runs().get(0).colorHex()).isNull();
		TableBlock table = (TableBlock) legacy.body().get(2);
		assertThat(table.headerRows()).isNull();
		assertThat(table.noSplitRows()).isNull();
		assertThat(table.rows().get(0).get(0).borders()).isNull();
		assertThat(table.rows().get(0).get(0).rowSpan()).isNull();

		byte[] pdf = renderer.render(legacy, new RenderContext(Map.of("patient_name", "Persona Sintetica"),
				Map.of(), List.of(), Map.of(), null));
		assertLetterPages(pdf);
		String text = String.join("\n", pages(pdf));
		assertThat(text).contains("Titulo antiguo", "Nombre:", "Persona Sintetica", "Celda A", "Celda B", "Fila dos", "FECHA",
				"Firma antigua", "Página 1 de 2");

		// A model written by the new importer round-trips through JSON unchanged.
		ImportedTemplate imported = importer.importDocx(FidelityFixtures.docx(FidelityFixtures.all().get(0)),
				label -> Optional.empty());
		JsonMapper mapper = JsonMapper.builder().build();
		DocumentContent back = mapper.readValue(mapper.writeValueAsString(imported.content()), DocumentContent.class);
		assertThat(back).isEqualTo(imported.content());
	}
}
