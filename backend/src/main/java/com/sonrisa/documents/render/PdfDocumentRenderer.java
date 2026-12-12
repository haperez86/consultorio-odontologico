package com.sonrisa.documents.render;

import com.sonrisa.documents.core.DocumentContent;
import com.sonrisa.documents.core.DocumentContent.Align;
import com.sonrisa.documents.core.DocumentContent.Block;
import com.sonrisa.documents.core.DocumentContent.Cell;
import com.sonrisa.documents.core.DocumentContent.ImageBlock;
import com.sonrisa.documents.core.DocumentContent.PageBreakBlock;
import com.sonrisa.documents.core.DocumentContent.ParagraphBlock;
import com.sonrisa.documents.core.DocumentContent.Run;
import com.sonrisa.documents.core.DocumentContent.SessionControlBlock;
import com.sonrisa.documents.core.DocumentContent.SignatureBlock;
import com.sonrisa.documents.core.DocumentContent.TableBlock;
import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.charset.CharsetEncoder;
import java.util.List;
import java.util.Map;
import org.openpdf.text.Chunk;
import org.openpdf.text.Document;
import org.openpdf.text.DocumentException;
import org.openpdf.text.Element;
import org.openpdf.text.Font;
import org.openpdf.text.Image;
import org.openpdf.text.Paragraph;
import org.openpdf.text.Phrase;
import org.openpdf.text.Rectangle;
import org.openpdf.text.pdf.BaseFont;
import org.openpdf.text.pdf.PdfContentByte;
import org.openpdf.text.pdf.PdfPCell;
import org.openpdf.text.pdf.PdfPTable;
import org.openpdf.text.pdf.PdfPageEventHelper;
import org.openpdf.text.pdf.PdfTemplate;
import org.openpdf.text.pdf.PdfWriter;
import org.openpdf.text.pdf.draw.VerticalPositionMark;

/**
 * Renders a {@link DocumentContent} to PDF (decision D3, OpenPDF). Prototype scope: US Letter, repeated header and
 * footer, paragraphs with runs and field values, tables, per-session control tables, signature blocks and page
 * breaks. The PDF reproduces the structure and order of the original, not Word's exact typesetting.
 */
public final class PdfDocumentRenderer {

	private static final float BODY_SIZE = 10.5f;

	/** Signature already recorded for a role, shown in its signature block. */
	public record SignatureView(String signerName, String signerDocument, String signedAtText, byte[] strokePng) {
	}

	/** One recorded control-table row. {@code target} is a tooth code or a wire description. */
	public record SessionRow(String date, String procedure, String target, byte[] signaturePng) {
	}

	public record RenderContext(Map<String, String> fieldValues, Map<DocumentContent.SignerRole, SignatureView> signatures,
			List<SessionRow> sessionRows, Map<String, byte[]> images, String traceabilityLine) {
		public static RenderContext empty() {
			return new RenderContext(Map.of(), Map.of(), List.of(), Map.of(), null);
		}
	}

	public byte[] render(DocumentContent content, RenderContext ctx) {
		DocumentContent.PageSpec page = content.page();
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		try {
			float contentWidth = page.width() - page.marginLeft() - page.marginRight();
			// The header and footer are drawn in the margins; grow a margin when its band would not fit.
			float headerHeight = content.header().isEmpty() ? 0f : fixedHeight(content.header(), ctx, contentWidth);
			float footerHeight = content.footer().isEmpty() ? 0f : fixedHeight(content.footer(), ctx, contentWidth);
			float top = headerHeight == 0f ? page.marginTop() : Math.max(page.marginTop(), HEADER_TOP + headerHeight + 6f);
			float bottom = footerHeight == 0f ? page.marginBottom()
					: Math.max(page.marginBottom(), FOOTER_BASE + footerHeight + 6f);
			Document document = new Document(new Rectangle(page.width(), page.height()), page.marginLeft(),
					page.marginRight(), top, bottom);
			PdfWriter writer = PdfWriter.getInstance(document, out);
			writer.setPageEvent(new HeaderFooter(content, ctx, footerHeight));
			document.open();
			addBody(document, content.body(), ctx, document.right() - document.left());
			document.close();
			return out.toByteArray();
		}
		catch (IOException | RuntimeException ex) {
			throw new IllegalStateException("The document could not be rendered", ex);
		}
	}

	// ---- blocks ---------------------------------------------------------------------------------------------------

