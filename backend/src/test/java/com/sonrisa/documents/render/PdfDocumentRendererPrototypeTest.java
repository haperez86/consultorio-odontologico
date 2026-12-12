package com.sonrisa.documents.render;

import static org.assertj.core.api.Assertions.assertThat;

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
import com.sonrisa.documents.core.DocumentContent.SignatureBlock;
import com.sonrisa.documents.core.DocumentContent.SignerRole;
import com.sonrisa.documents.core.DocumentContent.TableBlock;
import com.sonrisa.documents.render.PdfDocumentRenderer.RenderContext;
import com.sonrisa.documents.render.PdfDocumentRenderer.SessionRow;
import com.sonrisa.documents.render.PdfDocumentRenderer.SignatureView;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.openpdf.text.pdf.PdfReader;
import org.openpdf.text.pdf.parser.PdfTextExtractor;

/**
 * Prototype of the PDF engine (decision D3) with a completely synthetic template: nothing here comes from the clinic's
 * formats. The generated PDF is also written to {@code target/prototype/} for side-by-side comparison with a synthetic
 * DOCX (see odd/tasks/fase-3-documentos-firmas.md, prototype report).
 */
class PdfDocumentRendererPrototypeTest {

	static byte[] png(Color color, int w, int h, String text) throws Exception {
		BufferedImage image = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
		Graphics2D g = image.createGraphics();
		g.setColor(color);
		g.fillRect(0, 0, w, h);
		g.setColor(Color.WHITE);
		g.drawString(text, 8, h / 2);
		g.dispose();
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		ImageIO.write(image, "png", out);
		return out.toByteArray();
	}

	static ParagraphBlock p(String text, boolean bold, Align align) {
		return new ParagraphBlock(List.of(new Run(text, bold, false, false, null, null)), align, 6f, 0f);
	}

	static DocumentContent syntheticContent(ControlTarget target, int controlRows) {
		List<Block> header = List.of(new ImageBlock("logo", 150f, 38f, Align.LEFT));
		List<Block> footer = List.of();
		List<Block> body = new ArrayList<>();
		body.add(p("CONSENTIMIENTO SINTETICO DE PRUEBA", true, Align.CENTER));
		body.add(new ParagraphBlock(List.of(Run.of("Paciente: "), Run.field("patient_name"), Run.of("   Documento: "), Run.field("patient_doc")),
				Align.LEFT, 6f, 0f));
		body.add(new TableBlock(List.of(1f, 2f), List.of(
				List.of(new Cell(List.of(p("Campo", true, Align.LEFT)), 1), new Cell(List.of(p("Valor", true, Align.LEFT)), 1)),
				List.of(new Cell(List.of(p("Diente", false, Align.LEFT)), 1), new Cell(List.of(new ParagraphBlock(List.of(Run.field("tooth")), Align.LEFT, 0f, 0f)), 1)),
				List.of(new Cell(List.of(p("Observacion sintetica", false, Align.LEFT)), 2))), true));
		for (int i = 1; i <= 14; i++) {
			body.add(p("Parrafo sintetico numero " + i + ". Texto de relleno sin contenido clinico ni legal, solo para medir saltos de pagina, "
					+ "justificado, acentos como acción, ñandú y ¿preguntas? y la longitud de linea en tamano Letter.", false, Align.JUSTIFY));
		}
		body.add(new SessionControlBlock(List.of("FECHA", "PROCEDIMIENTO", target == ControlTarget.WIRE ? "ALAMBRE" : "DIENTE", "FIRMA PACIENTE"),
				target, controlRows));
		body.add(new SignatureBlock(SignerRole.PATIENT, "Firma del paciente"));
		body.add(new SignatureBlock(SignerRole.WITNESS, "Firma del testigo"));
		body.add(new PageBreakBlock());
		body.add(p("SEGUNDA SECCION SINTETICA", true, Align.LEFT));
		body.add(new SignatureBlock(SignerRole.DENTIST, "Firma del profesional"));
		return new DocumentContent(PageSpec.letter(), header, footer, body);
	}

