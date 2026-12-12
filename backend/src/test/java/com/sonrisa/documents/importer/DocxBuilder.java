package com.sonrisa.documents.importer;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** Builds tiny synthetic DOCX files for the importer tests. Only invented text is ever used. */
final class DocxBuilder {

	static final String NAMESPACES = "xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\" "
			+ "xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\" "
			+ "xmlns:wp=\"http://schemas.openxmlformats.org/drawingml/2006/wordprocessingDrawing\" "
			+ "xmlns:a=\"http://schemas.openxmlformats.org/drawingml/2006/main\" "
			+ "xmlns:pic=\"http://schemas.openxmlformats.org/drawingml/2006/picture\" "
			+ "xmlns:mc=\"http://schemas.openxmlformats.org/markup-compatibility/2006\" "
			+ "xmlns:wps=\"http://schemas.microsoft.com/office/word/2010/wordprocessingShape\" "
			+ "xmlns:v=\"urn:schemas-microsoft-com:vml\"";

	static final String CONTENT_TYPES = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
			+ "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">"
			+ "<Default Extension=\"xml\" ContentType=\"application/xml\"/></Types>";

	static final String REL_NS = "http://schemas.openxmlformats.org/package/2006/relationships";

	static final byte[] PNG = { (byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 1, 2, 3, 4 };
	static final byte[] JPEG = { (byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 9, 8, 7 };

	private final Map<String, byte[]> entries = new LinkedHashMap<>();

	DocxBuilder() {
		part("[Content_Types].xml", CONTENT_TYPES);
	}

	static String document(String bodyXml) {
		return "<?xml version=\"1.0\" encoding=\"UTF-8\"?><w:document " + NAMESPACES + "><w:body>" + bodyXml
				+ "</w:body></w:document>";
	}

	static DocxBuilder withBody(String bodyXml) {
		return new DocxBuilder().part("word/document.xml", document(bodyXml));
	}

	static String relationships(String... idTypeTarget) {
		StringBuilder sb = new StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\"?><Relationships xmlns=\"")
				.append(REL_NS).append("\">");
		for (int i = 0; i < idTypeTarget.length; i += 3) {
			sb.append("<Relationship Id=\"").append(idTypeTarget[i]).append("\" Type=\"").append(idTypeTarget[i + 1])
					.append("\" Target=\"").append(idTypeTarget[i + 2]).append("\"/>");
		}
		return sb.append("</Relationships>").toString();
	}

	static String paragraph(String text) {
		return "<w:p><w:r><w:t>" + text + "</w:t></w:r></w:p>";
	}

	DocxBuilder part(String name, String xml) {
		entries.put(name, xml.getBytes(StandardCharsets.UTF_8));
		return this;
	}

	DocxBuilder part(String name, byte[] bytes) {
		entries.put(name, bytes);
		return this;
	}

	byte[] build() {
		try {
			ByteArrayOutputStream out = new ByteArrayOutputStream();
			try (ZipOutputStream zip = new ZipOutputStream(out)) {
				for (Map.Entry<String, byte[]> entry : entries.entrySet()) {
					zip.putNextEntry(new ZipEntry(entry.getKey()));
					zip.write(entry.getValue());
					zip.closeEntry();
				}
			}
			return out.toByteArray();
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}
}