	private static final int MAX_GROUP = 8;
	private static final int MAX_KEPT_ROWS = 22;
	private static final int SHORT_CAPTION = 160;

	/** Adds the body; paragraphs marked keep-with-next and short captions stay on the page of what follows them. */
	private void addBody(Document document, List<Block> body, RenderContext ctx, float width)
			throws DocumentException, IOException {
		int i = 0;
		while (i < body.size()) {
			Block block = body.get(i);
			if (block instanceof PageBreakBlock) {
				document.newPage();
				i++;
				continue;
			}
			int last = i;
			while (last + 1 < body.size() && last - i < MAX_GROUP && keepsWithNext(body.get(last))
					&& !(body.get(last + 1) instanceof PageBreakBlock)) {
				last++;
			}
			if (last == i && i + 1 < body.size() && isShortCaption(block) && isKeepTarget(body.get(i + 1))) {
				last = i + 1;
			}
			if (last > i && !isKeepTarget(body.get(last)) && !keepsWithNext(body.get(last))) {
				last--;
			}
			if (last > i) {
				PdfPTable group = new PdfPTable(1);
				group.setWidthPercentage(100);
				group.setKeepTogether(true);
				PdfPCell cell = new PdfPCell();
				cell.setBorder(Rectangle.NO_BORDER);
				cell.setPadding(0);
				for (int k = i; k <= last; k++) {
					for (Element element : toElements(body.get(k), ctx, width)) {
						cell.addElement(element);
					}
				}
				group.addCell(cell);
				document.add(group);
				i = last + 1;
				continue;
			}
			for (Element element : toElements(block, ctx, width)) {
				document.add(element);
			}
			i++;
		}
	}

	private static boolean keepsWithNext(Block block) {
		return block instanceof ParagraphBlock p && Boolean.TRUE.equals(p.keepWithNext());
	}

	private static boolean isShortCaption(Block block) {
		if (!(block instanceof ParagraphBlock p) || p.runs().isEmpty() || p.list() != null) {
			return false;
		}
		int length = 0;
		for (Run run : p.runs()) {
			length += run.text() == null ? 20 : run.text().length();
		}
		return length > 0 && length <= SHORT_CAPTION;
	}

	/** Blocks small enough to be moved to the next page together with their caption. */
	private static boolean isKeepTarget(Block block) {
		return switch (block) {
			case SignatureBlock ignored -> true;
			case ParagraphBlock ignored -> true;
			case ImageBlock ignored -> true;
			case SessionControlBlock s -> s.minRows() <= MAX_KEPT_ROWS;
			case TableBlock t -> t.rows().size() <= 4;
			case PageBreakBlock ignored -> false;
		};
	}

	private List<Element> toElements(Block block, RenderContext ctx, float availableWidth)
			throws DocumentException, IOException {
		return switch (block) {
			case ParagraphBlock p -> paragraph(p, ctx);
			case ImageBlock i -> List.of(imageElement(i, ctx, availableWidth));
			case TableBlock t -> List.of(table(t, ctx, availableWidth));
			case SessionControlBlock s -> List.of(sessionControls(s, ctx));
			case SignatureBlock s -> List.of(signature(s, ctx));
			case PageBreakBlock ignored -> List.of();
		};
	}

