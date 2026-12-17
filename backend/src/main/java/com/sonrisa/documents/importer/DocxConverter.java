package com.sonrisa.documents.importer;

import static com.sonrisa.documents.importer.Xml.A;
import static com.sonrisa.documents.importer.Xml.MC;
import static com.sonrisa.documents.importer.Xml.R;
import static com.sonrisa.documents.importer.Xml.V;
import static com.sonrisa.documents.importer.Xml.W;
import static com.sonrisa.documents.importer.Xml.WP;
import static com.sonrisa.documents.importer.Xml.attr;
import static com.sonrisa.documents.importer.Xml.child;
import static com.sonrisa.documents.importer.Xml.is;
import static com.sonrisa.documents.importer.Xml.number;
import static com.sonrisa.documents.importer.Xml.toggle;

import com.sonrisa.documents.core.DocumentContent;
import com.sonrisa.documents.core.DocumentContent.Align;
import com.sonrisa.documents.core.DocumentContent.Block;
import com.sonrisa.documents.core.DocumentContent.Borders;
import com.sonrisa.documents.core.DocumentContent.Cell;
import com.sonrisa.documents.core.DocumentContent.ControlTarget;
import com.sonrisa.documents.core.DocumentContent.ImageBlock;
import com.sonrisa.documents.core.DocumentContent.ListInfo;
import com.sonrisa.documents.core.DocumentContent.PageBreakBlock;
import com.sonrisa.documents.core.DocumentContent.PageSpec;
import com.sonrisa.documents.core.DocumentContent.ParagraphBlock;
import com.sonrisa.documents.core.DocumentContent.Run;
import com.sonrisa.documents.core.DocumentContent.SessionControlBlock;
import com.sonrisa.documents.core.DocumentContent.SignatureBlock;
import com.sonrisa.documents.core.DocumentContent.SignerRole;
import com.sonrisa.documents.core.DocumentContent.TableBlock;
import com.sonrisa.documents.core.DocumentContent.VAlign;
import com.sonrisa.documents.importer.ImportReview.DetectedDate;
import com.sonrisa.documents.importer.ImportReview.FieldReview;
import com.sonrisa.documents.importer.ImportReview.ReviewItem;
import com.sonrisa.documents.importer.ImportReview.SignatureBoxAssessment;
import com.sonrisa.documents.importer.ImportReview.SignerSuggestion;
import com.sonrisa.documents.importer.InvalidDocxException.Reason;
import com.sonrisa.documents.overlay.SignatureArea;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;

/** One import: turns the parts of a validated package into the structured model. Not thread-safe. */
final class DocxConverter {

	private static final int MAX_NESTING = 4;
	private static final float EMU_PER_POINT = 12700f;
	private static final float TWIPS_PER_POINT = 20f;

	private static final Pattern KEY = Pattern.compile("^[a-z][a-z0-9_]{0,59}$");
	/** {@code Label:} plus blanks; group 2 is present when the blank is a date ({@code __/__/____}, {@code DD/MM/AAAA}). */
	private static final Pattern FIELD_PAIR = Pattern
			.compile("\\G\\s*([^:_]{1,80}?)\\s*:[\\s_.\\u2026]*(?:(" + DateBlanks.BLANK + ")[\\s_.\\u2026]*)?");
	/** A caption label that starts the printed identifier lines of a signature block. */
	private static final Pattern CAPTION_LABEL = Pattern
			.compile("(?i)\\b(?:nombre|documento|registro profesional|firma|fecha)\\s*:");
	private static final Pattern SIGN_WORD = Pattern.compile("(?<![A-Z])FIRMAS?(?![A-Z])");
	/** A short line that only names a participant: "ODONTÓLOGO TRATANTE", "TESTIGO (OPCIONAL)", "DATOS DEL PACIENTE". */
	private static final Pattern ROLE_TITLE = Pattern.compile("^(?:DATOS (?:DEL|DE LA) )?(?:PACIENTE O REPRESENTANTE LEGAL"
			+ "|PADRE[, ]+MADRE O REPRESENTANTE LEGAL|PACIENTE|REPRESENTANTE LEGAL|REPRESENTANTE|ACUDIENTE|ODONTOLOGO(?: TRATANTE)?"
			+ "|PROFESIONAL(?: TRATANTE)?|ORTODONCISTA(?: TRATANTE)?|TESTIGO)(?: \\(OPCIONAL\\))?$");
	private static final Pattern UNDERSCORE_LINE = Pattern.compile("_{3,}");
	private static final Pattern SAFE_NAME = Pattern.compile("[^A-Za-z0-9_.-]");

	private static final Set<String> IGNORED_BLOCK = Set.of("sectPr", "bookmarkStart", "bookmarkEnd", "proofErr",
			"permStart", "permEnd", "commentRangeStart", "commentRangeEnd", "sdtPr", "sdtEndPr", "del", "moveFrom",
			"moveFromRangeStart", "moveFromRangeEnd", "moveToRangeStart", "moveToRangeEnd", "tblPr", "tblGrid");
	private static final Set<String> IGNORED_INLINE = Set.of("pPr", "bookmarkStart", "bookmarkEnd", "proofErr",
			"permStart", "permEnd", "commentRangeStart", "commentRangeEnd", "del", "moveFrom", "moveFromRangeStart",
			"moveFromRangeEnd", "moveToRangeStart", "moveToRangeEnd", "sdtPr", "sdtEndPr");
	private static final Set<String> TRANSPARENT_INLINE = Set.of("hyperlink", "ins", "smartTag", "fldSimple",
			"customXml", "moveTo", "bdo", "dir", "sdtContent");
	private static final Set<String> IGNORED_RUN = Set.of("rPr", "fldChar", "instrText", "delText",
			"lastRenderedPageBreak", "softHyphen", "separator", "continuationSeparator", "annotationRef",
			"commentReference", "footnoteReference", "endnoteReference", "footnoteRef", "endnoteRef", "pgNum");

	private final DocxLimits limits;
	private final Map<String, byte[]> parts;
	private final FieldKeyResolver resolver;
	/** Keys the previous version of this template used, by normalized label, in printed order. */
	private final Map<String, List<String>> priorKeys;
	private final Map<String, Integer> priorTaken = new HashMap<>();

	private int blockCount;
	private boolean sessionControls;
	private final Map<String, ImportedImage> images = new LinkedHashMap<>();
	private final List<DetectedField> fields = new ArrayList<>();
	private final List<DetectedSigner> signers = new ArrayList<>();
	private final Set<String> warnings = new LinkedHashSet<>();
	private final Set<String> usedKeys = new HashSet<>();
	private final List<FieldReview> fieldReviews = new ArrayList<>();
	private final List<ReviewItem> reviewNotes = new ArrayList<>();
	private final List<DetectedDate> dates = new ArrayList<>();
	private final List<SignerSuggestion> signerSuggestions = new ArrayList<>();
	private final List<SignatureBoxAssessment> boxAssessments = new ArrayList<>();
	/** Role of the signature-table column being converted, so "Nombre:" under the dentist is not the patient's name. */
	private SignerRole columnRole;
	/** Role named by the last participant heading in the running text ("ODONTÓLOGO TRATANTE" above "Nombre:"). */
	private SignerRole sectionRole;
	private boolean signatureEvidence;
	/** Participant headings seen in a row without any label between them: the labels that follow cannot be assigned to one. */
	private int consecutiveTitles;
	private final List<SignerSuggestion> headingSuggestions = new ArrayList<>();

	private record Rel(String path) {
	}

	private record PartContext(Map<String, Rel> rels, boolean detectFields) {
	}

	private record Fmt(boolean bold, boolean italic, boolean underline, Float sizePt, String family, String color) {
	}

	private record ParaProps(Align align, float spaceAfter, float indent, boolean pageBreakBefore, Float spaceBefore,
			Float lineMultiple, Float lineExact, Float firstLine, Float rightIndent, ListInfo list,
			boolean keepNext, String shading, String styleId) {
	}

	private final OoxmlStyles styles;
	private final OoxmlNumbering numbering;

	DocxConverter(DocxLimits limits, Map<String, byte[]> parts, FieldKeyResolver resolver) {
		this(limits, parts, resolver, Map.of());
	}

	DocxConverter(DocxLimits limits, Map<String, byte[]> parts, FieldKeyResolver resolver,
			Map<String, List<String>> priorKeys) {
		this.priorKeys = priorKeys;
		this.limits = limits;
		this.parts = parts;
		this.resolver = resolver;
		byte[] stylesPart = parts.get("word/styles.xml");
		byte[] numberingPart = parts.get("word/numbering.xml");
		this.styles = stylesPart == null ? OoxmlStyles.EMPTY : new OoxmlStyles(stylesPart);
		this.numbering = numberingPart == null ? OoxmlNumbering.EMPTY : new OoxmlNumbering(numberingPart);
	}

