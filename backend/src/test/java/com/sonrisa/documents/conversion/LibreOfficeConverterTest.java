package com.sonrisa.documents.conversion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Stream;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.sonrisa.documents.conversion.ConversionException.Reason;

/**
 * Real conversions need LibreOffice (Windows: the user's install; Linux: the server one) and are skipped when it is
 * absent. Input rejection and PDF verification run everywhere.
 */
class LibreOfficeConverterTest {

	private static final String[] TEXT = { "Consentimiento informado de prueba para el paciente sintetico",
			"Declaracion de aceptacion del procedimiento propuesto por el odontologo" };

	@TempDir
	Path work;

	private LibreOfficeConverter converter(Duration timeout, int concurrent, Duration queue) {
		return new LibreOfficeConverter(new ConversionProperties("", timeout, concurrent, queue, work.toString()));
	}

	private LibreOfficeConverter engine() {
		LibreOfficeConverter c = converter(Duration.ofSeconds(120), 2, Duration.ofSeconds(60));
		Assumptions.assumeTrue(c.isAvailable(), "LibreOffice not installed");
		return c;
	}

	private long leftovers() throws IOException {
		try (Stream<Path> s = Files.list(work)) {
			return s.count();
		}
	}

	@Test
	void convertsAndVerifiesASyntheticDocx() throws IOException {
		ConvertedPdf out = engine().convert(MinimalDocx.withParagraphs(TEXT));
		assertThat(out.pages()).isEqualTo(1);
		assertThat(out.textCoverage()).isGreaterThanOrEqualTo(0.85);
		assertThat(out.pdfSha256()).hasSize(64).isEqualTo(com.sonrisa.documents.importer.DocxPackageValidator.sha256(out.pdf()));
		assertThat(out.docxSha256()).hasSize(64);
		assertThat(leftovers()).as("temporary workspace removed").isZero();
	}

	@Test
	void secondConversionReusesTheWarmedProfileSeedAndGivesTheSameResult() {
		LibreOfficeConverter c = engine();
		byte[] docx = MinimalDocx.withParagraphs(TEXT);
		ConvertedPdf cold = c.convert(docx);
		ConvertedPdf warm = c.convert(docx);
		assertThat(warm.pages()).isEqualTo(cold.pages());
		assertThat(warm.textCoverage()).isEqualTo(cold.textCoverage());
		assertThat(warm.elapsed()).as("warm profile is not slower").isLessThanOrEqualTo(cold.elapsed().plusSeconds(2));
	}

	@Test
	void rejectsInvalidInputsBeforeStartingTheEngine() throws IOException {
		LibreOfficeConverter c = converter(Duration.ofSeconds(5), 1, Duration.ofSeconds(1));
		byte[] good = MinimalDocx.withParagraphs(TEXT);
		List<byte[]> bad = List.of(new byte[0], "esto no es un docx\n".repeat(50).getBytes(),
				java.util.Arrays.copyOf(good, good.length / 2), MinimalDocx.build("<w:p/>"));
		for (byte[] b : bad) {
			assertThatThrownBy(() -> c.convert(b)).isInstanceOfSatisfying(ConversionException.class,
					e -> assertThat(e.reason()).isEqualTo(Reason.INVALID_INPUT));
		}
		assertThat(leftovers()).isZero();
	}

	@Test
	void timeoutKillsTheProcessTreeAndCleansUp() throws IOException {
		LibreOfficeConverter probe = engine();
		LibreOfficeConverter c = converter(Duration.ofMillis(800), 1, Duration.ofSeconds(5));
		Assumptions.assumeTrue(probe.isAvailable());
		long before = ProcessHandle.current().descendants().count();
		assertThatThrownBy(() -> c.convert(MinimalDocx.withParagraphs(TEXT))).isInstanceOfSatisfying(
				ConversionException.class, e -> assertThat(e.reason()).isEqualTo(Reason.TIMEOUT));
		assertThat(ProcessHandle.current().descendants().count()).as("no orphan processes").isLessThanOrEqualTo(before);
		assertThat(leftovers()).isZero();
	}

	@Test
	void aSecondConversionWaitsAndIsRefusedWhenAllSlotsStayBusy() throws Exception {
		LibreOfficeConverter probe = engine();
		LibreOfficeConverter c = converter(Duration.ofSeconds(120), 1, Duration.ofMillis(100));
		Assumptions.assumeTrue(probe.isAvailable());
		CompletableFuture<ConvertedPdf> first = CompletableFuture.supplyAsync(() -> c.convert(MinimalDocx.withParagraphs(TEXT)));
		Thread.sleep(400);
		assertThatThrownBy(() -> c.convert(MinimalDocx.withParagraphs(TEXT))).isInstanceOfSatisfying(
				ConversionException.class, e -> assertThat(e.reason()).isEqualTo(Reason.BUSY));
		assertThat(first.get().pages()).isEqualTo(1);
		assertThat(leftovers()).isZero();
	}

	@Test
	void verifierRejectsNonPdfAndPdfWithoutTheDocumentText() throws Exception {
		assertThatThrownBy(() -> PdfVerifier.verify("<html>not a pdf</html>".repeat(30).getBytes(), "texto de prueba"))
				.isInstanceOfSatisfying(ConversionException.class,
						e -> assertThat(e.reason()).isEqualTo(Reason.OUTPUT_INVALID));
		var out = new java.io.ByteArrayOutputStream();
		var doc = new org.openpdf.text.Document();
		org.openpdf.text.pdf.PdfWriter.getInstance(doc, out);
		doc.open();
		doc.add(new org.openpdf.text.Paragraph("Otro contenido completamente distinto sin relacion alguna"));
		doc.close();
		assertThatThrownBy(() -> PdfVerifier.verify(out.toByteArray(), String.join(" ", TEXT))).isInstanceOfSatisfying(
				ConversionException.class, e -> assertThat(e.reason()).isEqualTo(Reason.OUTPUT_MISMATCH));
	}

	/** Opt-in: {@code -Dsonrisa.test.soak=true}. Confirms a process per document never stalls (a reused instance did at 15). */
	@Test
	void twentySequentialConversionsAllSucceed() {
		Assumptions.assumeTrue(Boolean.getBoolean("sonrisa.test.soak"), "soak test disabled");
		LibreOfficeConverter c = engine();
		for (int i = 0; i < 20; i++) {
			assertThat(c.convert(MinimalDocx.withParagraphs(TEXT[0] + " " + i, TEXT[1])).pages()).isEqualTo(1);
		}
	}

	/** Private clinic formats stay outside the repository: set SONRISA_PRIVATE_DOCX_DIR to run. */
	@Test
	void clinicFormatsKeepTheirPagination() throws IOException {
		String dir = System.getenv("SONRISA_PRIVATE_DOCX_DIR");
		Assumptions.assumeTrue(dir != null && !dir.isBlank(), "private formats not configured");
		LibreOfficeConverter c = engine();
		for (String name : List.of("CONDUCTOS.docx", "ORTODONCIA.docx")) {
			Path file = Path.of(dir, name);
			Assumptions.assumeTrue(Files.isRegularFile(file), name + " missing");
			ConvertedPdf out = c.convert(Files.readAllBytes(file));
			assertThat(out.pages()).as(name).isEqualTo(6);
			assertThat(out.textCoverage()).as(name).isGreaterThanOrEqualTo(0.85);
		}
	}
}