	private List<Element> paragraph(ParagraphBlock block, RenderContext ctx) {
		Paragraph paragraph = new Paragraph();
		paragraph.setAlignment(alignment(block.align()));
		paragraph.setSpacingAfter(block.spaceAfterPt());
		if (block.spaceBeforePt() != null) {
			paragraph.setSpacingBefore(block.spaceBeforePt());
		}
		paragraph.setIndentationLeft(block.indentPt());
		if (block.rightIndentPt() != null) {
			paragraph.setIndentationRight(block.rightIndentPt());
		}
		if (block.firstLineIndentPt() != null) {
			paragraph.setFirstLineIndent(block.firstLineIndentPt());
		}
		if (block.lineExactPt() != null) {
			paragraph.setLeading(block.lineExactPt(), 0f);
		}
		else if (block.lineMultiple() != null) {
			paragraph.setLeading(0, NATURAL_LINE * block.lineMultiple());
		}
		else {
			paragraph.setLeading(0, 1.25f);
		}
		if (block.list() != null && !block.list().label().isEmpty()) {
			Font labelFont = block.runs().isEmpty() ? new Font(Font.HELVETICA, BODY_SIZE) : font(block.runs().get(0));
			labelFont = new Font(labelFont.getFamily(), labelFont.getSize(), labelFont.getStyle() & ~Font.UNDERLINE,
					labelFont.getColor());
			appendText(paragraph, block.list().label(), labelFont);
			float hanging = block.firstLineIndentPt() != null && block.firstLineIndentPt() < 0
					? -block.firstLineIndentPt() : DEFAULT_HANGING;
			paragraph.add(new Chunk(new VerticalPositionMark(), hanging, true));
		}
		for (Run run : block.runs()) {
			String text = run.fieldKey() != null
					? ctx.fieldValues().getOrDefault(run.fieldKey(), "________________")
					: run.text();
			appendText(paragraph, text == null ? "" : text, font(run));
		}
		if (block.runs().isEmpty() && block.list() == null) {
			paragraph.add(new Chunk("\u00A0", new Font(Font.HELVETICA, BODY_SIZE)));
		}
		if (block.shadingHex() == null) {
			return List.of(paragraph);
		}
		PdfPTable shaded = new PdfPTable(1);
		shaded.setWidthPercentage(100);
		PdfPCell cell = new PdfPCell();
		cell.setBorder(Rectangle.NO_BORDER);
		cell.setPadding(2);
		cell.setBackgroundColor(color(block.shadingHex()));
		cell.addElement(paragraph);
		shaded.addCell(cell);
		return List.of(shaded);
	}

	private static final float NATURAL_LINE = 1.15f;
	private static final float DEFAULT_HANGING = 18f;

	/**
	 * Adds text using only glyphs the base-14 fonts can show: WinAnsi (Spanish accents, the inverted marks, quotes)
	 * as is; check-box style squares and circles drawn with ZapfDingbats; anything else becomes a question mark.
	 */
	private static void appendText(Phrase target, String text, Font font) {
		CharsetEncoder encoder = Charset.forName("windows-1252").newEncoder();
		StringBuilder buffer = new StringBuilder();
		for (int i = 0; i < text.length(); i++) {
			char ch = text.charAt(i);
			String dingbat = dingbat(ch);
			if (dingbat != null) {
				if (buffer.length() > 0) {
					target.add(new Chunk(buffer.toString(), font));
					buffer.setLength(0);
				}
				target.add(new Chunk(dingbat, new Font(Font.ZAPFDINGBATS, font.getSize() * 0.8f, 0, font.getColor())));
			}
			else if (ch == '\n' || ch == '\t' || encoder.canEncode(ch)) {
				buffer.append(ch);
			}
			else {
				buffer.append('?');
			}
		}
		if (buffer.length() > 0) {
			target.add(new Chunk(buffer.toString(), font));
		}
	}

	private static String dingbat(char ch) {
		return switch (ch) {
			case '\u25A0', '\u25AA' -> "n";
			case '\u25A1', '\u25AB', '\u2610' -> "o";
			case '\u25CF' -> "l";
			case '\u25CB' -> "m";
			case '\u2713' -> "3";
			case '\u2714' -> "4";
			default -> null;
		};
	}

	private Element imageElement(ImageBlock block, RenderContext ctx, float availableWidth)
			throws DocumentException, IOException {
		byte[] bytes = ctx.images().get(block.imageRef());
		if (bytes == null) {
			throw new IllegalStateException("Image not available: " + block.imageRef());
		}
		Image image = Image.getInstance(bytes);
		float width = Math.min(block.widthPt(), Math.max(1f, availableWidth));
		image.scaleToFit(width, block.heightPt() * (width / block.widthPt()));
		image.setSpacingAfter(2f);
		image.setAlignment(switch (block.align()) {
			case CENTER -> Image.MIDDLE;
			case RIGHT -> Image.RIGHT;
			default -> Image.LEFT;
		});
		return image;
	}