	ImportedTemplate convert() {
		Document document = Xml.parse(parts.get("word/document.xml"));
		Element root = document.getDocumentElement();
		Element body = is(root, W, "document") ? child(root, W, "body") : null;
		if (body == null) {
			throw new InvalidDocxException(Reason.MALFORMED_XML);
		}
		PartContext main = new PartContext(loadRels("word/document.xml"), true);
		Element sect = lastSectPr(body);
		PageSpec page = pageSpec(sect);
		List<Block> header = headerOrFooter(sect, "headerReference", main);
		List<Block> bodyBlocks = container(body, main, 0);
		List<Block> footer = headerOrFooter(sect, "footerReference", main);
		DocumentContent content = new DocumentContent(page, header, footer, bodyBlocks);
		int drawn = drawnShapesWithoutText(parts.get("word/document.xml"));
		if (drawn > 0) {
			// Frames and checkboxes drawn as shapes carry no text: they cannot be measured or related to a label here.
			reviewNotes.add(new ReviewItem("DRAWN_SHAPES", String.valueOf(drawn)));
		}
		ImportReview review = new ImportReview(fieldReviews, mergedSuggestions(),
				SelectionScanner.scan(PlainLines.of(bodyBlocks)), dates, boxAssessments, reviewNotes);
		return new ImportedTemplate(content, images, fields, signers, sessionControls, new ArrayList<>(warnings), review);
	}

	// ---------------------------------------------------------------- parts, relationships, page

	private Map<String, Rel> loadRels(String partPath) {
		int slash = partPath.lastIndexOf('/');
		String dir = partPath.substring(0, slash + 1);
		byte[] data = parts.get(dir + "_rels/" + partPath.substring(slash + 1) + ".rels");
		Map<String, Rel> rels = new HashMap<>();
		if (data == null) {
			return rels;
		}
		Element root = Xml.parse(data).getDocumentElement();
		for (Node n = root.getFirstChild(); n != null; n = n.getNextSibling()) {
			if (n instanceof Element e && "Relationship".equals(e.getLocalName())) {
				String id = e.getAttribute("Id");
				String target = e.getAttribute("Target");
				if (id.isEmpty() || target.isEmpty() || "External".equalsIgnoreCase(e.getAttribute("TargetMode"))) {
					continue;
				}
				String path = resolvePath(dir, target);
				if (path != null) {
					rels.put(id, new Rel(path));
				}
			}
		}
		return rels;
	}

	private static String resolvePath(String dir, String target) {
		String joined = target.startsWith("/") ? target.substring(1) : dir + target;
		List<String> stack = new ArrayList<>();
		for (String segment : joined.split("/")) {
			if (segment.isEmpty() || segment.equals(".")) {
				continue;
			}
			if (segment.equals("..")) {
				if (stack.isEmpty()) {
					return null;
				}
				stack.remove(stack.size() - 1);
			} else {
				stack.add(segment);
			}
		}
		return String.join("/", stack);
	}

	private static Element lastSectPr(Element body) {
		Element last = null;
		for (Node n = body.getFirstChild(); n != null; n = n.getNextSibling()) {
			if (is(n, W, "sectPr")) {
				last = (Element) n;
			}
		}
		return last;
	}

	private static PageSpec pageSpec(Element sect) {
		PageSpec letter = PageSpec.letter();
		if (sect == null) {
			return letter;
		}
		Element size = child(sect, W, "pgSz");
		Element margin = child(sect, W, "pgMar");
		return new PageSpec(
				points(size, "w", letter.width(), true), points(size, "h", letter.height(), true),
				points(margin, "left", letter.marginLeft(), false), points(margin, "right", letter.marginRight(), false),
				points(margin, "top", letter.marginTop(), false), points(margin, "bottom", letter.marginBottom(), false));
	}

	private static float points(Element element, String name, float fallback, boolean positive) {
		if (element == null) {
			return fallback;
		}
		Double twips = number(attr(element, W, name));
		if (twips == null || twips < 0 || (positive && twips == 0) || twips > 1_000_000) {
			return fallback;
		}
		return (float) (twips / TWIPS_PER_POINT);
	}

	private List<Block> headerOrFooter(Element sect, String referenceName, PartContext main) {
		if (sect == null) {
			return List.of();
		}
		String chosen = null;
		String first = null;
		for (Node n = sect.getFirstChild(); n != null; n = n.getNextSibling()) {
			if (!is(n, W, referenceName)) {
				continue;
			}
			Element ref = (Element) n;
			String type = attr(ref, W, "type");
			String id = attr(ref, R, "id");
			if (type.isEmpty() || type.equals("default")) {
				chosen = id;
				break;
			}
			if (type.equals("first") && first == null) {
				first = id;
			}
		}
		String id = chosen != null ? chosen : first;
		Rel rel = id == null ? null : main.rels().get(id);
		byte[] data = rel == null ? null : parts.get(rel.path());
		if (data == null) {
			return List.of();
		}
		Element root = Xml.parse(data).getDocumentElement();
		PartContext context = new PartContext(loadRels(rel.path()), false);
		return container(root, context, 0);
	}

	// ---------------------------------------------------------------- block level

	private void emit(List<Block> out, Block block) {
		if (++blockCount > limits.maxBlocks()) {
			throw new InvalidDocxException(Reason.TOO_MANY_BLOCKS);
		}
		out.add(block);
	}

	private List<Block> container(Element parent, PartContext ctx, int depth) {
		List<Block> raw = new ArrayList<>();
		walkBlocks(parent, ctx, depth, raw);
		return collapseEmpty(raw);
	}

	private static boolean isEmptyParagraph(Block block) {
		return block instanceof ParagraphBlock p && p.runs().isEmpty();
	}

	/** Drops leading and trailing empty paragraphs and collapses runs of three or more into one. */
	private static List<Block> collapseEmpty(List<Block> raw) {
		List<Block> out = new ArrayList<>();
		List<Block> pending = new ArrayList<>();
		for (Block block : raw) {
			if (isEmptyParagraph(block)) {
				pending.add(block);
				continue;
			}
			if (!out.isEmpty() && !pending.isEmpty()) {
				out.addAll(pending.size() >= 3 ? pending.subList(0, 1) : pending);
			}
			pending.clear();
			out.add(block);
		}
		return out;
	}

	private void walkBlocks(Element parent, PartContext ctx, int depth, List<Block> out) {
		for (Node n = parent.getFirstChild(); n != null; n = n.getNextSibling()) {
			if (!(n instanceof Element e)) {
				continue;
			}
			if (is(e, W, "p")) {
				paragraph(e, ctx, depth, out);
			} else if (is(e, W, "tbl")) {
				table(e, ctx, depth, out);
			} else if (is(e, W, "sdt")) {
				Element content = child(e, W, "sdtContent");
				if (content != null) {
					walkBlocks(content, ctx, depth, out);
				}
			} else if (is(e, W, "customXml")) {
				walkBlocks(e, ctx, depth, out);
			} else if (is(e, MC, "AlternateContent")) {
				Element choice = child(e, MC, "Choice");
				if (choice != null) {
					walkBlocks(choice, ctx, depth, out);
				}
			} else if (!(W.equals(e.getNamespaceURI()) && IGNORED_BLOCK.contains(e.getLocalName()))) {
				warn(e);
			}
		}
	}

	private void warn(Element element) {
		String ns = element.getNamespaceURI();
		String prefix = W.equals(ns) ? "w:" : MC.equals(ns) ? "mc:" : WP.equals(ns) ? "wp:" : A.equals(ns) ? "a:"
				: V.equals(ns) ? "v:" : "";
		String local = SAFE_NAME.matcher(String.valueOf(element.getLocalName())).replaceAll("");
		if (local.length() > 40) {
			local = local.substring(0, 40);
		}
		warnings.add("unsupported element skipped: " + prefix + local);
	}

	// ---------------------------------------------------------------- tables

	private void table(Element tbl, PartContext ctx, int depth, List<Block> out) {
		if (depth >= MAX_NESTING) {
			warnings.add("nesting too deep, content skipped: w:tbl");
			return;
		}
		List<Element> rowElements = new ArrayList<>();
		for (Node n = tbl.getFirstChild(); n != null; n = n.getNextSibling()) {
			if (is(n, W, "tr")) {
				rowElements.add((Element) n);
			}
		}
		if (rowElements.isEmpty()) {
			return;
		}
		List<String> headers = cellTexts(rowElements.get(0));
		if (isSessionControl(headers)) {
			boolean wire = headers.size() > 2 ? normalize(headers.get(2)).contains("ALAMBRE")
					: headers.stream().anyMatch(h -> normalize(h).contains("ALAMBRE"));
			sessionControls = true;
			emit(out, new SessionControlBlock(headers, wire ? ControlTarget.WIRE : ControlTarget.TOOTH,
					rowElements.size() - 1));
			return;
		}
		emit(out, buildTable(tbl, rowElements, ctx, depth));
	}

	/** One cell of the source table with its position on the column grid. */
	private record Src(Element tc, int row, int col, int span, String merge) {
	}

