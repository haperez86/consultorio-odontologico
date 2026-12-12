package com.sonrisa.documents.core;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import java.util.List;

/**
 * Structured content of one template version (decision D1). It is derived from the clinic's original DOCX when the
 * template is imported and stored as immutable JSON next to the original file; the repository never contains the
 * clinic's wording, only this structure.
 *
 * <p>Images are referenced by id (a stored file) and never embedded. Signature text boxes of the original are
 * modelled as {@link SignatureBlock} (participants), not copied as text.
 */
public record DocumentContent(PageSpec page, List<Block> header, List<Block> footer, List<Block> body) {

	/** Page geometry in points (1/72 inch). US Letter is 612 x 792. */
	public record PageSpec(float width, float height, float marginLeft, float marginRight, float marginTop,
			float marginBottom) {
		public static PageSpec letter() {
			return new PageSpec(612f, 792f, 54f, 54f, 90f, 60f);
		}
	}

	public enum Align { LEFT, CENTER, RIGHT, JUSTIFY }

	/** What the "special" column of a per-session control table identifies: a tooth (FDI) or an orthodontic wire. */
	public enum ControlTarget { TOOTH, WIRE }

	public enum SignerRole { PATIENT, LEGAL_REPRESENTATIVE, DENTIST, ORTHODONTIST, WITNESS }

	@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "type")
	@JsonSubTypes({
			@JsonSubTypes.Type(value = ParagraphBlock.class, name = "paragraph"),
			@JsonSubTypes.Type(value = TableBlock.class, name = "table"),
			@JsonSubTypes.Type(value = SessionControlBlock.class, name = "session_controls"),
			@JsonSubTypes.Type(value = SignatureBlock.class, name = "signature"),
			@JsonSubTypes.Type(value = ImageBlock.class, name = "image"),
			@JsonSubTypes.Type(value = PageBreakBlock.class, name = "page_break") })
	public sealed interface Block permits ParagraphBlock, TableBlock, SessionControlBlock, SignatureBlock, ImageBlock,
			PageBreakBlock {
	}

	/**
	 * A run of text; {@code fieldKey}, when set, is replaced by the value captured when the document was issued.
	 * {@code fontFamily} is a class hint ({@code serif}, {@code sans} or {@code mono}) derived from the Word font name and
	 * {@code colorHex} an {@code RRGGBB} colour; both are optional and absent in content stored before they existed.
	 */
	@JsonInclude(JsonInclude.Include.NON_NULL)
	public record Run(String text, boolean bold, boolean italic, boolean underline, Float sizePt, String fieldKey,
			String fontFamily, String colorHex) {
		public Run(String text, boolean bold, boolean italic, boolean underline, Float sizePt, String fieldKey) {
			this(text, bold, italic, underline, sizePt, fieldKey, null, null);
		}

		public static Run of(String text) {
			return new Run(text, false, false, false, null, null);
		}

		public static Run field(String key) {
			return new Run(null, false, false, true, null, key);
		}
	}

	/** The computed label of a list item (for example {@code 1.}, {@code a)} or a bullet glyph) and its nesting level. */
	public record ListInfo(String label, int level) {
	}

	/**
	 * A paragraph. Every parameter after {@code indentPt} is optional (null or false when absent): line spacing is
	 * either a multiple of the line height ({@code lineMultiple}) or a fixed height ({@code lineExactPt}); a negative
	 * {@code firstLineIndentPt} is a hanging indent.
	 */
	@JsonInclude(JsonInclude.Include.NON_NULL)
	public record ParagraphBlock(List<Run> runs, Align align, float spaceAfterPt, float indentPt, Float spaceBeforePt,
			Float lineMultiple, Float lineExactPt, Float firstLineIndentPt, Float rightIndentPt, ListInfo list,
			Boolean keepWithNext, String shadingHex) implements Block {
		public ParagraphBlock(List<Run> runs, Align align, float spaceAfterPt, float indentPt) {
			this(runs, align, spaceAfterPt, indentPt, null, null, null, null, null, null, null, null);
		}
	}

	/** Vertical alignment of a cell's content. */
	public enum VAlign { TOP, CENTER, BOTTOM }

	/** Border widths in points of the four sides (0 = no border) and an optional {@code RRGGBB} colour. */
	@JsonInclude(JsonInclude.Include.NON_NULL)
	public record Borders(float top, float right, float bottom, float left, String colorHex) {
	}

	/**
	 * A table cell. {@code rowSpan} greater than one covers the cells below it (those continuation cells are omitted
	 * from their rows). {@code borders}, {@code shadingHex} and {@code vAlign} are optional; when {@code borders} is
	 * null the renderer draws its default thin border.
	 */
	@JsonInclude(JsonInclude.Include.NON_NULL)
	public record Cell(List<Block> blocks, int colSpan, Integer rowSpan, Borders borders, String shadingHex, VAlign vAlign) {
		public Cell(List<Block> blocks, int colSpan) {
			this(blocks, colSpan, null, null, null, null);
		}
	}

	/**
	 * Relative column weights; the first {@code headerRows} rows (or one when only {@code repeatHeader} is set) are
	 * repeated on each page. {@code widthPt} is the table width, {@code cellPadXPt}/{@code cellPadYPt} the cell padding,
	 * {@code rowHeightsPt} the minimum row heights (0 = automatic) and {@code noSplitRows} the indexes of rows that must
	 * not be split across pages. All of them are optional.
	 */
	@JsonInclude(JsonInclude.Include.NON_NULL)
	public record TableBlock(List<Float> columnWeights, List<List<Cell>> rows, boolean repeatHeader, Integer headerRows,
			Float widthPt, Align align, Float cellPadXPt, Float cellPadYPt, List<Float> rowHeightsPt,
			List<Integer> noSplitRows) implements Block {
		public TableBlock(List<Float> columnWeights, List<List<Cell>> rows, boolean repeatHeader) {
			this(columnWeights, rows, repeatHeader, null, null, null, null, null, null, null);
		}
	}

	/**
	 * The per-session control table (date, procedure, tooth or wire, patient signature). {@code headers} are the
	 * labels of the original format; {@code target} says whether the third column is a tooth or a wire.
	 */
	public record SessionControlBlock(List<String> headers, ControlTarget target, int minRows) implements Block {
	}

	/** A signing place for a participant role; {@code label} is the caption printed in the original format. */
	public record SignatureBlock(SignerRole role, String label) implements Block {
	}

	public record ImageBlock(String imageRef, float widthPt, float heightPt, Align align) implements Block {
	}

	public record PageBreakBlock() implements Block {
	}
}
