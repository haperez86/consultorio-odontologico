package com.sonrisa.documents.overlay;

import static org.assertj.core.api.Assertions.assertThat;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import com.sonrisa.documents.conversion.ConversionProperties;
import com.sonrisa.documents.conversion.ConvertedPdf;
import com.sonrisa.documents.conversion.LibreOfficeConverter;

import tools.jackson.databind.json.JsonMapper;

/**
 * The clinic's real formats are private and never enter the repository. Set SONRISA_PRIVATE_DOCX_DIR to a folder with
 * CONDUCTOS.docx, ORTODONCIA.docx and their *.fieldmap.json; SONRISA_PRIVATE_OUT_DIR (optional) receives the PDFs for
 * visual review. Only invented values are written.
 */
class ClinicFormatsFidelityTest {

	private static Map<String, String> values(FieldMapConfig config) {
		Map<String, String> v = new LinkedHashMap<>();
		for (FieldMapConfig.FieldSpec f : config.fields()) {
			String who = switch (f.participant()) {
				case PATIENT, LEGAL_REPRESENTATIVE -> "PACIENTE_PRUEBA";
				case PROFESSIONAL -> "ODONTOLOGO_PRUEBA";
				case WITNESS -> "TESTIGO_PRUEBA";
			};
			String last = f.key().substring(f.key().lastIndexOf('.') + 1).toUpperCase();
			if (f.key().endsWith(".date")) {
				// The signing-date blanks take a real dd/MM/yyyy date; every other field keeps its generic value.
				v.put(f.key(), "13/12/2026");
				continue;
			}
			String kind = last.substring(0, Math.min(3, last.length()));
			v.put(f.key(), who + "_" + kind);
		}
		return v;
	}

	@Test
	void realFormatsAreFilledInPlaceWithoutDisturbingTheOriginalLayout() throws IOException {
		String dir = System.getenv("SONRISA_PRIVATE_DOCX_DIR");
		Assumptions.assumeTrue(dir != null && !dir.isBlank(), "private formats not configured");
		LibreOfficeConverter converter = new LibreOfficeConverter(
				new ConversionProperties("", Duration.ofSeconds(120), 1, Duration.ofSeconds(60), ""));
		Assumptions.assumeTrue(converter.isAvailable(), "LibreOffice not installed");
		String out = System.getenv("SONRISA_PRIVATE_OUT_DIR");
		for (String name : List.of("CONDUCTOS", "ORTODONCIA")) {
			Path docx = Path.of(dir, name + ".docx");
			Path map = Path.of(dir, name + ".fieldmap.json");
			Assumptions.assumeTrue(Files.isRegularFile(docx) && Files.isRegularFile(map), name + " files missing");
			FieldMapConfig config = JsonMapper.builder().build().readValue(Files.readString(map), FieldMapConfig.class);
			ConvertedPdf base = converter.convert(Files.readAllBytes(docx));
			if (out != null && !out.isBlank()) {
				Files.createDirectories(Path.of(out));
				Files.write(Path.of(out, name + "_base.pdf"), base.pdf());
				StringBuilder sb = new StringBuilder();
				new FieldFiller().locate(base.pdf(), config).forEach(p -> sb.append("%s p%d x%.0f-%.0f (w=%.0f) y%.1f %s%s%n".formatted(p.key(), p.page(), p.x0(), p.x1(), p.x1() - p.x0(), p.lineY(), p.kind(), p.extended() ? " EXTENDED" : "")));
				Files.writeString(Path.of(out, name + "_placements.txt"), sb.toString());
			}
			FieldFiller.Filled filled = new FieldFiller().fill(base.pdf(), config, values(config));
			assertThat(filled.drawn()).as(name).hasSize(config.fields().size());
			try (PDDocument a = Loader.loadPDF(base.pdf()); PDDocument b = Loader.loadPDF(filled.pdf())) {
				assertThat(b.getNumberOfPages()).isEqualTo(base.pages());
				PDFRenderer ra = new PDFRenderer(a);
				PDFRenderer rb = new PDFRenderer(b);
				for (int p = 0; p < a.getNumberOfPages(); p++) {
					BufferedImage ia = ra.renderImageWithDPI(p, 100);
					BufferedImage ib = rb.renderImageWithDPI(p, 100);
					int pageNo = p + 1;
					int outside = 0;
					for (int y = 0; y < ia.getHeight(); y++) {
						for (int x = 0; x < ia.getWidth(); x++) {
							if (ia.getRGB(x, y) != ib.getRGB(x, y) && !inside(filled, pageNo, x * 0.72f, y * 0.72f)) {
								outside++;
							}
						}
					}
					assertThat(outside).as(name + " page " + pageNo + " pixels changed outside the values").isZero();
				}
			}
			if (out != null && !out.isBlank()) {
				Files.write(Path.of(out, name + "_filled.pdf"), filled.pdf());
			}
		}
	}

	private static boolean inside(FieldFiller.Filled filled, int page, float xPt, float yPt) {
		return filled.drawn().stream().anyMatch(d -> d.page() == page && xPt >= d.x0() - 2 && xPt <= d.x1() + 2
				&& yPt >= d.baseline() - d.size() - 1 && yPt <= d.baseline() + 5);
	}
}