	private TableBlock buildTable(Element tbl, List<Element> rowElements, PartContext ctx, int depth) {
		// Pass 1: place every cell on the grid (gridBefore and gridSpan) and note its vertical merge state.
		List<List<Src>> grid = new ArrayList<>();
		int gridColumns = 0;
		for (int r = 0; r < rowElements.size(); r++) {
			Element tr = rowElements.get(r);
			Element trPr = child(tr, W, "trPr");
			Element before = trPr == null ? null : child(trPr, W, "gridBefore");
			Double skipped = before == null ? null : number(attr(before, W, "val"));
			int col = skipped == null || skipped < 0 || skipped > 100 ? 0 : skipped.intValue();
			List<Src> cells = new ArrayList<>();
			for (Node n = tr.getFirstChild(); n != null; n = n.getNextSibling()) {
				if (!is(n, W, "tc")) {
					continue;
				}
				Element tc = (Element) n;
				int span = colSpan(tc);
				Element props = child(tc, W, "tcPr");
				Element vMerge = props == null ? null : child(props, W, "vMerge");
				String merge = vMerge == null ? "" : "restart".equals(attr(vMerge, W, "val")) ? "restart" : "continue";
				cells.add(new Src(tc, r, col, span, merge));
				col += span;
			}
			gridColumns = Math.max(gridColumns, col);
			grid.add(cells);
		}
		// Vertical merges: a restart cell spans the following continuation cells of the same column.
		Map<Src, Integer> rowSpans = new HashMap<>();
		Set<Src> swallowed = new HashSet<>();
		for (int r = 0; r < grid.size(); r++) {
			for (Src cell : grid.get(r)) {
				if (!cell.merge().equals("restart")) {
					continue;
				}
				int span = 1;
				for (int next = r + 1; next < grid.size(); next++) {
					Src below = grid.get(next).stream()
							.filter(c -> c.col() == cell.col() && c.merge().equals("continue")).findFirst().orElse(null);
					if (below == null) {
						break;
					}
					swallowed.add(below);
					span++;
				}
				rowSpans.put(cell, span);
			}
		}

		Element tblPr = child(tbl, W, "tblPr");
		Element styleRef = tblPr == null ? null : child(tblPr, W, "tblStyle");
		List<Element> tblLevels = styles.tblPrLevels(styleRef == null ? null : attr(styleRef, W, "val"), tblPr);
		Element tblBorders = OoxmlStyles.first(tblLevels, "tblBorders");
		boolean anyBorderSpec = tblBorders != null;
		for (List<Src> cells : grid) {
			for (Src cell : cells) {
				Element props = child(cell.tc(), W, "tcPr");
				anyBorderSpec |= props != null && child(props, W, "tcBorders") != null;
			}
		}

		Map<Integer, SignerRole> columnRoles = signatureColumns(grid);
		List<List<Cell>> rows = new ArrayList<>();
		List<Integer> noSplit = new ArrayList<>();
		List<Float> heights = new ArrayList<>();
		boolean anyHeight = false;
		int maxColumns = 0;
		for (int r = 0; r < rowElements.size(); r++) {
			Element tr = rowElements.get(r);
			List<Cell> cells = new ArrayList<>();
			int columns = 0;
			for (Src src : grid.get(r)) {
				if (swallowed.contains(src)) {
					continue;
				}
				SignerRole outerRole = columnRole;
				columnRole = columnRoles.getOrDefault(src.col(), outerRole);
				List<Block> blocks;
				try {
					blocks = container(src.tc(), ctx, depth + 1);
				}
				finally {
					columnRole = outerRole;
				}
				if (blocks.isEmpty()) {
					List<Block> filler = new ArrayList<>();
					emit(filler, new ParagraphBlock(List.of(), Align.LEFT, 0f, 0f));
					blocks = filler;
				}
				columns += src.span();
				int rowSpan = rowSpans.getOrDefault(src, 1);
				Element props = child(src.tc(), W, "tcPr");
				Borders borders = anyBorderSpec
						? cellBorders(props, tblBorders, src, rowSpan, gridColumns, rowElements.size()) : new Borders(0, 0, 0, 0, null);
				String shading = props == null ? null : shadingFill(child(props, W, "shd"));
				Element va = props == null ? null : child(props, W, "vAlign");
				VAlign vAlign = va == null ? null : switch (attr(va, W, "val")) {
					case "center" -> VAlign.CENTER;
					case "bottom" -> VAlign.BOTTOM;
					default -> null;
				};
				cells.add(new Cell(blocks, src.span(), rowSpan > 1 ? Integer.valueOf(rowSpan) : null, borders, shading, vAlign));
			}
			maxColumns = Math.max(maxColumns, columns);
			rows.add(cells);
			Element trPr = child(tr, W, "trPr");
			Element cant = trPr == null ? null : child(trPr, W, "cantSplit");
			if (cant != null && toggle(cant)) {
				noSplit.add(r);
			}
			Element height = trPr == null ? null : child(trPr, W, "trHeight");
			Float h = height == null ? null : twipsToPoints(attr(height, W, "val"), false);
			heights.add(h == null ? 0f : h);
			anyHeight |= h != null && h > 0;
		}

		int headerRows = 0;
		while (headerRows < rowElements.size() && hasHeaderFlag(rowElements.get(headerRows))) {
			headerRows++;
		}
		List<Float> weights = columnWeights(tbl, maxColumns);
		float total = 0f;
		boolean fromGrid = child(tbl, W, "tblGrid") != null && !weights.isEmpty();
		for (Float w : weights) {
			total += w;
		}
		Float widthPt = fromGrid && total > 0 && total < 1_000_000 ? total / TWIPS_PER_POINT : null;
		Element jc = OoxmlStyles.first(tblLevels, "jc");
		Align tableAlign = jc == null ? null : switch (attr(jc, W, "val")) {
			case "center" -> Align.CENTER;
			case "right", "end" -> Align.RIGHT;
			default -> null;
		};
		Element mar = OoxmlStyles.first(tblLevels, "tblCellMar");
		Float padX = null;
		Float padY = null;
		if (mar != null) {
			Element left = child(mar, W, "left") != null ? child(mar, W, "left") : child(mar, W, "start");
			Element top = child(mar, W, "top");
			padX = left == null ? null : twipsToPoints(attr(left, W, "w"), false);
			padY = top == null ? null : twipsToPoints(attr(top, W, "w"), false);
		}
		return new TableBlock(weights, rows, hasHeaderFlag(rowElements.get(0)), headerRows > 0 ? headerRows : null,
				widthPt, tableAlign, padX, padY, anyHeight ? heights : null, noSplit.isEmpty() ? List.of() : noSplit);
	}

	/** Width in points of a border element; 0 when it is absent-as-none, null when it is not specified. */
	private static Float borderWidth(Element border) {
		if (border == null) {
			return null;
		}
		String value = attr(border, W, "val");
		if (value.equals("nil") || value.equals("none")) {
			return 0f;
		}
		Double eighths = number(attr(border, W, "sz"));
		float width = eighths == null ? 0.5f : (float) Math.min(8.0, eighths / 8.0);
		return Math.max(0.25f, width);
	}

	private static String borderColor(Element border) {
		if (border == null) {
			return null;
		}
		String color = attr(border, W, "color");
		return HEX.matcher(color).matches() ? color.toUpperCase(Locale.ROOT) : null;
	}

	private static Borders cellBorders(Element tcPr, Element tblBorders, Src cell, int rowSpan, int gridColumns,
			int rowCount) {
		Element own = tcPr == null ? null : child(tcPr, W, "tcBorders");
		boolean firstRow = cell.row() == 0;
		boolean lastRow = cell.row() + rowSpan >= rowCount;
		boolean firstCol = cell.col() == 0;
		boolean lastCol = cell.col() + cell.span() >= gridColumns;
		Element top = side(own, tblBorders, "top", firstRow ? "top" : "insideH");
		Element bottom = side(own, tblBorders, "bottom", lastRow ? "bottom" : "insideH");
		Element left = side(own, tblBorders, "left", firstCol ? "left" : "insideV");
		Element right = side(own, tblBorders, "right", lastCol ? "right" : "insideV");
		String color = null;
		for (Element border : new Element[] { top, right, bottom, left }) {
			if (color == null) {
				color = borderColor(border);
			}
		}
		return new Borders(widthOrZero(top), widthOrZero(right), widthOrZero(bottom), widthOrZero(left), color);
	}

	private static Element side(Element own, Element tblBorders, String ownName, String tableName) {
		Element direct = own == null ? null : child(own, W, ownName);
		if (direct != null) {
			return direct;
		}
		return tblBorders == null ? null : child(tblBorders, W, tableName);
	}

	private static float widthOrZero(Element border) {
		Float width = borderWidth(border);
		return width == null ? 0f : width;
	}

	private static int colSpan(Element tc) {
		Element props = child(tc, W, "tcPr");
		Element span = props == null ? null : child(props, W, "gridSpan");
		Double value = span == null ? null : number(attr(span, W, "val"));
		return value == null || value < 1 || value > 1000 ? 1 : value.intValue();
	}