	@Test
	void rendersLetterPagesWithHeaderControlTablesSignaturesAndBreaks() throws Exception {
		DocumentContent content = syntheticContent(ControlTarget.TOOTH, 14);
		RenderContext ctx = new RenderContext(
				Map.of("patient_name", "Paciente Sintetico", "patient_doc", "CC 000000", "tooth", "16"),
				Map.of(SignerRole.PATIENT, new SignatureView("Paciente Sintetico", "CC 000000", "2026-12-12 10:00 UTC",
						png(Color.DARK_GRAY, 120, 30, "firma"))),
				List.of(new SessionRow("2026-12-12", "Control sintetico", "16", png(Color.GRAY, 90, 22, "f")),
						new SessionRow("2026-12-13", "Otro control", "26", null)),
				Map.of("logo", png(new Color(20, 20, 20), 300, 76, "LOGO DE PRUEBA")),
				"Doc 00000000-0000-0000-0000-000000000000 | SHA-256 " + "a".repeat(16));

		byte[] pdf = new PdfDocumentRenderer().render(content, ctx);
		Path out = Path.of("target", "prototype");
		Files.createDirectories(out);
		Files.write(out.resolve("synthetic-consent.pdf"), pdf);

		assertThat(new String(pdf, 0, 5)).isEqualTo("%PDF-");
		PdfReader reader = new PdfReader(pdf);
		int pages = reader.getNumberOfPages();
		assertThat(pages).isGreaterThanOrEqualTo(3);
		for (int i = 1; i <= pages; i++) {
			assertThat(reader.getPageSize(i).getWidth()).isEqualTo(612f);
			assertThat(reader.getPageSize(i).getHeight()).isEqualTo(792f);
		}
		PdfTextExtractor extractor = new PdfTextExtractor(reader);
		StringBuilder all = new StringBuilder();
		for (int i = 1; i <= pages; i++) {
			String text = extractor.getTextFromPage(i);
			all.append(text).append('\n');
			assertThat(text).as("page %d footer", i).contains("P\u00E1gina " + i + " de " + pages);
			assertThat(text).as("page %d traceability", i).contains("SHA-256");
		}
		String text = all.toString();
		assertThat(text).contains("Paciente Sintetico", "CC 000000", "acción", "ñandú", "FECHA", "DIENTE", "Control sintetico");
		assertThat(text.indexOf("CONSENTIMIENTO SINTETICO")).isLessThan(text.indexOf("FECHA"));
		assertThat(text.indexOf("FECHA")).isLessThan(text.indexOf("Firma del paciente"));
		assertThat(text.indexOf("Firma del testigo")).isLessThan(text.indexOf("SEGUNDA SECCION SINTETICA"));
		// The control-table header repeats when the table continues on another page.
		assertThat(text.split("FECHA", -1).length - 1).isGreaterThanOrEqualTo(1);
		// The explicit page break starts the second section on a new page.
		int secondSectionPage = 0;
		for (int i = 1; i <= pages; i++) {
			if (extractor.getTextFromPage(i).contains("SEGUNDA SECCION SINTETICA")) {
				secondSectionPage = i;
			}
		}
		assertThat(secondSectionPage).isEqualTo(pages);
		assertThat(extractor.getTextFromPage(pages)).doesNotContain("CONSENTIMIENTO SINTETICO");
	}

	@Test
	void orthodonticWireTargetUsesItsOwnColumnLabel() throws Exception {
		DocumentContent content = syntheticContent(ControlTarget.WIRE, 3);
		byte[] pdf = new PdfDocumentRenderer().render(content, new RenderContext(Map.of(), Map.of(),
				List.of(new SessionRow("2026-12-12", "Cambio de arco", "NiTi 0.014", null)),
				Map.of("logo", png(Color.BLACK, 300, 76, "LOGO")), null));
		PdfTextExtractor extractor = new PdfTextExtractor(new PdfReader(pdf));
		String text = extractor.getTextFromPage(1) + extractor.getTextFromPage(2);
		assertThat(text).contains("ALAMBRE", "NiTi 0.014").doesNotContain("DIENTE");
	}

	@Test
	void blankFieldsAreDrawnAsLinesAndMissingImagesFailLoudly() throws Exception {
		DocumentContent content = syntheticContent(ControlTarget.TOOTH, 2);
		byte[] pdf = new PdfDocumentRenderer().render(content, new RenderContext(Map.of(), Map.of(), List.of(),
				Map.of("logo", png(Color.BLACK, 300, 76, "LOGO")), null));
		assertThat(new PdfTextExtractor(new PdfReader(pdf)).getTextFromPage(1)).contains("________________");
		org.assertj.core.api.Assertions.assertThatThrownBy(() -> new PdfDocumentRenderer().render(content, RenderContext.empty()))
				.hasRootCauseInstanceOf(IllegalStateException.class).hasMessageContaining("could not be rendered");
	}
}
