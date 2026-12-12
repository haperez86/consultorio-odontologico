package com.sonrisa.documents.importer;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayOutputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.junit.jupiter.api.Test;

import com.sonrisa.documents.importer.InvalidDocxException.Reason;

/** Encodings and package tricks the first importer tests did not cover. Synthetic content only. */
class DocxImporterHardeningTest {

	private static final String MARK = "marca-sintetica-9921";
	private final DocxImporter importer = new DocxImporter();

	private InvalidDocxException reject(byte[] docx) {
		Throwable thrown = org.assertj.core.api.Assertions.catchThrowable(() -> importer.importDocx(docx, l -> Optional.empty()));
		assertThat(thrown).isInstanceOf(InvalidDocxException.class);
		assertThat(thrown.toString()).doesNotContain(MARK).doesNotContain("win.ini");
		return (InvalidDocxException) thrown;
	}

	private static String doctypeDocument(String encoding) {
		return "<?xml version=\"1.0\" encoding=\"" + encoding + "\"?><!DOCTYPE d [<!ENTITY x SYSTEM \"file:///C:/Windows/win.ini\">]>"
				+ "<w:document " + DocxBuilder.NAMESPACES + "><w:body><w:p><w:r><w:t>" + MARK + "&x;</w:t></w:r></w:p></w:body></w:document>";
	}

	private static byte[] encoded(String xml, Charset charset, byte[] bom) {
		byte[] body = xml.getBytes(charset);
		byte[] out = new byte[bom.length + body.length];
		System.arraycopy(bom, 0, out, 0, bom.length);
		System.arraycopy(body, 0, out, bom.length, body.length);
		return out;
	}

	@Test
	void aDoctypeHiddenInUtf16WithBomIsNotAccepted() {
		byte[] le = encoded(doctypeDocument("UTF-16"), StandardCharsets.UTF_16LE, new byte[] { (byte) 0xFF, (byte) 0xFE });
		byte[] be = encoded(doctypeDocument("UTF-16"), StandardCharsets.UTF_16BE, new byte[] { (byte) 0xFE, (byte) 0xFF });
		for (byte[] xml : new byte[][] { le, be }) {
			Reason reason = reject(new DocxBuilder().part("word/document.xml", xml).build()).getReason();
			assertThat(reason).isIn(Reason.FORBIDDEN_XML_CONSTRUCT, Reason.MALFORMED_XML);
		}
	}

	@Test
	void aDoctypeInUtf16WithoutBomIsNotAccepted() {
		byte[] le = encoded(doctypeDocument("UTF-16LE"), StandardCharsets.UTF_16LE, new byte[0]);
		Reason reason = reject(new DocxBuilder().part("word/document.xml", le).build()).getReason();
		assertThat(reason).isIn(Reason.FORBIDDEN_XML_CONSTRUCT, Reason.MALFORMED_XML);
	}

	@Test
	void aDoctypeDeclaredWithAnUnusualEncodingIsNotAccepted() {
		byte[] latin = doctypeDocument("ISO-8859-1").getBytes(StandardCharsets.ISO_8859_1);
		assertThat(reject(new DocxBuilder().part("word/document.xml", latin).build()).getReason())
				.isIn(Reason.FORBIDDEN_XML_CONSTRUCT, Reason.MALFORMED_XML);
	}

	@Test
	void xincludeNeverReadsAnotherFile() {
		String xml = "<?xml version=\"1.0\"?><w:document " + DocxBuilder.NAMESPACES
				+ " xmlns:xi=\"http://www.w3.org/2001/XInclude\"><w:body><xi:include href=\"file:///C:/Windows/win.ini\" parse=\"text\"/>"
				+ "<w:p><w:r><w:t>" + MARK + "</w:t></w:r></w:p></w:body></w:document>";
		Throwable thrown = org.assertj.core.api.Assertions.catchThrowable(
				() -> importer.importDocx(new DocxBuilder().part("word/document.xml", xml).build(), l -> Optional.empty()));
		// Either rejected, or the include is simply ignored as an unknown element; the file is never read.
		if (thrown == null) {
			ImportedTemplate imported = importer.importDocx(new DocxBuilder().part("word/document.xml", xml).build(), l -> Optional.empty());
			assertThat(imported.content().toString()).doesNotContain("[fonts]", "extensions");
		}
		else {
			assertThat(thrown).isInstanceOf(InvalidDocxException.class);
		}
	}

	@Test
	void twoEntriesWithTheSameNameAreRejectedInsteadOfPickingOne() throws Exception {
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		try (ZipOutputStream zip = new ZipOutputStream(out)) {
			zip.putNextEntry(new ZipEntry("[Content_Types].xml"));
			zip.write("<Types/>".getBytes(StandardCharsets.UTF_8));
			zip.closeEntry();
			zip.putNextEntry(new ZipEntry("word/document.xml"));
			zip.write(DocxBuilder.document("<w:p><w:r><w:t>primero</w:t></w:r></w:p>").getBytes(StandardCharsets.UTF_8));
			zip.closeEntry();
			// The JDK refuses a duplicate name, so the second one is written with a look-alike and renamed in place.
			zip.putNextEntry(new ZipEntry("word/document.xmX"));
			zip.write(DocxBuilder.document("<w:p><w:r><w:t>" + MARK + "</w:t></w:r></w:p>").getBytes(StandardCharsets.UTF_8));
			zip.closeEntry();
		}
		byte[] zip = out.toByteArray();
		byte[] needle = "word/document.xmX".getBytes(StandardCharsets.US_ASCII);
		byte[] fix = "word/document.xml".getBytes(StandardCharsets.US_ASCII);
		int replaced = 0;
		for (int i = 0; i <= zip.length - needle.length; i++) {
			boolean same = true;
			for (int j = 0; j < needle.length && same; j++) {
				same = zip[i + j] == needle[j];
			}
			if (same) {
				System.arraycopy(fix, 0, zip, i, fix.length);
				replaced++;
			}
		}
		assertThat(replaced).isEqualTo(2);   // local header + central directory

		Throwable thrown = org.assertj.core.api.Assertions.catchThrowable(() -> importer.importDocx(zip, l -> Optional.empty()));
		assertThat(thrown).isInstanceOf(InvalidDocxException.class);
		assertThat(thrown.toString()).doesNotContain(MARK);
	}

	@Test
	void anUnsupportedPartIsIgnoredWithoutBeingParsed() {
		// Custom XML and thumbnails are never needed; a hostile one must not even be opened.
		byte[] docx = new DocxBuilder().part("word/document.xml", DocxBuilder.document("<w:p><w:r><w:t>Hola sintetico</w:t></w:r></w:p>"))
				.part("customXml/item1.xml", "<!DOCTYPE x [<!ENTITY a SYSTEM \"file:///C:/Windows/win.ini\">]><x>&a;</x>").build();
		ImportedTemplate imported = importer.importDocx(docx, l -> Optional.empty());
		assertThat(imported.content().body()).isNotEmpty();
		assertThat(Set.of(imported.warnings().toString())).noneMatch(w -> w.contains("win.ini"));
	}
}