	private static boolean hasHeaderFlag(Element tr) {
		Element props = child(tr, W, "trPr");
		Element flag = props == null ? null : child(props, W, "tblHeader");
		return flag != null && toggle(flag);
	}

	private static List<Float> columnWeights(Element tbl, int maxColumns) {
		List<Float> weights = new ArrayList<>();
		Element grid = child(tbl, W, "tblGrid");
		if (grid != null) {
			for (Node n = grid.getFirstChild(); n != null; n = n.getNextSibling()) {
				if (is(n, W, "gridCol")) {
					Double width = number(attr((Element) n, W, "w"));
					weights.add(width == null || width <= 0 ? 1f : width.floatValue());
				}
			}
		}
		if (weights.isEmpty()) {
			for (int i = 0; i < Math.max(1, maxColumns); i++) {
				weights.add(1f);
			}
		}
		return weights;
	}

	private static List<String> cellTexts(Element tr) {
		List<String> texts = new ArrayList<>();
		for (Node n = tr.getFirstChild(); n != null; n = n.getNextSibling()) {
			if (is(n, W, "tc")) {
				texts.add(plainText((Element) n));
			}
		}
		return texts;
	}

	private static boolean isSessionControl(List<String> headers) {
		List<String> normalized = headers.stream().map(DocxConverter::normalize).toList();
		return normalized.stream().anyMatch(h -> h.contains("FECHA"))
				&& normalized.stream().anyMatch(h -> h.contains("PROCEDIMIENTO"))
				&& normalized.stream().anyMatch(h -> h.contains("DIENTE") || h.contains("ALAMBRE"))
				&& normalized.stream().anyMatch(h -> SIGN_WORD.matcher(h).find());
	}

	// ---------------------------------------------------------------- paragraphs

	/** Accumulates the runs of one paragraph and emits it, splitting around page breaks and drawings. */
	private final class ParaBuilder {
		final PartContext ctx;
		final ParaProps props;
		final List<Run> runs = new ArrayList<>();
		boolean emitted;
		boolean listUsed;

		ParaBuilder(PartContext ctx, ParaProps props) {
			this.ctx = ctx;
			this.props = props;
		}

		void addText(String text, Fmt fmt) {
			if (text.isEmpty()) {
				return;
			}
			if (!runs.isEmpty()) {
				Run last = runs.get(runs.size() - 1);
				if (last.fieldKey() == null && last.bold() == fmt.bold() && last.italic() == fmt.italic()
							&& last.underline() == fmt.underline() && Objects.equals(last.sizePt(), fmt.sizePt())
							&& Objects.equals(last.fontFamily(), fmt.family())
							&& Objects.equals(last.colorHex(), fmt.color())) {
						runs.set(runs.size() - 1, new Run(last.text() + text, fmt.bold(), fmt.italic(), fmt.underline(),
								fmt.sizePt(), null, fmt.family(), fmt.color()));
						return;
					}
				}
				runs.add(new Run(text, fmt.bold(), fmt.italic(), fmt.underline(), fmt.sizePt(), null, fmt.family(),
						fmt.color()));
			}

			private ParagraphBlock block(List<Run> blockRuns) {
				ListInfo list = listUsed ? null : props.list();
				listUsed = true;
				return new ParagraphBlock(List.copyOf(blockRuns), props.align(), props.spaceAfter(), props.indent(),
						props.spaceBefore(), props.lineMultiple(), props.lineExact(), props.firstLine(),
						props.rightIndent(), list, props.keepNext() ? Boolean.TRUE : null, props.shading());
			}

		void flush(List<Block> out, boolean last) {
			boolean blank = runs.stream().allMatch(r -> r.text() != null && r.text().isBlank());
			if (!runs.isEmpty() && !blank) {
				List<Run> finalRuns = ctx.detectFields() ? detectFields(runs) : runs;
				emit(out, block(finalRuns));
					emitted = true;
				} else if (last && !emitted) {
					emit(out, block(List.of()));
				}
			runs.clear();
		}
	}

	private void paragraph(Element p, PartContext ctx, int depth, List<Block> out) {
		ParaProps props = paragraphProps(p);
		if (props.pageBreakBefore()) {
			emit(out, new PageBreakBlock());
		}
		ParaBuilder builder = new ParaBuilder(ctx, props);
		walkInline(p, ctx, depth, builder, out);
		builder.flush(out, true);
	}

	private static final Pattern HEX = Pattern.compile("^[0-9A-Fa-f]{6}$");

	private static Float twipsToPoints(String twips, boolean allowNegative) {
		Double value = number(twips);
		if (value == null || value > 1_000_000 || value < -1_000_000 || (!allowNegative && value < 0)) {
			return null;
		}
		return (float) (value / TWIPS_PER_POINT);
	}

	private ParaProps paragraphProps(Element p) {
		Element pPr = child(p, W, "pPr");
		Element styleRef = pPr == null ? null : child(pPr, W, "pStyle");
		String styleId = styleRef == null ? null : attr(styleRef, W, "val");
		List<Element> levels = styles.pPrLevels(styleId, pPr);

		Align align = Align.LEFT;
		String jc = OoxmlStyles.attribute(levels, "jc", "val");
		if (jc != null) {
			align = switch (jc) {
				case "center" -> Align.CENTER;
				case "right", "end" -> Align.RIGHT;
				case "both", "distribute" -> Align.JUSTIFY;
				default -> Align.LEFT;
			};
		}
		float after = 0f;
		Float afterValue = twipsToPoints(OoxmlStyles.attribute(levels, "spacing", "after"), false);
		if (afterValue != null && afterValue > 0) {
			after = afterValue;
		}
		Float before = twipsToPoints(OoxmlStyles.attribute(levels, "spacing", "before"), false);
		before = before == null || before <= 0 ? null : before;
		Float lineMultiple = null;
		Float lineExact = null;
		Double line = number(OoxmlStyles.attribute(levels, "spacing", "line"));
		if (line != null && line > 0 && line < 1_000_000) {
			String rule = OoxmlStyles.attribute(levels, "spacing", "lineRule");
			if (rule == null || rule.equals("auto")) {
				lineMultiple = (float) (line / 240.0);
			} else {
				lineExact = (float) (line / TWIPS_PER_POINT);
			}
		}
		float indent = 0f;
		Float firstLine = null;
		Float rightIndent;
		String leftText = OoxmlStyles.attribute(levels, "ind", "left");
		if (leftText == null) {
			leftText = OoxmlStyles.attribute(levels, "ind", "start");
		}
		Float left = twipsToPoints(leftText, false);
		String rightText = OoxmlStyles.attribute(levels, "ind", "right");
		if (rightText == null) {
			rightText = OoxmlStyles.attribute(levels, "ind", "end");
		}
		Float right = twipsToPoints(rightText, false);
		rightIndent = right == null || right <= 0 ? null : right;
		Float hanging = twipsToPoints(OoxmlStyles.attribute(levels, "ind", "hanging"), false);
		Float firstValue = twipsToPoints(OoxmlStyles.attribute(levels, "ind", "firstLine"), false);
		if (hanging != null && hanging > 0) {
			firstLine = -hanging;
		} else if (firstValue != null && firstValue > 0) {
			firstLine = firstValue;
		}
		if (left != null && left > 0) {
			indent = left;
		}

		ListInfo list = null;
		Element numPr = OoxmlStyles.first(levels, "numPr");
		String numIdText = null;
		String levelText = null;
		for (Element level : levels) {
			Element np = child(level, W, "numPr");
			if (np == null) {
				continue;
			}
			Element numIdEl = child(np, W, "numId");
			Element ilvlEl = child(np, W, "ilvl");
			if (numIdText == null && numIdEl != null) {
				numIdText = attr(numIdEl, W, "val");
			}
			if (levelText == null && ilvlEl != null) {
				levelText = attr(ilvlEl, W, "val");
			}
		}
		if (numPr != null && numIdText != null) {
			Double numId = number(numIdText);
			Double ilvl = levelText == null ? Double.valueOf(0) : number(levelText);
			OoxmlNumbering.Label label = numId == null || ilvl == null ? null
					: numbering.next(numId.intValue(), ilvl.intValue());
			if (label != null) {
				list = new ListInfo(label.text(), label.level());
				Element directInd = pPr == null ? null : child(pPr, W, "ind");
				boolean directLeft = directInd != null
						&& (!attr(directInd, W, "left").isEmpty() || !attr(directInd, W, "start").isEmpty());
				if (!directLeft && label.leftPt() != null && label.leftPt() > 0) {
					indent = label.leftPt();
				}
				boolean directHanging = directInd != null && !attr(directInd, W, "hanging").isEmpty();
				if (!directHanging) {
					firstLine = label.hangingPt() != null && label.hangingPt() > 0 ? -label.hangingPt() : firstLine;
				}
			}
		}

		Element pbb = OoxmlStyles.first(levels, "pageBreakBefore");
		boolean pageBreakBefore = pbb != null && toggle(pbb);
		Element keep = OoxmlStyles.first(levels, "keepNext");
		boolean keepNext = keep != null && toggle(keep);
		String shading = shadingFill(OoxmlStyles.first(levels, "shd"));
		return new ParaProps(align, after, indent, pageBreakBefore, before, lineMultiple, lineExact, firstLine,
				rightIndent, list, keepNext, shading, styleId);
	}

