package com.sonrisa.documents.importer;

import com.sonrisa.documents.core.DocumentContent.ControlTarget;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.List;
import javax.imageio.ImageIO;

/**
 * Synthetic DOCX fixtures that mirror the structural classes of the clinic formats (header and footer with images,
 * numbered and bulleted lists, bordered and shaded tables, vertical merges, signature boxes and per-session control
 * tables) without any of their wording: every text here is invented placeholder text.
 */
final class FidelityFixtures {

	static final String IMAGE_TYPE = "http://schemas.openxmlformats.org/officeDocument/2006/relationships/image";
	static final String HEADER_TYPE = "http://schemas.openxmlformats.org/officeDocument/2006/relationships/header";
	static final String FOOTER_TYPE = "http://schemas.openxmlformats.org/officeDocument/2006/relationships/footer";

	static final String HEADER_TEXT = "ENCABEZADO SINTETICO";
	static final String FOOTER_TEXT = "PIE SINTETICO";
	static final String TABLE_HEADER = "CONCEPTO";
	static final String TABLE_ROW = "Condicion sintetica";

	enum Kind { HISTORY, PROCEDURE, ANESTHESIA, SPECIAL }

	/** One fixture: its structural class, the session-control target and the page range it must produce. */
	record Fixture(String name, Kind kind, int variant, ControlTarget target, boolean withControls, int minPages,
			int maxPages, List<String> orderedMarkers, List<String> signatureCaptions) {
		@Override
		public String toString() {
			return name;
		}
	}

	private FidelityFixtures() {
	}

	static List<Fixture> all() {
		List<Fixture> list = new java.util.ArrayList<>();
		list.add(new Fixture("history-form", Kind.HISTORY, 0, ControlTarget.TOOTH, true, 3, 8,
				List.of("HISTORIA SINTETICA", "Etiqueta uno:", "Elemento numerado uno", TABLE_HEADER, "EXAMEN SINTETICO",
						"Parrafo de relleno 30", "Firma del paciente", "Firma del profesional", "FECHA"),
				List.of("Firma del paciente", "Firma del profesional")));
		for (int i = 1; i <= 10; i++) {
			boolean wire = i == 10;
			List<String> captions = i % 3 == 0
					? List.of("Firma del paciente", "Firma del profesional", "Firma del testigo")
					: List.of("Firma del paciente", "Firma del profesional");
			list.add(new Fixture("procedure-consent-" + i, Kind.PROCEDURE, i, wire ? ControlTarget.WIRE : ControlTarget.TOOTH,
					true, 1, 4,
					List.of("CONSENTIMIENTO SINTETICO " + i, "Parrafo de relleno 1", "Riesgo numerado uno", "RIESGO",
							captions.get(0), captions.get(1), "FECHA"),
					captions));
		}
		list.add(new Fixture("anesthesia-authorization", Kind.ANESTHESIA, 11, ControlTarget.TOOTH, false, 1, 3,
				List.of("AUTORIZACION SINTETICA", "Parrafo de relleno 1", "Decision sintetica", "Firma del paciente",
						"Firma del representante legal"),
				List.of("Firma del paciente", "Firma del representante legal")));
		list.add(new Fixture("special-profile-a", Kind.SPECIAL, 12, ControlTarget.WIRE, true, 1, 4,
				List.of("PERFIL ESPECIAL A", "Decision sintetica 1", "Decision sintetica 2", "Firma del paciente",
						"Firma del ortodoncista", "ALAMBRE"),
				List.of("Firma del paciente", "Firma del ortodoncista", "Firma del testigo")));
		list.add(new Fixture("special-profile-b", Kind.SPECIAL, 13, ControlTarget.TOOTH, true, 1, 4,
				List.of("PERFIL ESPECIAL B", "Decision sintetica 1", "Decision sintetica 2", "Firma del paciente",
						"Firma del ortodoncista", "DIENTE"),
				List.of("Firma del paciente", "Firma del ortodoncista", "Firma del testigo")));
		return list;
	}

	// ---------------------------------------------------------------- images

