package com.sonrisa.documents.importer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sonrisa.documents.importer.InvalidDocxException.Reason;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Optional;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;

class DocxImporterSecurityTest {

	private static final String SECRET = "Texto sintetico confidencial 7431";

	private final DocxImporter importer = new DocxImporter();

	private InvalidDocxException reject(byte[] docx) {
		return rejectWith(importer, docx);
	}

	private static InvalidDocxException rejectWith(DocxImporter importer, byte[] docx) {
		Throwable thrown = org.assertj.core.api.Assertions.catchThrowable(
				() -> importer.importDocx(docx, label -> Optional.empty()));
		assertThat(thrown).isInstanceOf(InvalidDocxException.class);
		InvalidDocxException e = (InvalidDocxException) thrown;
		assertThat(e.getCause()).isNull();
		assertThat(e.getMessage()).contains(e.getReason().name());
		return e;
	}

	private static byte[] withDocumentXml(String xml) {
		return new DocxBuilder().part("word/document.xml", xml).build();
	}

	private static DocxLimits limits(long maxEntryBytes, int ratio, int maxEntries) {
		return new DocxLimits(10_000_000, maxEntries, maxEntryBytes, 50_000_000, ratio, 1000, 20, 1_000_000);
	}

	@Test
	void externalEntityIsForbiddenAndTheTargetFileIsNeverRead() {
		String xml = "<?xml version=\"1.0\"?><!DOCTYPE w:document [<!ENTITY xxe SYSTEM \"file:///C:/Windows/win.ini\">]>"
				+ "<w:document " + DocxBuilder.NAMESPACES + "><w:body><w:p><w:r><w:t>&xxe;</w:t></w:r></w:p></w:body>"
				+ "</w:document>";

		InvalidDocxException e = reject(withDocumentXml(xml));

		assertThat(e.getReason()).isEqualTo(Reason.FORBIDDEN_XML_CONSTRUCT);
		assertThat(e.toString()).doesNotContain("win.ini", "[fonts]", "extensions", "xxe", "file:");
	}

	@Test
	void billionLaughsDoctypeIsForbidden() {
		String xml = "<?xml version=\"1.0\"?><!DOCTYPE lolz [<!ENTITY a \"aaaaaaaaaa\"><!ENTITY b \"&a;&a;&a;&a;&a;&a;\">"
				+ "<!ENTITY c \"&b;&b;&b;&b;&b;&b;\">]><w:document " + DocxBuilder.NAMESPACES
				+ "><w:body><w:p><w:r><w:t>&c;</w:t></w:r></w:p></w:body></w:document>";

		assertThat(reject(withDocumentXml(xml)).getReason()).isEqualTo(Reason.FORBIDDEN_XML_CONSTRUCT);
	}

	@Test
	void doctypeWithParameterEntityIsForbidden() {
		String xml = "<?xml version=\"1.0\"?><!DOCTYPE d [<!ENTITY % p SYSTEM \"http://127.0.0.1:1/x.dtd\"> %p;]>"
				+ "<w:document " + DocxBuilder.NAMESPACES + "><w:body/></w:document>";

		assertThat(reject(withDocumentXml(xml)).getReason()).isEqualTo(Reason.FORBIDDEN_XML_CONSTRUCT);
	}

	@Test
	void plainDoctypeWithoutEntitiesIsForbiddenToo() {
		String xml = "<?xml version=\"1.0\"?><!DOCTYPE w:document><w:document " + DocxBuilder.NAMESPACES
				+ "><w:body/></w:document>";

		assertThat(reject(withDocumentXml(xml)).getReason()).isEqualTo(Reason.FORBIDDEN_XML_CONSTRUCT);
	}

	@Test
	void doctypeInAHeaderPartIsAlsoForbidden() {
		byte[] docx = DocxBuilder.withBody(DocxBuilder.paragraph("Cuerpo")
				+ "<w:sectPr><w:headerReference w:type=\"default\" r:id=\"rIdH\"/></w:sectPr>")
				.part("word/_rels/document.xml.rels", DocxBuilder.relationships("rIdH",
						"http://schemas.openxmlformats.org/officeDocument/2006/relationships/header", "header1.xml"))
				.part("word/header1.xml", "<!DOCTYPE x [<!ENTITY e \"v\">]><w:hdr " + DocxBuilder.NAMESPACES + "/>")
				.build();

		assertThat(reject(docx).getReason()).isEqualTo(Reason.FORBIDDEN_XML_CONSTRUCT);
	}

	@Test
	void truncatedXmlIsMalformedAndTheMessageNeverQuotesTheDocument() {
		String full = DocxBuilder.document("<w:p><w:r><w:t>" + SECRET + "</w:t></w:r></w:p>");
		String truncated = full.substring(0, full.indexOf(SECRET) + SECRET.length() + 3);

		InvalidDocxException e = reject(withDocumentXml(truncated));

		assertThat(e.getReason()).isEqualTo(Reason.MALFORMED_XML);
		assertThat(e.getMessage()).doesNotContain("Texto", "sintetico", "7431");
		assertThat(e.toString()).doesNotContain("Texto", "sintetico", "7431");
	}