	/** The {@code RRGGBB} fill of a {@code w:shd}; null when it is absent, automatic or not a plain colour. */
	private static String shadingFill(Element shd) {
		if (shd == null) {
			return null;
		}
		String fill = attr(shd, W, "fill");
		return HEX.matcher(fill).matches() ? fill.toUpperCase(Locale.ROOT) : null;
	}

	private void walkInline(Element parent, PartContext ctx, int depth, ParaBuilder pb, List<Block> out) {
		for (Node n = parent.getFirstChild(); n != null; n = n.getNextSibling()) {
			if (!(n instanceof Element e)) {
				continue;
			}
			boolean word = W.equals(e.getNamespaceURI());
			String local = e.getLocalName();
			if (is(e, W, "r")) {
				runContent(e, format(e, pb.props.styleId()), new StringBuilder(), ctx, depth, pb, out);
			} else if (word && TRANSPARENT_INLINE.contains(local)) {
				walkInline(e, ctx, depth, pb, out);
			} else if (is(e, W, "sdt")) {
				Element content = child(e, W, "sdtContent");
				if (content != null) {
					walkInline(content, ctx, depth, pb, out);
				}
			} else if (is(e, MC, "AlternateContent")) {
				Element choice = child(e, MC, "Choice");
				if (choice != null) {
					walkInline(choice, ctx, depth, pb, out);
				}
			} else if (!(word && IGNORED_INLINE.contains(local))) {
				warn(e);
			}
		}
	}

	private Fmt format(Element r, String paragraphStyle) {
		Element props = child(r, W, "rPr");
		Element charStyle = props == null ? null : child(props, W, "rStyle");
		List<Element> levels = styles.rPrLevels(paragraphStyle, charStyle == null ? null : attr(charStyle, W, "val"),
				props);
		if (levels.isEmpty()) {
			return new Fmt(false, false, false, null, null, null);
		}
		Float size = null;
		Double halfPoints = number(OoxmlStyles.attribute(levels, "sz", "val"));
		if (halfPoints != null && halfPoints > 0 && halfPoints < 2000) {
			size = (float) (halfPoints / 2.0);
		}
		String color = OoxmlStyles.attribute(levels, "color", "val");
		color = color != null && HEX.matcher(color).matches() ? color.toUpperCase(Locale.ROOT) : null;
		Element fonts = OoxmlStyles.first(levels, "rFonts");
		String family = null;
		if (fonts != null) {
			String name = attr(fonts, W, "ascii");
			if (name.isEmpty()) {
				name = attr(fonts, W, "hAnsi");
			}
			family = fontFamily(name);
		}
		return new Fmt(toggle(OoxmlStyles.first(levels, "b")), toggle(OoxmlStyles.first(levels, "i")),
				toggle(OoxmlStyles.first(levels, "u")), size, family, color);
	}

	/** Classifies a Word font name as {@code serif}, {@code mono} or {@code sans}; null when there is no name. */
	static String fontFamily(String name) {
		if (name == null || name.isBlank()) {
			return null;
		}
		String n = name.toLowerCase(Locale.ROOT);
		if (n.contains("courier") || n.contains("consolas") || n.contains("mono") || n.contains("lucida console")
				|| n.contains("menlo")) {
			return "mono";
		}
		if (n.contains("sans") || n.contains("gothic") || n.contains("arial") || n.contains("calibri")
				|| n.contains("helvetica") || n.contains("verdana") || n.contains("tahoma")) {
			return "sans";
		}
		if (n.contains("times") || n.contains("cambria") || n.contains("georgia") || n.contains("garamond")
				|| n.contains("palatino") || n.contains("book antiqua") || n.contains("bookman") || n.contains("serif")
				|| n.contains("century") || n.contains("minion") || n.contains("baskerville")) {
			return "serif";
		}
		return "sans";
	}

	/** Reads the children of a run (or of an mc:Choice inside it); text is flushed when the outer run ends. */
	private void runContent(Element parent, Fmt fmt, StringBuilder text, PartContext ctx, int depth, ParaBuilder pb,
			List<Block> out) {
		for (Node n = parent.getFirstChild(); n != null; n = n.getNextSibling()) {
			if (!(n instanceof Element e)) {
				continue;
			}
			if (is(e, W, "t")) {
				text.append(e.getTextContent());
			} else if (is(e, W, "tab")) {
				text.append(' ');
			} else if (is(e, W, "br")) {
				if ("page".equals(attr(e, W, "type"))) {
					pb.addText(text.toString(), fmt);
					text.setLength(0);
					pb.flush(out, false);
					emit(out, new PageBreakBlock());
					pb.emitted = true;
				} else {
					text.append('\n');
				}
			} else if (is(e, W, "cr")) {
				text.append('\n');
			} else if (is(e, W, "noBreakHyphen")) {
				text.append('-');
			} else if (is(e, W, "drawing") || is(e, W, "pict")) {
				pb.addText(text.toString(), fmt);
				text.setLength(0);
				pb.flush(out, false);
				int before = out.size();
				visitGraphic(e, ctx, depth, anchorAlign(e, pb.props.align()), extentOf(e), out, 0);
				if (out.size() > before) {
					pb.emitted = true;
				}
			} else if (is(e, MC, "AlternateContent")) {
				Element choice = child(e, MC, "Choice");
				if (choice != null) {
					runContent(choice, fmt, text, ctx, depth, pb, out);
				}
			} else if (!(W.equals(e.getNamespaceURI()) && IGNORED_RUN.contains(e.getLocalName()))) {
				warn(e);
			}
		}
		if (is(parent, W, "r")) {
			pb.addText(text.toString(), fmt);
			text.setLength(0);
		}
	}

	// ---------------------------------------------------------------- drawings, images, text boxes

	/** Horizontal alignment of a floating (anchored) drawing, when it states one; otherwise the paragraph's. */
	private static Align anchorAlign(Element drawing, Align fallback) {
		Element anchor = findFirst(drawing, WP, "anchor", 0);
		Element positionH = anchor == null ? null : child(anchor, WP, "positionH");
		Element align = positionH == null ? null : child(positionH, WP, "align");
		if (align == null) {
			return fallback;
		}
		return switch (align.getTextContent().trim()) {
			case "center" -> Align.CENTER;
			case "right", "outside" -> Align.RIGHT;
			case "left", "inside" -> Align.LEFT;
			default -> fallback;
		};
	}

	private static float[] extentOf(Element drawing) {
		Element extent = findFirst(drawing, WP, "extent", 0);
		if (extent == null) {
			return null;
		}
		Double cx = number(extent.getAttribute("cx"));
		Double cy = number(extent.getAttribute("cy"));
		if (cx == null || cy == null || cx <= 0 || cy <= 0) {
			return null;
		}
		return new float[] { (float) (cx / EMU_PER_POINT), (float) (cy / EMU_PER_POINT) };
	}

	private static Element findFirst(Element root, String ns, String local, int level) {
		if (level > 64) {
			return null;
		}
		for (Node n = root.getFirstChild(); n != null; n = n.getNextSibling()) {
			if (is(n, ns, local)) {
				return (Element) n;
			}
			if (n instanceof Element e && !is(e, MC, "Fallback")) {
				Element found = findFirst(e, ns, local, level + 1);
				if (found != null) {
					return found;
				}
			}
		}
		return null;
	}

	/** Finds images and text boxes inside a drawing or VML picture, in document order, never in mc:Fallback. */
	private void visitGraphic(Element node, PartContext ctx, int depth, Align align, float[] extent, List<Block> out,
			int level) {
		if (level > 64) {
			return;
		}
		for (Node n = node.getFirstChild(); n != null; n = n.getNextSibling()) {
			if (!(n instanceof Element e) || is(e, MC, "Fallback")) {
				continue;
			}
			if (is(e, W, "txbxContent")) {
				textBox(e, ctx, depth, out);
			} else if (is(e, A, "blip")) {
				image(attr(e, R, "embed"), ctx, extent, align, out);
			} else if (is(e, V, "imagedata")) {
				image(attr(e, R, "id"), ctx, extent != null ? extent : vmlSize(e), align, out);
			} else {
				visitGraphic(e, ctx, depth, align, extent, out, level + 1);
			}
		}
	}

	private static float[] vmlSize(Element imageData) {
		if (!(imageData.getParentNode() instanceof Element shape)) {
			return null;
		}
		Float width = null;
		Float height = null;
		for (String declaration : shape.getAttribute("style").split(";")) {
			String[] kv = declaration.split(":", 2);
			if (kv.length != 2) {
				continue;
			}
			String key = kv[0].trim().toLowerCase(Locale.ROOT);
			if (key.equals("width")) {
				width = cssPoints(kv[1]);
			} else if (key.equals("height")) {
				height = cssPoints(kv[1]);
			}
		}
		return width == null || height == null ? null : new float[] { width, height };
	}

