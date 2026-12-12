package com.sonrisa.documents.importer;

import static com.sonrisa.documents.importer.Xml.W;
import static com.sonrisa.documents.importer.Xml.attr;
import static com.sonrisa.documents.importer.Xml.child;
import static com.sonrisa.documents.importer.Xml.is;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.w3c.dom.Element;
import org.w3c.dom.Node;

/**
 * Minimal view of {@code word/styles.xml}: document defaults plus the {@code basedOn} chain of paragraph, character and
 * table styles. It only answers "what is the effective value of this property" for the properties the converter reads;
 * it never evaluates conditional table formatting. An absent styles part yields an empty sheet.
 */
final class OoxmlStyles {

	private static final int MAX_CHAIN = 12;
	private static final int MAX_STYLES = 4000;

	static final OoxmlStyles EMPTY = new OoxmlStyles(null);

	private final Element docRPr;
	private final Element docPPr;
	private final Map<String, Element> styles = new HashMap<>();

	OoxmlStyles(byte[] data) {
		if (data == null) {
			docRPr = null;
			docPPr = null;
			return;
		}
		Element root = Xml.parse(data).getDocumentElement();
		Element defaults = child(root, W, "docDefaults");
		Element rDefault = defaults == null ? null : child(defaults, W, "rPrDefault");
		Element pDefault = defaults == null ? null : child(defaults, W, "pPrDefault");
		docRPr = rDefault == null ? null : child(rDefault, W, "rPr");
		docPPr = pDefault == null ? null : child(pDefault, W, "pPr");
		for (Node n = root.getFirstChild(); n != null && styles.size() < MAX_STYLES; n = n.getNextSibling()) {
			if (is(n, W, "style")) {
				String id = attr((Element) n, W, "styleId");
				if (!id.isEmpty()) {
					styles.put(id, (Element) n);
				}
			}
		}
	}

	/** The style followed by its ancestors (bounded, cycle-safe). */
	private List<Element> chain(String styleId) {
		List<Element> result = new ArrayList<>();
		String id = styleId;
		while (id != null && !id.isEmpty() && result.size() < MAX_CHAIN) {
			Element style = styles.get(id);
			if (style == null || result.contains(style)) {
				break;
			}
			result.add(style);
			Element based = child(style, W, "basedOn");
			id = based == null ? null : attr(based, W, "val");
		}
		return result;
	}

	/** Candidate {@code w:pPr} elements, most specific first: direct, paragraph style chain, document defaults. */
	List<Element> pPrLevels(String paragraphStyle, Element direct) {
		List<Element> levels = new ArrayList<>();
		if (direct != null) {
			levels.add(direct);
		}
		for (Element style : chain(paragraphStyle)) {
			Element pPr = child(style, W, "pPr");
			if (pPr != null) {
				levels.add(pPr);
			}
		}
		if (docPPr != null) {
			levels.add(docPPr);
		}
		return levels;
	}

	/** Candidate {@code w:rPr} elements, most specific first: direct, character style, paragraph style, defaults. */
	List<Element> rPrLevels(String paragraphStyle, String characterStyle, Element direct) {
		List<Element> levels = new ArrayList<>();
		if (direct != null) {
			levels.add(direct);
		}
		for (Element style : chain(characterStyle)) {
			Element rPr = child(style, W, "rPr");
			if (rPr != null) {
				levels.add(rPr);
			}
		}
		for (Element style : chain(paragraphStyle)) {
			Element rPr = child(style, W, "rPr");
			if (rPr != null) {
				levels.add(rPr);
			}
		}
		if (docRPr != null) {
			levels.add(docRPr);
		}
		return levels;
	}

	/** Candidate {@code w:tblPr} elements of a table: direct first, then its table style chain. */
	List<Element> tblPrLevels(String tableStyle, Element direct) {
		List<Element> levels = new ArrayList<>();
		if (direct != null) {
			levels.add(direct);
		}
		for (Element style : chain(tableStyle)) {
			Element tblPr = child(style, W, "tblPr");
			if (tblPr != null) {
				levels.add(tblPr);
			}
		}
		return levels;
	}

	/** First property element named {@code local} among the levels, or null. */
	static Element first(List<Element> levels, String local) {
		for (Element level : levels) {
			Element found = child(level, W, local);
			if (found != null) {
				return found;
			}
		}
		return null;
	}

	/** First non-empty {@code attribute} of a property named {@code local} among the levels, or null. */
	static String attribute(List<Element> levels, String local, String attribute) {
		for (Element level : levels) {
			Element found = child(level, W, local);
			if (found != null) {
				String value = attr(found, W, attribute);
				if (!value.isEmpty()) {
					return value;
				}
			}
		}
		return null;
	}
}