	private PdfPTable table(TableBlock block, RenderContext ctx, float availableWidth)
			throws DocumentException, IOException {
		int columns = block.columnWeights().size();
		float[] weights = new float[columns];
		float sum = 0f;
		for (int i = 0; i < columns; i++) {
			weights[i] = block.columnWeights().get(i);
			sum += weights[i];
		}
		boolean fixed = block.widthPt() != null && block.widthPt() > 0 && block.widthPt() < availableWidth - 0.5f;
		float width = fixed ? block.widthPt() : availableWidth;
		float[] columnWidth = new float[columns];
		for (int i = 0; i < columns; i++) {
			columnWidth[i] = sum > 0 ? width * weights[i] / sum : width / columns;
		}
		PdfPTable table = new PdfPTable(weights);
		if (fixed) {
			table.setTotalWidth(width);
			table.setLockedWidth(true);
			table.setHorizontalAlignment(switch (block.align() == null ? Align.LEFT : block.align()) {
				case CENTER -> Element.ALIGN_CENTER;
				case RIGHT -> Element.ALIGN_RIGHT;
				default -> Element.ALIGN_LEFT;
			});
		}
		else {
			table.setWidthPercentage(100);
		}
		table.setSpacingBefore(4);
		table.setSpacingAfter(8);
		int rowCount = block.rows().size();
		int headerRows = Math.min(rowCount - 1, block.headerRows() != null ? block.headerRows()
				: block.repeatHeader() ? 1 : 0);
		table.setHeaderRows(Math.max(0, headerRows));
		// OpenPDF has no per-row "do not split": rows flagged cantSplit make the whole table keep its rows whole.
		boolean legacy = block.noSplitRows() == null;
		boolean keepRows = legacy || !block.noSplitRows().isEmpty();
		table.setSplitRows(!keepRows);
		if (!keepRows) {
			table.setSplitLate(false);
		}
		float padX = block.cellPadXPt() != null ? block.cellPadXPt() : DEFAULT_PAD;
		float padY = block.cellPadYPt() != null ? block.cellPadYPt() : DEFAULT_PAD;
		int[] busy = new int[columns];
		for (int r = 0; r < rowCount; r++) {
			float minHeight = block.rowHeightsPt() != null && r < block.rowHeightsPt().size()
					? block.rowHeightsPt().get(r) : 0f;
			int[] spanning = new int[columns];
			int col = 0;
			for (Cell cell : block.rows().get(r)) {
				while (col < columns && busy[col] > 0) {
					col++;
				}
				if (col >= columns) {
					break;
				}
				int colSpan = Math.max(1, Math.min(cell.colSpan(), columns - col));
				int rowSpan = Math.max(1, Math.min(cell.rowSpan() == null ? 1 : cell.rowSpan(), rowCount - r));
				float cellWidth = -2 * padX;
				for (int k = 0; k < colSpan; k++) {
					cellWidth += columnWidth[col + k];
				}
				PdfPCell pdfCell = new PdfPCell();
				pdfCell.setColspan(colSpan);
				pdfCell.setRowspan(rowSpan);
				pdfCell.setPaddingLeft(padX);
				pdfCell.setPaddingRight(padX);
				pdfCell.setPaddingTop(padY);
				pdfCell.setPaddingBottom(padY);
				applyBorders(pdfCell, cell.borders());
				if (cell.shadingHex() != null) {
					pdfCell.setBackgroundColor(color(cell.shadingHex()));
				}
				if (cell.vAlign() != null) {
					pdfCell.setVerticalAlignment(switch (cell.vAlign()) {
						case CENTER -> Element.ALIGN_MIDDLE;
						case BOTTOM -> Element.ALIGN_BOTTOM;
						default -> Element.ALIGN_TOP;
					});
				}
				if (minHeight > 0 && rowSpan == 1) {
					pdfCell.setMinimumHeight(minHeight);
				}
				for (Block inner : cell.blocks()) {
					for (Element element : toElements(inner, ctx, Math.max(10f, cellWidth))) {
						pdfCell.addElement(element);
					}
				}
				table.addCell(pdfCell);
				for (int k = 0; k < colSpan; k++) {
					spanning[col + k] = rowSpan - 1;
				}
				col += colSpan;
			}
			while (col < columns) {
				if (busy[col] == 0) {
					PdfPCell filler = new PdfPCell();
					filler.setBorder(Rectangle.NO_BORDER);
					table.addCell(filler);
				}
				col++;
			}
			for (int c = 0; c < columns; c++) {
				busy[c] = Math.max(Math.max(0, busy[c] - 1), spanning[c]);
			}
		}
		table.completeRow();
		return table;
	}

	private static final float DEFAULT_PAD = 4f;

	private static void applyBorders(PdfPCell cell, DocumentContent.Borders borders) {
		if (borders == null) {
			return;
		}
		int flags = Rectangle.NO_BORDER;
		if (borders.top() > 0) {
			flags |= Rectangle.TOP;
		}
		if (borders.right() > 0) {
			flags |= Rectangle.RIGHT;
		}
		if (borders.bottom() > 0) {
			flags |= Rectangle.BOTTOM;
		}
		if (borders.left() > 0) {
			flags |= Rectangle.LEFT;
		}
		cell.setBorder(flags);
		cell.setBorderWidthTop(borders.top());
		cell.setBorderWidthRight(borders.right());
		cell.setBorderWidthBottom(borders.bottom());
		cell.setBorderWidthLeft(borders.left());
		if (borders.colorHex() != null) {
			cell.setBorderColor(color(borders.colorHex()));
		}
	}