	private static Float cssPoints(String value) {
		String v = value.trim().toLowerCase(Locale.ROOT);
		float factor = 1f;
		if (v.endsWith("pt")) {
			v = v.substring(0, v.length() - 2);
		} else if (v.endsWith("px")) {
			v = v.substring(0, v.length() - 2);
			factor = 0.75f;
		} else if (v.endsWith("in")) {
			v = v.substring(0, v.length() - 2);
			factor = 72f;
		} else {
			return null;
		}
		Double number = number(v);
		return number == null || number <= 0 ? null : (float) (number * factor);
	}

	private void image(String relId, PartContext ctx, float[] size, Align align, List<Block> out) {
		Rel rel = relId == null || relId.isEmpty() ? null : ctx.rels().get(relId);
		byte[] bytes = rel == null ? null : parts.get(rel.path());
		if (bytes == null) {
			warnings.add("image reference could not be resolved");
			return;
		}
		if (bytes.length > limits.maxImageBytes()) {
			throw new InvalidDocxException(Reason.UNSUPPORTED_IMAGE);
		}
		String contentType = sniffImage(bytes);
		if (contentType == null) {
			throw new InvalidDocxException(Reason.UNSUPPORTED_IMAGE);
		}
		String sha = sha256(bytes);
		String ref = "img-" + sha.substring(0, 12);
		if (!images.containsKey(ref)) {
			if (images.size() >= limits.maxImages()) {
				throw new InvalidDocxException(Reason.UNSUPPORTED_IMAGE);
			}
			images.put(ref, new ImportedImage(ref, contentType, bytes, sha));
		}
		float width = size != null ? size[0] : 100f;
		float height = size != null ? size[1] : 100f;
		emit(out, new ImageBlock(ref, width, height, align));
	}

	private static String sniffImage(byte[] b) {
		if (b.length >= 8 && (b[0] & 0xFF) == 0x89 && b[1] == 'P' && b[2] == 'N' && b[3] == 'G' && b[4] == 0x0D
				&& b[5] == 0x0A && b[6] == 0x1A && b[7] == 0x0A) {
			return "image/png";
		}
		if (b.length >= 3 && (b[0] & 0xFF) == 0xFF && (b[1] & 0xFF) == 0xD8 && (b[2] & 0xFF) == 0xFF) {
			return "image/jpeg";
		}
		return null;
	}

