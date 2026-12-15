package com.sonrisa.documents.issuance;

import static org.assertj.core.api.Assertions.assertThat;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import javax.imageio.ImageIO;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import com.sonrisa.documents.conversion.ConversionProperties;
import com.sonrisa.documents.conversion.LibreOfficeConverter;
import com.sonrisa.documents.fidelity.BasePdfProvider;
import com.sonrisa.documents.issuance.DocumentRepository.EvidenceRow;
import com.sonrisa.documents.issuance.DocumentRepository.ParticipantRow;
import com.sonrisa.documents.overlay.FieldFiller;
import com.sonrisa.documents.overlay.FieldMapConfig;
import com.sonrisa.documents.overlay.SignatureArea;
import com.sonrisa.documents.overlay.SignatureAreaTest;

import tools.jackson.databind.json.JsonMapper;

/**
 * Real clinic formats, whole flow, synthetic people: DOCX → LibreOffice → fields → signatures. Private files are read from
 * SONRISA_PRIVATE_DOCX_DIR (CONDUCTOS.docx, ORTODONCIA.docx and their *.fieldmap.json) and never enter the repository;
 * SONRISA_PRIVATE_OUT_DIR receives the PDFs and page images for visual review. Skipped when they are not configured.
 */
class ClinicFormatsSignedFlowTest {

	private static final ZoneId ZONE = ZoneId.of("America/Bogota");

	private static ParticipantRow person(String role, String name, String docType, String doc) {
		return new ParticipantRow(UUID.randomUUID(), UUID.randomUUID(), role, name, docType, doc, null, null, null, !role.equals("WITNESS"), 1,
				"PENDING", null);
	}

	private static EvidenceRow evidence(ParticipantRow p, UUID strokeFile) {
		return new EvidenceRow(UUID.randomUUID(), p.id(), "IN_PERSON", p.role(), p.fullName(), "STAFF_ID_CHECK", "x", strokeFile, null,
				OffsetDateTime.parse("2026-12-13T15:30:00Z"));
	}

	private static Map<String, String> snapshot(boolean minor) {
		Map<String, String> s = new LinkedHashMap<>();
		s.put("patient_name", minor ? "Menor Sintetico Perez" : "Paciente Sintetico Gomez");
		s.put("patient_document", minor ? "TI 1000000001" : "CC 1000000002");
		s.put("patient_age", minor ? "9" : "35");
		s.put("patient_phone", "3000000000");
		s.put("record_number", "HC-0001");
		s.put("dentist_name", "Odontologo Sintetico Ruiz");
		s.put("dentist_license", "RP-12345");
		s.put("professional_specialty", "Endodoncia");
		return s;
	}

	private record Scenario(String label, boolean minor, boolean witness) {
	}