	private static Color color(String hex) {
		try {
			return Color.decode("#" + hex);
		}
		catch (NumberFormatException ex) {
			return Color.BLACK;
		}
	}

	private PdfPTable sessionControls(SessionControlBlock block, RenderContext ctx) throws DocumentException, IOException {
		List<String> headers = block.headers();
		PdfPTable table = new PdfPTable(new float[] { 1.2f, 3f, 1.4f, 2.2f });
		table.setWidthPercentage(100);
		table.setSpacingBefore(6);
		table.setSpacingAfter(8);
		table.setHeaderRows(1);
		table.setSplitRows(false);
		table.setKeepTogether(Math.max(block.minRows(), ctx.sessionRows().size()) <= MAX_KEPT_ROWS);
		for (String header : headers) {
			PdfPCell cell = new PdfPCell(new Phrase(header, new Font(Font.HELVETICA, 9, Font.BOLD)));
			cell.setHorizontalAlignment(Element.ALIGN_CENTER);
			cell.setPadding(4);
			table.addCell(cell);
		}
		int rows = Math.max(block.minRows(), ctx.sessionRows().size());
		for (int i = 0; i < rows; i++) {
			SessionRow row = i < ctx.sessionRows().size() ? ctx.sessionRows().get(i) : null;
			table.addCell(rowCell(row == null ? "" : row.date()));
			table.addCell(rowCell(row == null ? "" : row.procedure()));
			// The third column holds a tooth (FDI) or a wire depending on the format.
			table.addCell(rowCell(row == null ? "" : row.target()));
			PdfPCell signature = rowCell("");
			if (row != null && row.signaturePng() != null) {
				Image image = Image.getInstance(row.signaturePng());
				image.scaleToFit(90, 22);
				signature.setImage(image);
			}
			table.addCell(signature);
		}
		return table;
	}

	private PdfPCell rowCell(String text) {
		PdfPCell cell = new PdfPCell(new Phrase(text, new Font(Font.HELVETICA, 9)));
		cell.setMinimumHeight(26);
		cell.setPadding(4);
		cell.setVerticalAlignment(Element.ALIGN_MIDDLE);
		return cell;
	}

	private PdfPTable signature(SignatureBlock block, RenderContext ctx) throws DocumentException, IOException {
		PdfPTable table = new PdfPTable(1);
		table.setWidthPercentage(48);
		table.setHorizontalAlignment(Element.ALIGN_LEFT);
		table.setSpacingBefore(14);
		table.setKeepTogether(true);
		DocumentContent.SignerRole role = block.role();
		SignatureView view = ctx.signatures().get(role);
		PdfPCell line = new PdfPCell();
		line.setBorder(Rectangle.BOTTOM);
		line.setMinimumHeight(46);
		line.setVerticalAlignment(Element.ALIGN_BOTTOM);
		if (view != null && view.strokePng() != null) {
			Image image = Image.getInstance(view.strokePng());
			image.scaleToFit(150, 40);
			line.addElement(image);
		}
		table.addCell(line);
		PdfPCell caption = new PdfPCell();
		caption.setBorder(Rectangle.NO_BORDER);
		caption.addElement(new Paragraph(block.label(), new Font(Font.HELVETICA, 9, Font.BOLD)));
		if (view != null) {
			caption.addElement(new Paragraph(view.signerName() + (view.signerDocument() == null ? "" : " - " + view.signerDocument()),
					new Font(Font.HELVETICA, 8.5f)));
			caption.addElement(new Paragraph(view.signedAtText(), new Font(Font.HELVETICA, 8)));
		}
		table.addCell(caption);
		return table;
	}

	/** Base-14 family for a Word font class: serif -> Times, mono -> Courier, anything else -> Helvetica. */
	private static Font font(Run run) {
		int style = (run.bold() ? Font.BOLD : 0) | (run.italic() ? Font.ITALIC : 0) | (run.underline() ? Font.UNDERLINE : 0);
		int family = "serif".equals(run.fontFamily()) ? Font.TIMES_ROMAN
				: "mono".equals(run.fontFamily()) ? Font.COURIER : Font.HELVETICA;
		Color color = run.colorHex() == null ? null : color(run.colorHex());
		return new Font(family, run.sizePt() != null ? run.sizePt() : BODY_SIZE, style, color);
	}