	@Test
	void notWellFormedXmlAndWrongRootAreMalformed() {
		assertThat(reject(withDocumentXml("<w:document " + DocxBuilder.NAMESPACES + "><w:body></w:document>"))
				.getReason()).isEqualTo(Reason.MALFORMED_XML);
		assertThat(reject(withDocumentXml("<root>" + SECRET + "</root>")).getReason()).isEqualTo(Reason.MALFORMED_XML);
		assertThat(reject(withDocumentXml("not xml at all " + SECRET)).getReason()).isEqualTo(Reason.MALFORMED_XML);
	}

	@Test
	void absurdlyDeepXmlIsMalformedWithoutOverflowingTheStack() {
		String open = "<w:p>".repeat(5000);
		String close = "</w:p>".repeat(5000);

		assertThat(rejectWith(new DocxImporter(limits(10_000_000, 1_000_000, 200)), DocxBuilder.withBody(open + close).build())
				.getReason()).isEqualTo(Reason.MALFORMED_XML);
	}

	@Test
	void zipBombByInflatedSizeIsRejectedWithATinyLimit() throws IOException {
		byte[] docx = DocxBuilder.withBody(DocxBuilder.paragraph("Uno")).part("customXml/item1.xml", new byte[300_000])
				.build();

		assertThat(docx.length).isLessThan(5_000);
		assertThat(rejectWith(new DocxImporter(limits(100_000, 1_000_000, 200)), docx).getReason())
				.isEqualTo(Reason.ENTRY_TOO_LARGE);
	}

	@Test
	void zipBombByCompressionRatioIsRejected() {
		byte[] docx = DocxBuilder.withBody(DocxBuilder.paragraph("Uno")).part("customXml/item1.xml", new byte[300_000])
				.build();

		assertThat(rejectWith(new DocxImporter(limits(10_000_000, 100, 200)), docx).getReason())
				.isEqualTo(Reason.COMPRESSION_RATIO);
	}

	@Test
	void totalInflatedBytesAreLimited() {
		byte[] docx = DocxBuilder.withBody(DocxBuilder.paragraph("Uno")).part("customXml/a.xml", new byte[3000])
				.part("customXml/b.xml", new byte[3000]).build();
		DocxLimits limits = new DocxLimits(10_000_000, 200, 10_000, 5_000, 1_000_000, 1000, 20, 1_000_000);

		assertThat(rejectWith(new DocxImporter(limits), docx).getReason()).isEqualTo(Reason.ENTRY_TOO_LARGE);
	}

	@Test
	void tooManyEntriesAreRejected() {
		DocxBuilder builder = DocxBuilder.withBody(DocxBuilder.paragraph("Uno"));
		for (int i = 0; i < 6; i++) {
			builder.part("customXml/item" + i + ".xml", "<a/>");
		}

		assertThat(rejectWith(new DocxImporter(limits(1_000_000, 100, 5)), builder.build()).getReason())
				.isEqualTo(Reason.TOO_MANY_ENTRIES);
	}

	@Test
	void oversizedInputIsRejectedBeforeReadingIt() {
		byte[] docx = DocxBuilder.withBody(DocxBuilder.paragraph("Uno")).build();
		DocxLimits limits = new DocxLimits(docx.length - 1L, 200, 1_000_000, 5_000_000, 100, 1000, 20, 1_000_000);

		assertThat(rejectWith(new DocxImporter(limits), docx).getReason()).isEqualTo(Reason.TOO_LARGE);
	}

	@Test
	void unsafeEntryNamesAreRejected() {
		for (String name : new String[] { "../evil.xml", "word/../../evil.xml", "/etc/evil.xml", "\\evil.xml",
				"C:/evil.xml", "word/evil\0.xml" }) {
			byte[] docx = DocxBuilder.withBody(DocxBuilder.paragraph("Uno")).part(name, "<a/>").build();
			InvalidDocxException e = reject(docx);
			assertThat(e.getReason()).as(name).isEqualTo(Reason.UNSAFE_PATH);
			assertThat(e.getMessage()).doesNotContain("evil");
		}
	}

	@Test
	void macrosEmbeddedObjectsAndActiveXAreRejected() {
		for (String name : new String[] { "word/vbaProject.bin", "word/embeddings/oleObject1.bin",
				"word/embeddings/package.xlsx", "word/activeX/activeX1.xml", "word/oleObject2.bin" }) {
			byte[] docx = DocxBuilder.withBody(DocxBuilder.paragraph("Uno")).part(name, new byte[] { 1, 2, 3 }).build();
			assertThat(reject(docx).getReason()).as(name).isEqualTo(Reason.MACROS_OR_EMBEDDED_OBJECTS);
		}
	}