	@Test
	void realFormatsGoFromOriginalToSignedPdfForAdultMinorAndWitness() throws Exception {
		String dir = System.getenv("SONRISA_PRIVATE_DOCX_DIR");
		Assumptions.assumeTrue(dir != null && !dir.isBlank(), "private formats not configured");
		LibreOfficeConverter converter = new LibreOfficeConverter(
				new ConversionProperties("", Duration.ofSeconds(120), 1, Duration.ofSeconds(60), ""));
		Assumptions.assumeTrue(converter.isAvailable(), "LibreOffice not installed");
		String out = System.getenv("SONRISA_PRIVATE_OUT_DIR");
		BasePdfProvider base = docx -> converter.convert(docx).pdf();
		FieldFiller filler = new FieldFiller();

		for (String name : List.of("CONDUCTOS", "ORTODONCIA")) {
			Path docxPath = Path.of(dir, name + ".docx");
			Path mapPath = Path.of(dir, name + ".fieldmap.json");
			Assumptions.assumeTrue(Files.isRegularFile(docxPath) && Files.isRegularFile(mapPath), name + " files missing");
			byte[] docx = Files.readAllBytes(docxPath);
			FieldMapConfig config = JsonMapper.builder().build().readValue(Files.readString(mapPath), FieldMapConfig.class);
			FidelityPdfService service = new FidelityPdfService(c -> java.util.Optional.of(config), base, filler, () -> ZONE, JsonMapper.builder().build());
			byte[] basePdf = base.basePdf(docx);
			int basePages;
			try (PDDocument d = Loader.loadPDF(basePdf)) {
				basePages = d.getNumberOfPages();
			}

			for (Scenario sc : List.of(new Scenario("adulto-testigo", false, true), new Scenario("adulto", false, false),
					new Scenario("menor-representante", true, true))) {
				List<ParticipantRow> people = new ArrayList<>();
				ParticipantRow patient = person("PATIENT", snapshot(sc.minor()).get("patient_name"), "CC", "1000000002");
				ParticipantRow rep = person("LEGAL_REPRESENTATIVE", "Representante Sintetico Mora", "CC", "1000000003");
				ParticipantRow dentist = person("DENTIST", "Odontologo Sintetico Ruiz", null, null);
				ParticipantRow witness = person("WITNESS", "Testigo Sintetico Vega", "CC", "1000000004");
				people.add(patient);
				if (sc.minor()) {
					people.add(rep);
				}
				people.add(dentist);
				if (sc.witness()) {
					people.add(witness);
				}

				byte[] issued = service.issued(config, docx, snapshot(sc.minor()),
						new com.sonrisa.documents.professional.VerifiedProfessional(java.util.UUID.randomUUID(), "Odontologo Sintetico Ruiz", "RP-12345", "Endodoncia"), people, "trace", false);
				String tag = name + "_" + sc.label();
				try (PDDocument d = Loader.loadPDF(issued)) {
					assertThat(d.getNumberOfPages()).as(tag + " pages").isEqualTo(basePages);
					String text = new PDFTextStripper().getText(d);
					assertThat(text).contains(sc.minor() ? "Menor Sintetico Perez" : "Paciente Sintetico Gomez").contains("Odontologo Sintetico Ruiz");
					if (sc.minor()) {
						assertThat(text).contains("Representante Sintetico Mora");
					}
					assertThat(text.contains("Testigo Sintetico Vega")).isEqualTo(sc.witness());
				}

				List<EvidenceRow> evidence = new ArrayList<>();
				Map<UUID, UUID> strokes = new LinkedHashMap<>();
				ParticipantRow signer = sc.minor() ? rep : patient;
				UUID redFile = UUID.randomUUID();
				UUID blueFile = UUID.randomUUID();
				evidence.add(evidence(signer, redFile));
				evidence.add(evidence(dentist, null));
				if (sc.witness()) {
					evidence.add(evidence(witness, blueFile));
				}
				byte[] red = SignatureAreaTest.stroke(Color.RED);
				byte[] blue = SignatureAreaTest.stroke(Color.BLUE);
				byte[] signed = service.signed(config, issued, people, evidence, id -> id.equals(redFile) ? red : blue);

				List<SignatureArea> areas = filler.locateSignatures(issued, config);
				assertThat(areas).hasSize(3);
				int sigPage = areas.get(0).page();
				try (PDDocument a = Loader.loadPDF(issued); PDDocument b = Loader.loadPDF(signed)) {
					assertThat(b.getNumberOfPages()).isEqualTo(basePages);
					PDFRenderer ra = new PDFRenderer(a);
					PDFRenderer rb = new PDFRenderer(b);
					for (int p = 0; p < basePages; p++) {
						BufferedImage ia = ra.renderImageWithDPI(p, 100);
						BufferedImage ib = rb.renderImageWithDPI(p, 100);
						int outside = 0;
						int[] perArea = new int[3];
						for (int y = 0; y < ia.getHeight(); y++) {
							for (int x = 0; x < ia.getWidth(); x++) {
								if (ia.getRGB(x, y) == ib.getRGB(x, y)) {
									continue;
								}
								boolean owned = false;
								for (int i = 0; i < 3; i++) {
									if (areas.get(i).page() == p + 1 && SignatureAreaTest.inside(x, y, areas.get(i))) {
										perArea[i]++;
										owned = true;
									}
								}
								if (!owned && !onDateLine(filler, issued, config, p + 1, x / (100f / 72f), y / (100f / 72f))) {
									outside++;
								}
							}
						}
						assertThat(outside).as(tag + " page " + (p + 1) + ": pixels changed outside signature areas and date blanks").isZero();
						if (p + 1 == sigPage) {
							assertThat(perArea[0]).as(tag + " patient/representative area").isGreaterThan(100);
							assertThat(perArea[1]).as(tag + " dentist area").isGreaterThan(20);
							if (sc.witness()) {
								assertThat(perArea[2]).as(tag + " witness area").isGreaterThan(100);
							}
							else {
								assertThat(perArea[2]).as(tag + " absent witness area").isZero();
							}
						}
						else {
							assertThat(perArea).containsOnly(0, 0, 0);
						}
						if (out != null && !out.isBlank() && p + 1 == sigPage) {
							Files.createDirectories(Path.of(out));
							ImageIO.write(rb.renderImageWithDPI(p, 110), "png", Path.of(out, "b4_" + tag + "_firmas.png").toFile());
						}
					}
				}
				assertThat(new PDFTextStripperHolder().text(signed)).contains("Firma electrónica autenticada").contains("13/12/2026");
				if (out != null && !out.isBlank()) {
					Files.write(Path.of(out, "b4_" + tag + "_emitido.pdf"), issued);
					Files.write(Path.of(out, "b4_" + tag + "_firmado.pdf"), signed);
				}
			}
		}
	}

	/** The date blanks of the signature table are also drawn at signing time; they are part of the allowed changes. */
	private static boolean onDateLine(FieldFiller filler, byte[] issued, FieldMapConfig config, int page, float xPt, float yPt) {
		return DATE_BOXES.computeIfAbsent(System.identityHashCode(issued), k -> {
			List<float[]> boxes = new ArrayList<>();
			List<FieldMapConfig.FieldSpec> dateFields = config.fields().stream().filter(f -> f.key().endsWith(".date")).toList();
			FieldMapConfig only = new FieldMapConfig(config.sections(), config.columns(), dateFields, List.of());
			filler.locate(issued, only).forEach(p -> boxes.add(new float[] { p.page(), p.x0() - 2, p.x1() + 2, p.lineY() - 14, p.lineY() + 6 }));
			return boxes;
		}).stream().anyMatch(b -> b[0] == page && xPt >= b[1] && xPt <= b[2] && yPt >= b[3] && yPt <= b[4]);
	}

	private static final Map<Integer, List<float[]>> DATE_BOXES = new java.util.concurrent.ConcurrentHashMap<>();

	private static final class PDFTextStripperHolder {
		String text(byte[] pdf) throws IOException {
			try (PDDocument d = Loader.loadPDF(pdf)) {
				return new PDFTextStripper().getText(d);
			}
		}
	}
}