	private static int alignment(Align align) {
		return switch (align) {
			case CENTER -> Element.ALIGN_CENTER;
			case RIGHT -> Element.ALIGN_RIGHT;
			case JUSTIFY -> Element.ALIGN_JUSTIFIED;
			default -> Element.ALIGN_LEFT;
		};
	}

	// ---- header / footer on every page ------------------------------------------------------------------------------

	private static final float HEADER_TOP = 28f;
	private static final float FOOTER_BASE = 34f;

	/** Height of a header or footer band, measured the same way it is drawn. */
	private float fixedHeight(List<Block> blocks, RenderContext ctx, float width) throws DocumentException, IOException {
		float total = 0f;
		for (Block block : blocks) {
			total += fixedHolder(block, ctx, width).getTotalHeight();
		}
		return total;
	}

	private PdfPTable fixedHolder(Block block, RenderContext ctx, float width) throws DocumentException, IOException {
		PdfPTable holder = new PdfPTable(1);
		holder.setTotalWidth(width);
		holder.setLockedWidth(true);
		PdfPCell cell = new PdfPCell();
		cell.setBorder(Rectangle.NO_BORDER);
		cell.setPadding(0);
		for (Element element : toElements(block, ctx, width)) {
			cell.addElement(element);
		}
		holder.addCell(cell);
		holder.calculateHeights(true);
		return holder;
	}

	private final class HeaderFooter extends PdfPageEventHelper {
		private final DocumentContent content;
		private final RenderContext ctx;
		private final float footerHeight;
		private PdfTemplate total;
		private BaseFont base;

		HeaderFooter(DocumentContent content, RenderContext ctx, float footerHeight) {
			this.content = content;
			this.ctx = ctx;
			this.footerHeight = footerHeight;
		}

		@Override
		public void onOpenDocument(PdfWriter writer, Document document) {
			try {
				total = writer.getDirectContent().createTemplate(30, 12);
				base = BaseFont.createFont(BaseFont.HELVETICA, BaseFont.WINANSI, false);
			}
			catch (DocumentException | IOException ex) {
				throw new IllegalStateException(ex);
			}
		}

		@Override
		public void onEndPage(PdfWriter writer, Document document) {
			PdfContentByte cb = writer.getDirectContent();
			DocumentContent.PageSpec page = content.page();
			try {
				float y = page.height() - HEADER_TOP;
				for (Block block : content.header()) {
					y = drawFixed(cb, block, page, y);
				}
				// The footer band sits just above the traceability line, growing upwards from FOOTER_BASE.
				float footerY = FOOTER_BASE + footerHeight;
				for (Block block : content.footer()) {
					footerY = drawFixed(cb, block, page, footerY);
				}
				// Traceability (identifier and hash of the issued document) and the page count, in the bottom margin.
				cb.beginText();
				cb.setFontAndSize(base, 7);
				if (ctx.traceabilityLine() != null) {
					cb.setTextMatrix(page.marginLeft(), 22);
					cb.showText(ctx.traceabilityLine());
				}
				String label = "P\u00E1gina " + writer.getPageNumber() + " de ";
				float x = page.width() - page.marginRight() - base.getWidthPoint(label, 7) - 12;
				cb.setTextMatrix(x, 22);
				cb.showText(label);
				cb.endText();
				cb.addTemplate(total, x + base.getWidthPoint(label, 7), 22);
			}
			catch (DocumentException | IOException ex) {
				throw new IllegalStateException(ex);
			}
		}

		@Override
		public void onCloseDocument(PdfWriter writer, Document document) {
			total.beginText();
			total.setFontAndSize(base, 7);
			total.setTextMatrix(0, 0);
			total.showText(Integer.toString(writer.getPageNumber() - 1));
			total.endText();
		}

		private float drawFixed(PdfContentByte cb, Block block, DocumentContent.PageSpec page, float top)
				throws DocumentException, IOException {
			float width = page.width() - page.marginLeft() - page.marginRight();
			PdfPTable holder = fixedHolder(block, ctx, width);
			holder.writeSelectedRows(0, -1, page.marginLeft(), top, cb);
			return top - holder.getTotalHeight();
		}
	}
}
