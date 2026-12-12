package com.sonrisa.documents.importer;

import com.sonrisa.documents.importer.InvalidDocxException.Reason;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.xml.sax.ErrorHandler;
import org.xml.sax.SAXException;
import org.xml.sax.SAXParseException;

/** Hardened XML parsing and small DOM helpers. */
final class Xml {

	static final String W = "http://schemas.openxmlformats.org/wordprocessingml/2006/main";
	static final String R = "http://schemas.openxmlformats.org/officeDocument/2006/relationships";
	static final String WP = "http://schemas.openxmlformats.org/drawingml/2006/wordprocessingDrawing";
	static final String A = "http://schemas.openxmlformats.org/drawingml/2006/main";
	static final String MC = "http://schemas.openxmlformats.org/markup-compatibility/2006";
	static final String V = "urn:schemas-microsoft-com:vml";

	private static final int MAX_DEPTH = 128;

	private Xml() {
	}

	static Document parse(byte[] data) {
		if (containsDoctype(data)) {
			throw new InvalidDocxException(Reason.FORBIDDEN_XML_CONSTRUCT);
		}
		try {
			DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
			factory.setNamespaceAware(true);
			factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
			factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
			factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
			factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
			factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
			factory.setXIncludeAware(false);
			factory.setExpandEntityReferences(false);
			factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
			factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
			DocumentBuilder builder = factory.newDocumentBuilder();
			builder.setEntityResolver((publicId, systemId) -> {
				throw new SAXException("external entities are not allowed");
			});
			builder.setErrorHandler(new ErrorHandler() {
				@Override
				public void warning(SAXParseException e) {
					// ignored
				}

				@Override
				public void error(SAXParseException e) throws SAXException {
					throw e;
				}

				@Override
				public void fatalError(SAXParseException e) throws SAXException {
					throw e;
				}
			});
			Document document = builder.parse(new ByteArrayInputStream(data));
			checkDepth(document);
			return document;
		} catch (ParserConfigurationException e) {
			throw new IllegalStateException("XML parser is not available");
		} catch (SAXParseException e) {
			String message = e.getMessage();
			if (message != null && message.contains("DOCTYPE")) {
				throw new InvalidDocxException(Reason.FORBIDDEN_XML_CONSTRUCT);
			}
			throw new InvalidDocxException(Reason.MALFORMED_XML);
		} catch (SAXException | IOException e) {
			throw new InvalidDocxException(Reason.MALFORMED_XML);
		}
	}

	private static boolean containsDoctype(byte[] data) {
		String text = new String(data, StandardCharsets.ISO_8859_1);
		return text.contains("<!DOCTYPE") || text.contains("<!ENTITY");
	}

	private static void checkDepth(Document document) {
		Node root = document.getDocumentElement();
		if (root == null) {
			throw new InvalidDocxException(Reason.MALFORMED_XML);
		}
		Node node = root;
		int depth = 1;
		outer:
		while (true) {
			if (node.getFirstChild() != null) {
				node = node.getFirstChild();
				if (++depth > MAX_DEPTH) {
					throw new InvalidDocxException(Reason.MALFORMED_XML);
				}
				continue;
			}
			while (true) {
				if (node == root) {
					break outer;
				}
				if (node.getNextSibling() != null) {
					node = node.getNextSibling();
					break;
				}
				node = node.getParentNode();
				depth--;
			}
		}
	}

	static boolean is(Node node, String ns, String local) {
		return node instanceof Element && local.equals(node.getLocalName()) && ns.equals(node.getNamespaceURI());
	}

	static Element child(Element parent, String ns, String local) {
		for (Node n = parent.getFirstChild(); n != null; n = n.getNextSibling()) {
			if (is(n, ns, local)) {
				return (Element) n;
			}
		}
		return null;
	}

	static String attr(Element element, String ns, String local) {
		return element.getAttributeNS(ns, local);
	}

	/** Parses a number tolerantly; {@code null} when absent or not a finite number. */
	static Double number(String text) {
		if (text == null || text.isBlank()) {
			return null;
		}
		try {
			double value = Double.parseDouble(text.trim());
			return Double.isFinite(value) ? value : null;
		} catch (NumberFormatException e) {
			return null;
		}
	}

	/** On/off toggle property such as {@code w:b}: present without value means on. */
	static boolean toggle(Element property) {
		if (property == null) {
			return false;
		}
		String value = attr(property, W, "val");
		return !(value.equals("0") || value.equals("false") || value.equals("off") || value.equals("none"));
	}
}