	static byte[] png(Color color, int w, int h, String text) {
		BufferedImage image = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
		Graphics2D g = image.createGraphics();
		g.setColor(color);
		g.fillRect(0, 0, w, h);
		g.setColor(Color.WHITE);
		g.drawString(text, 8, h / 2);
		g.dispose();
		try {
			ByteArrayOutputStream out = new ByteArrayOutputStream();
			ImageIO.write(image, "png", out);
			return out.toByteArray();
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}

	private static String drawing(String relId, double widthPt, double heightPt, boolean anchored) {
		long cx = Math.round(widthPt * 12700);
		long cy = Math.round(heightPt * 12700);
		String position = anchored ? "<wp:positionH relativeFrom=\"margin\"><wp:align>right</wp:align></wp:positionH>" : "";
		String tag = anchored ? "wp:anchor" : "wp:inline";
		return "<w:r><w:drawing><" + tag + ">" + position + "<wp:extent cx=\"" + cx + "\" cy=\"" + cy + "\"/>"
				+ "<a:graphic><a:graphicData><pic:pic><pic:blipFill><a:blip r:embed=\"" + relId + "\"/></pic:blipFill>"
				+ "</pic:pic></a:graphicData></a:graphic></" + tag + "></w:drawing></w:r>";
	}

	// ---------------------------------------------------------------- body pieces

	static String p(String text) {
		return "<w:p><w:r><w:t>" + text + "</w:t></w:r></w:p>";
	}

	static String title(String text) {
		return "<w:p><w:pPr><w:jc w:val=\"center\"/><w:spacing w:before=\"120\" w:after=\"200\"/></w:pPr><w:r><w:rPr>"
				+ "<w:rFonts w:ascii=\"Arial\"/><w:b/><w:color w:val=\"1F3864\"/><w:sz w:val=\"28\"/></w:rPr><w:t>"
				+ text + "</w:t></w:r></w:p>";
	}

	static String justified(String text) {
		return "<w:p><w:pPr><w:jc w:val=\"both\"/><w:spacing w:after=\"120\" w:line=\"276\" w:lineRule=\"auto\"/></w:pPr>"
				+ "<w:r><w:t>" + text + "</w:t></w:r></w:p>";
	}

	static String keepNext(String text) {
		return "<w:p><w:pPr><w:keepNext/></w:pPr><w:r><w:rPr><w:b/></w:rPr><w:t>" + text + "</w:t></w:r></w:p>";
	}

	static String listItem(int numId, int level, String text) {
		return "<w:p><w:pPr><w:pStyle w:val=\"ListParagraph\"/><w:numPr><w:ilvl w:val=\"" + level + "\"/><w:numId w:val=\""
				+ numId + "\"/></w:numPr></w:pPr><w:r><w:t>" + text + "</w:t></w:r></w:p>";
	}

	static String shaded(String text) {
		return "<w:p><w:pPr><w:shd w:val=\"clear\" w:color=\"auto\" w:fill=\"E7E6E6\"/></w:pPr><w:r><w:rPr>"
				+ "<w:rFonts w:ascii=\"Courier New\"/></w:rPr><w:t>" + text + "</w:t></w:r></w:p>";
	}

	private static String border(String side, int sz) {
		return "<w:" + side + " w:val=\"single\" w:sz=\"" + sz + "\" w:space=\"0\" w:color=\"000000\"/>";
	}

	static String cell(int widthTwips, String content, String extraProps) {
		return "<w:tc><w:tcPr><w:tcW w:w=\"" + widthTwips + "\" w:type=\"dxa\"/>" + extraProps + "</w:tcPr>" + content
				+ "</w:tc>";
	}

	static String row(String cells, boolean header, boolean cantSplit, int heightTwips) {
		String props = (header ? "<w:tblHeader/>" : "") + (cantSplit ? "<w:cantSplit/>" : "")
				+ (heightTwips > 0 ? "<w:trHeight w:val=\"" + heightTwips + "\"/>" : "");
		return "<w:tr>" + (props.isEmpty() ? "" : "<w:trPr>" + props + "</w:trPr>") + cells + "</w:tr>";
	}

	static String grid(int... widths) {
		StringBuilder sb = new StringBuilder("<w:tblGrid>");
		for (int w : widths) {
			sb.append("<w:gridCol w:w=\"").append(w).append("\"/>");
		}
		return sb.append("</w:tblGrid>").toString();
	}

	static String borderedTable(String grid, String rows) {
		return "<w:tbl><w:tblPr><w:tblBorders>" + border("top", 8) + border("left", 8) + border("bottom", 8)
				+ border("right", 8) + border("insideH", 4) + border("insideV", 4) + "</w:tblBorders></w:tblPr>" + grid
				+ rows + "</w:tbl>";
	}

	/** A table whose borders come only from its table style ({@code TableGrid} in the synthetic styles part). */
	static String styledTable(String grid, String rows) {
		return "<w:tbl><w:tblPr><w:tblStyle w:val=\"TableGrid\"/></w:tblPr>" + grid + rows + "</w:tbl>";
	}

	static String borderlessTable(String grid, String rows) {
		return "<w:tbl><w:tblPr/>" + grid + rows + "</w:tbl>";
	}

	static final String HEAD_SHADE = "<w:shd w:val=\"clear\" w:color=\"auto\" w:fill=\"D9D9D9\"/>";

	/** A decision table: concept column plus SI and NO columns; the first row is a repeated, shaded header. */
	static String conditionsTable(int rows) {
		StringBuilder sb = new StringBuilder();
		sb.append(row(cell(5600, p(TABLE_HEADER), HEAD_SHADE)
				+ cell(1500, p("SI"), HEAD_SHADE) + cell(1500, p("NO"), HEAD_SHADE), true, true, 0));
		for (int i = 1; i <= rows; i++) {
			sb.append(row(cell(5600, p(TABLE_ROW + " " + i), "") + cell(1500, p(""), "") + cell(1500, p(""), ""), false,
					true, 0));
		}
		return borderedTable(grid(5600, 1500, 1500), sb.toString());
	}

	/** Examination table with a vertical merge (three rows), a horizontal span and cell shading. */
	static String examinationTable() {
		String merged = "<w:vMerge w:val=\"restart\"/>";
		String cont = "<w:vMerge/>";
		StringBuilder rows = new StringBuilder();
		rows.append(row(cell(2400, p("EXAMEN SINTETICO"), "<w:gridSpan w:val=\"3\"/>" + HEAD_SHADE), true, true, 0));
		rows.append(row(cell(2400, p("Zona A"), merged + "<w:vAlign w:val=\"center\"/>") + cell(3000, p("Valor uno"), "")
				+ cell(3000, p("Valor dos"), ""), false, true, 0));
		rows.append(row(cell(2400, p(""), cont) + cell(3000, p("Valor tres"), "") + cell(3000, p("Valor cuatro"), ""),
				false, true, 0));
		rows.append(row(cell(2400, p(""), cont) + cell(6000, p("Observacion sintetica"), "<w:gridSpan w:val=\"2\"/>"),
				false, true, 0));
		return borderedTable(grid(2400, 3000, 3000), rows.toString());
	}

	/** Two-column list with a check-box glyph, borderless as in the originals. */
	static String twoColumnList(int numId, String prefix, int items) {
		StringBuilder rows = new StringBuilder();
		for (int i = 0; i < items; i += 2) {
			rows.append(row(cell(4600, listItem(numId, 0, prefix + " " + (i + 1)), "")
					+ cell(4600, listItem(numId, 0, prefix + " " + (i + 2)), ""), false, true, 0));
		}
		return borderlessTable(grid(4600, 4600), rows.toString());
	}

	static String field(String label) {
		return p(label + ": ________________");
	}

	static String signatureBox(String caption) {
		String content = "<w:txbxContent>" + p("____________________") + p(caption) + "</w:txbxContent>";
		return "<w:p><w:r><mc:AlternateContent><mc:Choice Requires=\"wps\"><w:drawing><wp:anchor>"
				+ "<wp:extent cx=\"2540000\" cy=\"635000\"/><a:graphic><a:graphicData><wps:wsp><wps:txbx>" + content
				+ "</wps:txbx></wps:wsp></a:graphicData></a:graphic></wp:anchor></w:drawing></mc:Choice>"
				+ "<mc:Fallback><w:pict><v:shape><v:textbox>" + content + "</v:textbox></v:shape></w:pict>"
				+ "</mc:Fallback></mc:AlternateContent></w:r></w:p>";
	}

	static String controlTable(ControlTarget target, int rows) {
		String third = target == ControlTarget.WIRE ? "ALAMBRE" : "DIENTE";
		StringBuilder sb = new StringBuilder();
		sb.append(row(cell(1800, p("FECHA"), "") + cell(3600, p("PROCEDIMIENTO"), "") + cell(1500, p(third), "")
				+ cell(2400, p("FIRMA PACIENTE"), ""), true, true, 0));
		for (int i = 0; i < rows; i++) {
			sb.append(row(cell(1800, p(""), "") + cell(3600, p(""), "") + cell(1500, p(""), "") + cell(2400, p(""), ""),
					false, true, 520));
		}
		return borderedTable(grid(1800, 3600, 1500, 2400), sb.toString());
	}

	private static String filler(int from, int to) {
		StringBuilder sb = new StringBuilder();
		for (int i = from; i <= to; i++) {
			sb.append(justified("Parrafo de relleno " + i + ". Texto inventado sin contenido clinico ni legal, solo para medir "
					+ "saltos de pagina, justificado y acentos: acción, ñandú, ¿pregunta? y ¡aviso! "
					+ "Lorem ipsum dolor sit amet, consectetur adipiscing elit, sed do eiusmod tempor incididunt."));
		}
		return sb.toString();
	}

	// ---------------------------------------------------------------- whole documents

	static byte[] docx(Fixture f) {
		return build(body(f), f.kind() == Kind.HISTORY);
	}

	private static String body(Fixture f) {
		StringBuilder b = new StringBuilder();
		switch (f.kind()) {
			case HISTORY -> {
				b.append(title("HISTORIA SINTETICA"));
				b.append(field("Etiqueta uno")).append(field("Etiqueta dos")).append(field("Etiqueta tres"));
				b.append(listItem(1, 0, "Elemento numerado uno")).append(listItem(1, 1, "Sub elemento letra"))
						.append(listItem(1, 1, "Sub elemento dos")).append(listItem(1, 0, "Elemento numerado dos"));
				b.append(twoColumnList(3, "Casilla", 6));
				b.append(conditionsTable(45));
				b.append(examinationTable());
				b.append("<w:p><w:pPr><w:jc w:val=\"center\"/></w:pPr>").append(drawing("rIdBody", 300, 190, false))
						.append("</w:p>");
				b.append(filler(1, 30));
				b.append(signatureBox("Firma del paciente")).append(signatureBox("Firma del profesional"));
				b.append(keepNext("Control de sesiones sintetico"));
				b.append(controlTable(f.target(), 10));
			}
			case PROCEDURE -> {
				b.append(title("CONSENTIMIENTO SINTETICO " + f.variant()));
				b.append(field("Etiqueta uno")).append(field("Etiqueta dos"));
				b.append(filler(1, 3));
				b.append(listItem(1, 0, "Riesgo numerado uno")).append(listItem(1, 1, "Detalle con letra"))
						.append(listItem(1, 0, "Riesgo numerado dos")).append(listItem(1, 0, "Riesgo numerado tres"));
				b.append(listItem(2, 0, "Vi\u00F1eta sintetica"));
				b.append(styledTable(grid(3000, 6200),
						row(cell(3000, p("RIESGO"), HEAD_SHADE) + cell(6200, p("DESCRIPCION"), HEAD_SHADE), true, true, 0)
								+ row(cell(3000, p("Uno"), "") + cell(6200, p("Texto inventado uno"), ""), false, true, 0)
								+ row(cell(3000, p("Dos"), "") + cell(6200, p("Texto inventado dos"), ""), false, true, 0)));
				b.append(shaded("Texto resaltado sintetico"));
				b.append(signatureBox("Firma del paciente")).append(signatureBox("Firma del profesional"));
				if (f.variant() % 3 == 0) {
					b.append(signatureBox("Firma del testigo"));
				}
				b.append(keepNext("Control de sesiones sintetico"));
				b.append(controlTable(f.target(), f.variant() == 10 ? 6 : 12));
			}
			case ANESTHESIA -> {
				b.append(title("AUTORIZACION SINTETICA"));
				b.append(field("Etiqueta uno"));
				b.append(filler(1, 2));
				b.append(twoColumnList(2, "Decision sintetica", 2));
				b.append(signatureBox("Firma del paciente")).append(signatureBox("Firma del representante legal"));
			}
			case SPECIAL -> {
				b.append(title("PERFIL ESPECIAL " + (f.variant() == 12 ? "A" : "B")));
				b.append(field("Etiqueta uno"));
				b.append(filler(1, 2));
				b.append(twoColumnList(2, "Decision sintetica", 2));
				b.append(listItem(1, 0, "Elemento numerado uno")).append(listItem(1, 0, "Elemento numerado dos"));
				b.append(signatureBox("Firma del paciente")).append(signatureBox("Firma del ortodoncista"))
						.append(signatureBox("Firma del testigo"));
				b.append(keepNext("Control de sesiones sintetico"));
				b.append(controlTable(f.target(), 8));
			}
		}
		return b.toString();
	}

	/** 40 paragraphs, a 60-row table with a repeated header and a final signature. */
	static byte[] multiPage() {
		StringBuilder b = new StringBuilder();
		b.append(title("DOCUMENTO LARGO SINTETICO")).append(filler(1, 40));
		StringBuilder rows = new StringBuilder(row(cell(1800, p("REFERENCIA"), HEAD_SHADE)
				+ cell(7400, p("DETALLE"), HEAD_SHADE), true, true, 0));
		for (int i = 1; i <= 60; i++) {
			rows.append(row(cell(1800, p("Ref " + i), "") + cell(7400, p("Detalle sintetico de la fila " + i), ""), false,
					true, 0));
		}
		b.append(borderedTable(grid(1800, 7400), rows.toString()));
		b.append(signatureBox("Firma del paciente"));
		return build(b.toString(), false);
	}

	/** A document with only the given body XML (still with the standard header, footer and page setup). */
	static byte[] build(String bodyXml, boolean threeImages) {
		String sect = "<w:sectPr><w:headerReference w:type=\"default\" r:id=\"rIdH\"/><w:footerReference w:type=\"default\" "
				+ "r:id=\"rIdF\"/><w:pgSz w:w=\"12240\" w:h=\"15840\"/><w:pgMar w:top=\"1700\" w:right=\"1200\" "
				+ "w:bottom=\"1200\" w:left=\"1200\" w:header=\"500\" w:footer=\"500\"/></w:sectPr>";
		DocxBuilder docx = new DocxBuilder().part("word/document.xml", DocxBuilder.document(bodyXml + sect));
		docx.part("word/header1.xml", "<?xml version=\"1.0\" encoding=\"UTF-8\"?><w:hdr " + DocxBuilder.NAMESPACES + ">"
				+ "<w:p><w:pPr><w:jc w:val=\"right\"/></w:pPr>" + drawing("rIdLogo", 120, 36, true) + "<w:r><w:t>" + HEADER_TEXT
				+ "</w:t></w:r></w:p></w:hdr>");
		docx.part("word/_rels/header1.xml.rels", DocxBuilder.relationships("rIdLogo", IMAGE_TYPE, "media/logo.png"));
		docx.part("word/media/logo.png", png(new Color(30, 30, 30), 240, 72, "LOGO"));
		String footerImage = threeImages ? drawing("rIdSeal", 40, 40, false) : "";
		docx.part("word/footer1.xml", "<?xml version=\"1.0\" encoding=\"UTF-8\"?><w:ftr " + DocxBuilder.NAMESPACES + ">"
				+ "<w:p>" + footerImage + "<w:r><w:t>" + FOOTER_TEXT + "</w:t></w:r></w:p></w:ftr>");
		if (threeImages) {
			docx.part("word/_rels/footer1.xml.rels", DocxBuilder.relationships("rIdSeal", IMAGE_TYPE, "media/seal.png"));
			docx.part("word/media/seal.png", png(new Color(150, 110, 20), 80, 80, "SELLO"));
			docx.part("word/media/body.png", png(new Color(60, 90, 140), 600, 380, "IMAGEN CORPORAL"));
		}
		List<String> triples = new java.util.ArrayList<>(List.of("rIdH", HEADER_TYPE, "header1.xml", "rIdF", FOOTER_TYPE,
				"footer1.xml"));
		if (threeImages) {
			triples.addAll(List.of("rIdBody", IMAGE_TYPE, "media/body.png"));
		}
		docx.part("word/_rels/document.xml.rels", DocxBuilder.relationships(triples.toArray(new String[0])));
		docx.part("word/styles.xml", STYLES).part("word/numbering.xml", NUMBERING);
		return docx.build();
	}

	private static final String STYLES = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><w:styles " + DocxBuilder.NAMESPACES + ">"
			+ "<w:docDefaults><w:rPrDefault><w:rPr><w:rFonts w:ascii=\"Times New Roman\" w:hAnsi=\"Times New Roman\"/>"
			+ "<w:sz w:val=\"22\"/></w:rPr></w:rPrDefault><w:pPrDefault><w:pPr><w:spacing w:after=\"100\" w:line=\"259\" "
			+ "w:lineRule=\"auto\"/></w:pPr></w:pPrDefault></w:docDefaults>"
			+ "<w:style w:type=\"paragraph\" w:styleId=\"ListParagraph\"><w:name w:val=\"List Paragraph\"/>"
			+ "<w:pPr><w:ind w:left=\"720\"/></w:pPr></w:style>"
			+ "<w:style w:type=\"table\" w:styleId=\"TableGrid\"><w:name w:val=\"Table Grid\"/><w:tblPr><w:tblBorders>"
			+ border("top", 4) + border("left", 4) + border("bottom", 4) + border("right", 4) + border("insideH", 4)
			+ border("insideV", 4) + "</w:tblBorders></w:tblPr></w:style></w:styles>";

	private static final String NUMBERING = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><w:numbering " + DocxBuilder.NAMESPACES
			+ ">"
			+ "<w:abstractNum w:abstractNumId=\"0\"><w:lvl w:ilvl=\"0\"><w:start w:val=\"1\"/><w:numFmt w:val=\"decimal\"/>"
			+ "<w:lvlText w:val=\"%1.\"/><w:pPr><w:ind w:left=\"720\" w:hanging=\"360\"/></w:pPr></w:lvl>"
			+ "<w:lvl w:ilvl=\"1\"><w:start w:val=\"1\"/><w:numFmt w:val=\"lowerLetter\"/><w:lvlText w:val=\"%2)\"/>"
			+ "<w:pPr><w:ind w:left=\"1080\" w:hanging=\"360\"/></w:pPr></w:lvl></w:abstractNum>"
			+ "<w:abstractNum w:abstractNumId=\"1\"><w:lvl w:ilvl=\"0\"><w:start w:val=\"1\"/><w:numFmt w:val=\"bullet\"/>"
			+ "<w:lvlText w:val=\"■\"/><w:pPr><w:ind w:left=\"360\" w:hanging=\"360\"/></w:pPr></w:lvl></w:abstractNum>"
			+ "<w:num w:numId=\"1\"><w:abstractNumId w:val=\"0\"/></w:num>"
			+ "<w:num w:numId=\"2\"><w:abstractNumId w:val=\"1\"/></w:num>"
			+ "<w:num w:numId=\"3\"><w:abstractNumId w:val=\"1\"/></w:num></w:numbering>";
}