	@Test
	void macroEnabledContentTypeIsRejected() {
		byte[] docx = DocxBuilder.withBody(DocxBuilder.paragraph("Uno")).part("[Content_Types].xml",
				"<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\"><Override PartName=\"/word/document.xml\" "
						+ "ContentType=\"application/vnd.ms-word.document.macroEnabled.main+xml\"/></Types>")
				.build();

		assertThat(reject(docx).getReason()).isEqualTo(Reason.MACROS_OR_EMBEDDED_OBJECTS);
	}

	@Test
	void encryptedZipEntriesAreRejected() {
		byte[] docx = DocxBuilder.withBody(DocxBuilder.paragraph("Uno")).build();
		// General purpose flag bit 0 of the first local header marks the entry as encrypted.
		docx[6] = (byte) (docx[6] | 0x01);

		assertThat(reject(docx).getReason()).isEqualTo(Reason.ENCRYPTED);
	}

	@Test
	void passwordProtectedOfficeFilesAreRejectedAsEncrypted() {
		byte[] ole = new byte[64];
		byte[] magic = { (byte) 0xD0, (byte) 0xCF, 0x11, (byte) 0xE0, (byte) 0xA1, (byte) 0xB1, 0x1A, (byte) 0xE1 };
		System.arraycopy(magic, 0, ole, 0, magic.length);

		assertThat(reject(ole).getReason()).isEqualTo(Reason.ENCRYPTED);
	}

	@Test
	void notAZipIsRejected() {
		assertThat(reject("Texto sintetico plano".getBytes(StandardCharsets.UTF_8)).getReason())
				.isEqualTo(Reason.NOT_A_DOCX);
		assertThat(reject(new byte[0]).getReason()).isEqualTo(Reason.NOT_A_DOCX);
		assertThat(reject("PK\u0003\u0004 truncated".getBytes(StandardCharsets.ISO_8859_1)).getReason())
				.isEqualTo(Reason.NOT_A_DOCX);
		assertThatThrownBy(() -> importer.importDocx(null, label -> Optional.empty()))
				.isInstanceOf(InvalidDocxException.class);
	}

	@Test
	void truncatedZipIsRejected() {
		byte[] docx = DocxBuilder.withBody(DocxBuilder.paragraph(SECRET)).build();
		byte[] truncated = Arrays.copyOf(docx, docx.length / 2);

		InvalidDocxException e = reject(truncated);

		assertThat(e.getReason()).isIn(Reason.NOT_A_DOCX, Reason.MISSING_DOCUMENT_PART);
		assertThat(e.toString()).doesNotContain("sintetico");
	}

	@Test
	void zipWithoutTheMainDocumentPartIsRejected() {
		byte[] docx = new DocxBuilder().part("word/styles.xml", "<a/>").build();

		assertThat(reject(docx).getReason()).isEqualTo(Reason.MISSING_DOCUMENT_PART);
	}

	@Test
	void zipWithoutContentTypesIsNotADocx() throws IOException {
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		try (ZipOutputStream zip = new ZipOutputStream(out)) {
			zip.putNextEntry(new ZipEntry("word/document.xml"));
			zip.write(DocxBuilder.document("").getBytes(StandardCharsets.UTF_8));
			zip.closeEntry();
		}

		assertThat(reject(out.toByteArray()).getReason()).isEqualTo(Reason.NOT_A_DOCX);
	}

	@Test
	void imageRelationshipsCannotEscapeThePackage() {
		String body = "<w:p><w:r><w:drawing><wp:inline><wp:extent cx=\"635000\" cy=\"635000\"/><a:graphic><a:graphicData>"
				+ "<a:blip r:embed=\"rId1\"/></a:graphicData></a:graphic></wp:inline></w:drawing></w:r></w:p>";
		byte[] docx = DocxBuilder.withBody(body).part("word/_rels/document.xml.rels", DocxBuilder.relationships("rId1",
				"http://schemas.openxmlformats.org/officeDocument/2006/relationships/image", "../../../secret.png"))
				.build();

		ImportedTemplate result = importer.importDocx(docx, label -> Optional.empty());

		assertThat(result.images()).isEmpty();
		assertThat(result.content().body()).isEmpty();
		assertThat(result.warnings()).containsExactly("image reference could not be resolved");
	}

	@Test
	void externalImageTargetsAreNeverFetched() {
		String body = "<w:p><w:r><w:drawing><wp:inline><wp:extent cx=\"635000\" cy=\"635000\"/><a:graphic><a:graphicData>"
				+ "<a:blip r:embed=\"rId1\"/></a:graphicData></a:graphic></wp:inline></w:drawing></w:r></w:p>";
		String rels = "<Relationships xmlns=\"" + DocxBuilder.REL_NS + "\"><Relationship Id=\"rId1\" "
				+ "Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/image\" "
				+ "Target=\"http://127.0.0.1:1/logo.png\" TargetMode=\"External\"/></Relationships>";

		ImportedTemplate result = importer.importDocx(
				DocxBuilder.withBody(body).part("word/_rels/document.xml.rels", rels).build(), l -> Optional.empty());

		assertThat(result.images()).isEmpty();
		assertThat(result.warnings()).containsExactly("image reference could not be resolved");
	}
}