	private static String sha256(byte[] bytes) {
		try {
			byte[] digest = MessageDigest.getInstance("SHA-256").digest(bytes);
			StringBuilder hex = new StringBuilder(digest.length * 2);
			for (byte d : digest) {
				hex.append(Character.forDigit((d >> 4) & 0xF, 16)).append(Character.forDigit(d & 0xF, 16));
			}
			return hex.toString();
		} catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException("SHA-256 is not available");
		}
	}

	/** A role heading seen in a text box that carries no signing place of its own ("TESTIGO (OPCIONAL)"). */
	private record PendingHeading(String title, boolean optional) {
	}

	private PendingHeading pendingHeading;

	private void textBox(Element box, PartContext ctx, int depth, List<Block> out) {
		if (depth >= MAX_NESTING) {
			warnings.add("nesting too deep, content skipped: w:txbxContent");
			return;
		}
		List<String> paragraphs = new ArrayList<>();
		collectParagraphTexts(box, paragraphs, 0);
		String joined = String.join(" ", paragraphs);
		String all = normalize(joined);
		boolean underscores = UNDERSCORE_LINE.matcher(joined).find();
		boolean captionLabels = CAPTION_LABEL.matcher(joined).find();
		boolean signWord = SIGN_WORD.matcher(all).find();
		// "FIRMAS" alone is the title of a section, and "TESTIGO (OPCIONAL)" alone is the title of a column: neither is a place to sign.
		boolean sectionTitle = all.equals("FIRMA") || all.equals("FIRMAS");
		boolean titleOnly = !underscores && !captionLabels && !signWord;
		boolean signature = !sectionTitle && (signWord || all.contains("TESTIGO") || underscores);
		boolean roleTitleOnly = titleOnly && isRoleTitle(all);
		if (!signature || roleTitleOnly) {
			boolean heading = !all.isEmpty() && !joined.contains(":") && joined.equals(joined.toUpperCase(Locale.ROOT));
			if (roleTitleOnly) {
				pendingHeading = new PendingHeading(joined.replaceAll("\\s+", " ").trim(), all.contains("OPCIONAL"));
			}
			else if (heading) {
				pendingHeading = null; // another section title: the previous participant heading no longer applies
			}
			// an empty decorative box, or a label such as "Nombre:" in its own box, says nothing about who signs
			out.addAll(container(box, ctx, depth + 1));
			return;
		}
		List<String> caption = new ArrayList<>();
		for (String text : paragraphs) {
			String cleaned = text.replaceAll("_+", " ").replaceAll("\\s+", " ").trim();
			if (!cleaned.isEmpty()) {
				caption.add(cleaned);
			}
		}
		String full = String.join(" ", caption);
		// The title is what is printed before the identifier labels ("Nombre: Documento: Firma: Fecha:"), never those labels.
		Matcher labels = CAPTION_LABEL.matcher(full);
		String title = labels.find() ? full.substring(0, labels.start()).trim() : full;
		if (normalize(title).equals("FIRMA") || normalize(title).equals("FIRMAS")) {
			title = ""; // only the word printed under the line: the participant comes from the heading above
		}
		String printedRole = full;
		PendingHeading heading = pendingHeading;
		pendingHeading = null;
		boolean optional = all.contains("OPCIONAL");
		if (title.isEmpty() && heading != null) {
			title = heading.title();
			printedRole = heading.title() + " " + full;
			optional |= heading.optional();
		}
		String normalized = normalize(printedRole);
		RoleGuess guess = guessRole(normalized);
		String label = title.isEmpty() ? "Firma" : title;
		List<String> identifiers = new ArrayList<>();
		Matcher found = CAPTION_LABEL.matcher(full);
		while (found.find()) {
			identifiers.add(found.group().replaceAll("\\s*:$", ""));
		}
		if (identifiers.size() > 1) {
			reviewNotes.add(new ReviewItem("SIGNATURE_IDENTIFIERS", String.join("; ", identifiers)));
		}
		Matcher dateBlank = Pattern.compile("(?i)fecha\\s*:\\s*(" + DateBlanks.BLANK + ")?").matcher(full);
		if (dateBlank.find()) {
			dates.add(new DetectedDate("Fecha", dateBlank.group(1) == null ? "SEGMENTED_BLANK" : DateBlanks.format(dateBlank.group(1)), null));
		}
		signatureEvidence = true;
		signers.add(new DetectedSigner(guess.role(), label, optional));
		signerSuggestions.add(new SignerSuggestion(guess.role(), label, optional, "TEXT_BOX", guess.confident(), guess.alternative()));
		boxAssessments.add(assessBox(box, label, guess.role()));
		emit(out, new SignatureBlock(guess.role(), label));
	}

	/** A short line that names who signs ("ODONTÓLOGO TRATANTE", "TESTIGO (OPCIONAL)"). */
	private static boolean isRoleTitle(String normalized) {
		return ROLE_TITLE.matcher(normalized).matches();
	}

	/** A role title that names someone who signs (not a data section such as "DATOS DEL PACIENTE" or a bare "PACIENTE"). */
	private static boolean isSignerTitle(String normalized) {
		return isRoleTitle(normalized) && !normalized.startsWith("DATOS") && !normalized.equals("PACIENTE");
	}

	private record RoleGuess(SignerRole role, boolean confident, SignerRole alternative, boolean named) {
	}

	/** Who signs, from the words printed next to the signature. Unnamed signers fall back to PATIENT but are not confident. */
	private static RoleGuess guessRole(String normalized) {
		if (normalized.contains("TESTIGO")) {
			return new RoleGuess(SignerRole.WITNESS, true, null, true);
		}
		if (normalized.contains("ORTODONC")) {
			return new RoleGuess(SignerRole.ORTHODONTIST, true, null, true);
		}
		boolean patient = normalized.contains("PACIENTE");
		boolean representative = normalized.contains("REPRESENTANTE") || normalized.contains("ACUDIENTE")
				|| normalized.contains("PADRE") || normalized.contains("MADRE");
		if (patient && representative) {
			return new RoleGuess(SignerRole.PATIENT, false, SignerRole.LEGAL_REPRESENTATIVE, true);
		}
		if (representative) {
			return new RoleGuess(SignerRole.LEGAL_REPRESENTATIVE, true, null, true);
		}
		if (normalized.contains("ODONT") || normalized.contains("PROFESIONAL")) {
			return new RoleGuess(SignerRole.DENTIST, true, null, true);
		}
		if (patient) {
			return new RoleGuess(SignerRole.PATIENT, true, null, true);
		}
		return new RoleGuess(SignerRole.PATIENT, false, null, false);
	}

	/** Roles of the columns of a signature table, read from the headings printed above the "Firma:" lines. */
	private Map<Integer, SignerRole> signatureColumns(List<List<Src>> grid) {
		boolean signLabel = false;
		List<Object[]> headings = new ArrayList<>();
		for (List<Src> row : grid) {
			for (Src cell : row) {
				List<String> texts = new ArrayList<>();
				collectParagraphTexts(cell.tc(), texts, 0);
				for (String raw : texts) {
					String text = raw.replaceAll("\\s+", " ").trim();
					String normalized = normalize(text);
					if (text.contains(":") && SIGN_WORD.matcher(normalized).find()) {
						signLabel = true;
					}
					else if (!text.isEmpty() && isRoleTitle(normalized)) {
						headings.add(new Object[] { cell.col(), text, normalized });
					}
				}
			}
		}
		Map<Integer, SignerRole> roles = new HashMap<>();
		if (!signLabel) {
			return roles;
		}
		signatureEvidence = true;
		for (Object[] heading : headings) {
			RoleGuess guess = guessRole((String) heading[2]);
			if (roles.putIfAbsent((Integer) heading[0], guess.role()) == null) {
				boolean optional = ((String) heading[2]).contains("OPCIONAL");
				signerSuggestions.add(new SignerSuggestion(guess.role(), (String) heading[1], optional, "TABLE_COLUMN",
						guess.confident(), guess.alternative()));
			}
		}
		return roles;
	}

	/** One suggestion per signer: structure-based ones (table column, text box) replace the heading-only guess. */
	private List<SignerSuggestion> mergedSuggestions() {
		List<SignerSuggestion> structural = new ArrayList<>(signerSuggestions);
		List<SignerSuggestion> out = new ArrayList<>();
		Set<String> seen = new HashSet<>();
		for (SignerSuggestion s : structural) {
			if (seen.add(s.role() + "|" + normalize(s.label()))) {
				out.add(s);
			}
		}
		if (signatureEvidence) {
			for (SignerSuggestion heading : headingSuggestions) {
				int same = -1;
				for (int i = 0; i < out.size(); i++) {
					if (out.get(i).role() == heading.role()) {
						same = i;
					}
				}
				if (same < 0) {
					if (seen.add(heading.role() + "|" + normalize(heading.label()))) {
						out.add(heading);
					}
				}
				else if (heading.optionalMention() && !out.get(same).optionalMention()) {
					SignerSuggestion s = out.get(same);
					out.set(same, new SignerSuggestion(s.role(), s.label(), true, s.source(), s.confident(), s.alternative()));
				}
			}
		}
		return out;
	}

	// ---------------------------------------------------------------- signature box geometry

	private SignatureBoxAssessment assessBox(Element box, String caption, SignerRole role) {
		float[] size = declaredSize(box);
		if (size == null) {
			return new SignatureBoxAssessment(caption, role, null, null, "MANUAL_REVIEW",
					"the text box declares no measurable size");
		}
		Float lineHeight = lineHeight(box);
		if (lineHeight == null) {
			return new SignatureBoxAssessment(caption, role, size[0], null, "MANUAL_REVIEW",
					"the font size is not declared, so the space left by the printed text cannot be measured");
		}
		List<String> texts = new ArrayList<>();
		collectParagraphTexts(box, texts, 0);
		long lines = texts.stream().map(t -> t.replaceAll("[_\\s]+", " ").trim()).filter(t -> !t.isEmpty()).count();
		float free = size[1] - lines * lineHeight;
		if (size[0] < SignatureArea.MIN_WIDTH || size[1] < SignatureArea.MIN_HEIGHT) {
			return new SignatureBoxAssessment(caption, role, size[0], Math.max(0f, free), "INSUFFICIENT",
					"the text box is smaller than the minimum legible signature area");
		}
		if (free < SignatureArea.MIN_HEIGHT) {
			return new SignatureBoxAssessment(caption, role, size[0], Math.max(0f, free), "OCCUPIED",
					"the printed text leaves less than the minimum height free");
		}
		return new SignatureBoxAssessment(caption, role, size[0], free, "PLAUSIBLE",
				"declared size leaves room; to be validated against the rendered page");
	}

	/** Width and height in points from the drawing that holds the box, or null when none is declared or it is not positive. */
	private static float[] declaredSize(Element box) {
		Node node = box.getParentNode();
		for (int level = 0; node != null && level < 10; level++, node = node.getParentNode()) {
			if (!(node instanceof Element e)) {
				continue;
			}
			String name = e.getLocalName();
			if ("anchor".equals(name) || "inline".equals(name)) {
				for (Node c = e.getFirstChild(); c != null; c = c.getNextSibling()) {
					if (c instanceof Element ce && "extent".equals(ce.getLocalName())) {
						Double cx = number(ce.getAttribute("cx"));
						Double cy = number(ce.getAttribute("cy"));
						if (cx != null && cy != null && cx > 0 && cy > 0) {
							return new float[] { (float) (cx / EMU_PER_POINT), (float) (cy / EMU_PER_POINT) };
						}
					}
				}
				return null;
			}
			if ("shape".equals(name) || "rect".equals(name)) {
				Matcher w = Pattern.compile("width:\\s*([0-9.]+)pt").matcher(e.getAttribute("style"));
				Matcher h = Pattern.compile("height:\\s*([0-9.]+)pt").matcher(e.getAttribute("style"));
				if (w.find() && h.find()) {
					float width = Float.parseFloat(w.group(1));
					float height = Float.parseFloat(h.group(1));
					return width > 0 && height > 0 ? new float[] { width, height } : null;
				}
			}
		}
		return null;
	}

	/** Estimated line height from the largest declared font size of the box; null when no size is declared. */
	private static Float lineHeight(Element box) {
		double max = 0;
		java.util.ArrayDeque<Element> stack = new java.util.ArrayDeque<>();
		stack.push(box);
		while (!stack.isEmpty()) {
			Element e = stack.pop();
			if (is(e, W, "sz")) {
				Double half = number(attr(e, W, "val"));
				if (half != null) {
					max = Math.max(max, half);
				}
			}
			for (Node c = e.getFirstChild(); c != null; c = c.getNextSibling()) {
				if (c instanceof Element ce && !is(ce, MC, "Fallback")) {
					stack.push(ce);
				}
			}
		}
		return max <= 0 ? null : (float) (max / 2.0 * 1.2);
	}

	// ---------------------------------------------------------------- plain text helpers

	private static void collectParagraphTexts(Element node, List<String> out, int level) {
		if (level > 64) {
			return;
		}
		for (Node n = node.getFirstChild(); n != null; n = n.getNextSibling()) {
			if (!(n instanceof Element e) || is(e, MC, "Fallback")) {
				continue;
			}
			if (is(e, W, "p")) {
				StringBuilder sb = new StringBuilder();
				appendText(e, sb, 0);
				out.add(sb.toString());
			} else {
				collectParagraphTexts(e, out, level + 1);
			}
		}
	}

	private static String plainText(Element element) {
		StringBuilder sb = new StringBuilder();
		appendText(element, sb, 0);
		return sb.toString().replaceAll("\\s+", " ").trim();
	}

	private static void appendText(Element node, StringBuilder sb, int level) {
		if (level > 64) {
			return;
		}
		for (Node n = node.getFirstChild(); n != null; n = n.getNextSibling()) {
			if (!(n instanceof Element e) || is(e, MC, "Fallback")) {
				continue;
			}
			if (is(e, W, "t")) {
				sb.append(e.getTextContent());
			} else if (is(e, W, "tab") || is(e, W, "br") || is(e, W, "cr")) {
				sb.append(' ');
			} else if (is(e, W, "instrText") || is(e, W, "delText") || is(e, W, "del")) {
				continue;
			} else {
				appendText(e, sb, level + 1);
				if (is(e, W, "p")) {
					sb.append(' ');
				}
			}
		}
	}

	static String normalize(String text) {
		String decomposed = Normalizer.normalize(text, Normalizer.Form.NFD).replaceAll("\\p{M}+", "");
		return decomposed.toUpperCase(Locale.ROOT).replaceAll("\\s+", " ").trim();
	}

	// ---------------------------------------------------------------- field detection

	/** Rewrites a paragraph that only prints {@code Label:} plus blanks into label runs plus field runs. */
	private List<Run> detectFields(List<Run> runs) {
		StringBuilder all = new StringBuilder();
		for (Run run : runs) {
			if (run.fieldKey() != null) {
				return runs;
			}
			all.append(run.text());
		}
		String text = all.toString().trim();
		trackHeadings(text);
		Matcher matcher = FIELD_PAIR.matcher(text);
		List<String> prefixes = new ArrayList<>();
		List<String> labels = new ArrayList<>();
		List<String> dateBlanks = new ArrayList<>();
		Set<Integer> signatureLabels = new HashSet<>();
		int end = 0;
		while (matcher.find()) {
			String label = matcher.group(1).trim().replaceAll("\\s+", " ");
			String prefix = "";
			if (FieldClassifier.hasGlyph(label)) {
				// "■ Superior ■ Inferior Cuadrante": the options stay printed, only the label is the blank's name.
				String remainder = labelAfterOptions(label);
				prefix = label.substring(0, label.length() - remainder.length());
				label = remainder;
			}
			FieldClassifier.Verdict verdict = FieldClassifier.classify(label);
			if (verdict == FieldClassifier.Verdict.SIGNATURE_LABEL) {
				// "Firma:" is where someone signs, not something typed; the other labels of the line can still be fields.
				prefixes.add(prefix);
				labels.add(label);
				dateBlanks.add(null);
				signatureLabels.add(labels.size() - 1);
				end = matcher.end();
				continue;
			}
			if (verdict != FieldClassifier.Verdict.FIELD) {
				if (verdict != FieldClassifier.Verdict.NO_LETTER) {
					reviewNotes.add(new ReviewItem(verdict.name(), label));
				}
				return runs;
			}
			prefixes.add(prefix);
			labels.add(label);
			dateBlanks.add(matcher.group(2));
			end = matcher.end();
		}
		if (labels.isEmpty() || end != text.length() || signatureLabels.size() == labels.size()) {
			return runs;
		}
		Run first = runs.get(0);
		List<Run> result = new ArrayList<>();
		for (int i = 0; i < labels.size(); i++) {
			String caption = (i == 0 ? "" : "   ") + prefixes.get(i) + labels.get(i) + ": ";
			result.add(new Run(caption, first.bold(), first.italic(), first.underline(), first.sizePt(), null));
			if (signatureLabels.contains(i)) {
				continue;
			}
			boolean date = dateBlanks.get(i) != null;
			String key = fieldKey(labels.get(i), date ? "DATE" : null);
			result.add(Run.field(key));
			if (date) {
				dates.add(new DetectedDate(labels.get(i), DateBlanks.format(dateBlanks.get(i)), key));
			}
		}
		return result;
	}

	/**
	 * Remembers which participant a heading names, so the generic labels under it ("Nombre:") belong to that participant,
	 * and records the heading as a signer suggestion when the document has signature places.
	 */
	private void trackHeadings(String text) {
		for (String line : text.split("\\n")) {
			String trimmed = line.replaceAll("\\s+", " ").trim();
			String normalized = normalize(trimmed);
			if (trimmed.contains(":")) {
				consecutiveTitles = 0;
			}
			if (SIGN_WORD.matcher(normalized).find() && (trimmed.contains(":") || normalized.equals("FIRMAS"))) {
				signatureEvidence = true;
			}
			boolean heading = !trimmed.isEmpty() && !trimmed.contains(":") && trimmed.length() > 3
					&& trimmed.equals(trimmed.toUpperCase(Locale.ROOT)) && trimmed.split(" ").length <= 10
					&& trimmed.chars().anyMatch(Character::isLetter);
			if (!heading) {
				continue;
			}
			boolean title = isRoleTitle(normalized);
			consecutiveTitles = title ? consecutiveTitles + 1 : 0;
			if (consecutiveTitles == 2) {
				reviewNotes.add(new ReviewItem("AMBIGUOUS_COLUMNS", trimmed));
			}
			sectionRole = title && consecutiveTitles < 2 ? guessRole(normalized).role() : null;
			pendingHeading = title ? new PendingHeading(trimmed, normalized.contains("OPCIONAL")) : null;
			if (isSignerTitle(normalized)) {
				RoleGuess guess = guessRole(normalized);
				headingSuggestions.add(new SignerSuggestion(guess.role(), trimmed, normalized.contains("OPCIONAL"), "HEADING",
						guess.confident(), guess.alternative()));
			}
		}
	}

	/** The text after the last option glyph, without the option words that precede the label ("Inferior Cuadrante" -> "Cuadrante"). */
	private static String labelAfterOptions(String label) {
		int last = -1;
		for (int i = 0; i < label.length(); i++) {
			if (FieldClassifier.GLYPHS.indexOf(label.charAt(i)) >= 0) {
				last = i;
			}
		}
		String after = label.substring(last + 1).trim();
		String[] words = after.split(" ");
		int skip = 0;
		while (skip < words.length - 1 && FieldClassifier.OPTION_WORDS.contains(FieldClassifier.normalize(words[skip]))) {
			skip++;
		}
		return String.join(" ", java.util.Arrays.copyOfRange(words, skip, words.length));
	}

	/** Shapes that hold no text box: boxes and frames drawn as graphics. Counted only, never turned into fields. */
	private static int drawnShapesWithoutText(byte[] documentXml) {
		if (documentXml == null) {
			return 0;
		}
		String xml = new String(documentXml, java.nio.charset.StandardCharsets.UTF_8);
		int count = 0;
		int from = 0;
		while (true) {
			int start = xml.indexOf("<wps:wsp", from);
			if (start < 0) {
				break;
			}
			int end = xml.indexOf("</wps:wsp>", start);
			if (end < 0) {
				break;
			}
			if (!xml.substring(start, end).contains("txbx")) {
				count++;
			}
			from = end;
		}
		return count;
	}

	private String fieldKey(String label, String type) {
		String scoped = scopedKey(label);
		Optional<String> supplied = scoped != null ? Optional.empty() : resolver.resolve(label);
		boolean resolved = supplied != null && supplied.isPresent() && KEY.matcher(supplied.get()).matches();
		String computed = scoped != null ? scoped : resolved ? supplied.get() : null;
		String prior = priorKey(label, computed);
		if (prior != null) {
			return register(prior, label, resolved || scoped != null, type);
		}
		if (computed != null) {
			return register(computed, label, true, type);
		}
		String base = slug(label);
		String key = base;
		int suffix = 2;
		while (!usedKeys.add(key)) {
			String tail = "_" + suffix++;
			key = base.substring(0, Math.min(base.length(), 60 - tail.length())) + tail;
		}
		fields.add(new DetectedField(key, label, fields.size()));
		fieldReviews.add(new FieldReview(key, label, type == null ? "TEXT" : type, false));
		return key;
	}

	/**
	 * Key stability across versions of one template. A label the previous version already had keeps that version's key,
	 * unless the new reading is role-scoped (Nombre under the dentist's column): that is a change of meaning, so the new key
	 * is kept and the change is reported for a human to confirm instead of silently reassigning the old identifier.
	 */
	private String priorKey(String label, String computed) {
		List<String> keys = priorKeys.get(normalize(label));
		if (keys == null || keys.isEmpty()) {
			return null;
		}
		if (computed != null && keys.contains(computed)) {
			return computed;
		}
		int taken = priorTaken.merge(normalize(label), 1, Integer::sum) - 1;
		String prior = keys.get(Math.min(taken, keys.size() - 1));
		if (computed != null && scopedKey(label) != null) {
			reviewNotes.add(new ReviewItem("KEY_CHANGED", label + ": " + prior + " -> " + computed));
			return null;
		}
		return prior;
	}

	/** A key already in use is shared (two "Nombre:" under one signer are one value); a new one is recorded once. */
	private String register(String key, String label, boolean recognized, String type) {
		if (usedKeys.add(key)) {
			fields.add(new DetectedField(key, label, fields.size()));
			fieldReviews.add(new FieldReview(key, label, type == null ? "TEXT" : type, recognized));
		}
		return key;
	}

	/** Under a signer's column the generic labels belong to that signer, not to the patient. */
	private String scopedKey(String label) {
		SignerRole role = columnRole != null ? columnRole : sectionRole;
		if (role == null || role == SignerRole.PATIENT) {
			return null;
		}
		String normalized = normalize(label);
		boolean name = normalized.equals("NOMBRE") || normalized.equals("NOMBRE COMPLETO");
		boolean document = normalized.equals("DOCUMENTO") || normalized.equals("DOCUMENTO DE IDENTIDAD")
				|| normalized.equals("CEDULA") || normalized.equals("IDENTIFICACION");
		if (!name && !document) {
			return null;
		}
		String prefix = switch (role) {
			case LEGAL_REPRESENTATIVE -> "representative";
			case WITNESS -> "witness";
			default -> "dentist";
		};
		return prefix + (name ? "_name" : "_document");
	}

	static String slug(String label) {
		String ascii = Normalizer.normalize(label, Normalizer.Form.NFD).replaceAll("\\p{M}+", "")
				.toLowerCase(Locale.ROOT);
		String snake = ascii.replaceAll("[^a-z0-9]+", "_").replaceAll("^_+|_+$", "");
		if (snake.isEmpty()) {
			snake = "field";
		}
		if (Character.isDigit(snake.charAt(0))) {
			snake = "f_" + snake;
		}
		return snake.length() > 60 ? snake.substring(0, 60).replaceAll("_+$", "") : snake;
	}
}
