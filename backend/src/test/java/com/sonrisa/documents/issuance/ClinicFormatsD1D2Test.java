package com.sonrisa.documents.issuance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import com.sonrisa.documents.conversion.ConversionProperties;
import com.sonrisa.documents.conversion.LibreOfficeConverter;
import com.sonrisa.documents.fidelity.BasePdfProvider;
import com.sonrisa.documents.issuance.DocumentRepository.ParticipantRow;
import com.sonrisa.documents.overlay.FieldFiller;
import com.sonrisa.documents.overlay.FieldMapConfig;
import com.sonrisa.documents.overlay.FieldPlacement;
import com.sonrisa.documents.overlay.SelectionMarkWriter;
import com.sonrisa.documents.overlay.SelectionPlacement;
import com.sonrisa.documents.professional.VerifiedProfessional;
import com.sonrisa.shared.web.ApiException;

import tools.jackson.databind.json.JsonMapper;

/**
 * D1 (the inline declaration «Yo, …, identificado(a) con documento de identidad N.° …») and D2 (clinical selections) on the
 * clinic's real formats, with the ORIGINAL required fields plus the additive D1/D2 entries. Private files come from
 * SONRISA_PRIVATE_DOCX_DIR; skipped when they are not configured. Synthetic people only.
 */
class ClinicFormatsD1D2Test {

	private static final ZoneId ZONE = ZoneId.of("America/Bogota");
	private static final float DPI = 100f;

	private static ParticipantRow person(String role, String name, String docType, String doc) {
		return new ParticipantRow(UUID.randomUUID(), UUID.randomUUID(), role, name, docType, doc, null, null, null, !role.equals("WITNESS"), 1,
				"PENDING", null);
	}

	private static Map<String, String> snapshot(String patientName, Map<String, String> selections) {
		Map<String, String> s = new LinkedHashMap<>();
		s.put("patient_name", patientName);
		s.put("patient_document", "CC 1000000002");
		s.put("patient_age", "35");
		s.put("patient_phone", "3000000000");
		s.put("record_number", "HC-000123");
		s.putAll(selections);
		return s;
	}

	private record Format(String name, byte[] docx, FieldMapConfig config, FidelityPdfService service, byte[] base) {
	}

	private List<Format> formats() throws Exception {
		String dir = System.getenv("SONRISA_PRIVATE_DOCX_DIR");
		Assumptions.assumeTrue(dir != null && !dir.isBlank(), "private formats not configured");
		LibreOfficeConverter converter = new LibreOfficeConverter(new ConversionProperties("", Duration.ofSeconds(120), 1, Duration.ofSeconds(60), ""));
		Assumptions.assumeTrue(converter.isAvailable(), "LibreOffice not installed");
		BasePdfProvider base = docx -> converter.convert(docx).pdf();
		List<Format> out = new ArrayList<>();
		for (String name : List.of("CONDUCTOS", "ORTODONCIA")) {
			Path docx = Path.of(dir, name + ".docx");
			Path map = Path.of(dir, name + ".fieldmap.json");
			Assumptions.assumeTrue(Files.isRegularFile(docx) && Files.isRegularFile(map), name + " files missing");
			byte[] bytes = Files.readAllBytes(docx);
			FieldMapConfig config = JsonMapper.builder().build().readValue(Files.readString(map), FieldMapConfig.class);
			Assumptions.assumeTrue(!config.selections().isEmpty(), "the D1/D2 maps are not configured");
			out.add(new Format(name, bytes, config, new FidelityPdfService(c -> java.util.Optional.of(config), base, new FieldFiller(), () -> ZONE,
					JsonMapper.builder().build()), base.basePdf(bytes)));
		}
		return out;
	}

	private static final VerifiedProfessional PRO = new VerifiedProfessional(UUID.randomUUID(), "Odontologo Sintetico Ruiz", "RP-12345", "Endodoncia");

	private static Map<String, String> chosen(String format) {
		return format.equals("CONDUCTOS") ? Map.of("selection.arcada", "SUPERIOR")
				: Map.of("selection.tratamiento", "CORRECTIVA, OTRO", "selection.tratamiento.other", "Ortodoncia lingual",
						"selection.extracciones", "TERCEROS_MOLARES");
	}

	private static Map<String, String> none(String format) {
		return Map.of();
	}

	private byte[] issue(Format f, boolean minor, Map<String, String> selections, String patientName) {
		List<ParticipantRow> people = new ArrayList<>();
		people.add(person("PATIENT", patientName, "TI", "1000000002"));
		if (minor) {
			people.add(person("LEGAL_REPRESENTATIVE", "Representante Sintetico Mora", "CC", "1000000003"));
		}
		people.add(person("DENTIST", "Odontologo Sintetico Ruiz", null, null));
		return f.service().issued(f.config(), f.docx(), snapshot(patientName, selections), PRO, people, "trace", false);
	}

	@Test
	void inlineDeclarationIsFilledWithTheDeclarantAndTheOriginalTextIsUntouched() throws Exception {
		for (Format f : formats()) {
			for (boolean minor : List.of(false, true)) {
				byte[] issued = issue(f, minor, chosen(f.name()), minor ? "Menor Sintetico Perez" : "Paciente Sintetico Gomez");
				try (PDDocument d = Loader.loadPDF(issued); PDDocument b = Loader.loadPDF(f.base())) {
					String text = new PDFTextStripper().getText(d);
					String baseText = new PDFTextStripper().getText(b);
					String declarant = minor ? "Representante Sintetico Mora" : "Paciente Sintetico Gomez";
					assertThat(text).as(f.name() + " minor=" + minor).contains(declarant);
					// the declaration is the one printed in the original: same words, in the same order
					String compact = text.replaceAll("\\s+", " ");
					assertThat(compact).contains("identificado(a)").contains("declaro que he recibido información clara");
					// every word of the original text is still there (the overlay only adds values and marks)
					for (String line : baseText.split("\\R")) {
						String t = line.replaceAll("[_\\s]+", " ").trim();
						if (t.length() > 12) {
							assertThat(compact).as("original text kept: " + t).contains(t);
						}
					}
					// document number of the declarant on the wrapped row
					assertThat(text).contains(minor ? "1000000003" : "1000000002");
				}
			}
		}
	}

	@Test
	void onlyTheConfirmedOptionsAreMarkedAndNothingElseOnThePageChanges() throws Exception {
		for (Format f : formats()) {
			FieldFiller filler = new FieldFiller();
			List<SelectionPlacement> glyphs = filler.locateSelections(f.base(), f.config());
			assertThat(glyphs).as(f.name() + " every option is located").hasSize(f.config().selections().stream().mapToInt(g -> g.options().size()).sum());
			for (Map<String, String> sel : List.of(chosen(f.name()), none(f.name()))) {
				byte[] issued = issue(f, false, sel, "Paciente Sintetico Gomez");
				String out = System.getenv("SONRISA_PRIVATE_OUT_DIR");
				if (out != null && !out.isBlank()) {
					Files.write(Path.of(out, "d2_" + f.name() + "_" + (sel.isEmpty() ? "ninguna" : "confirmadas") + ".pdf"), issued);
				}
				List<FieldPlacement> values = filler.locate(f.base(), f.config());
				try (PDDocument b = Loader.loadPDF(f.base()); PDDocument i = Loader.loadPDF(issued)) {
					PDFRenderer rb = new PDFRenderer(b);
					PDFRenderer ri = new PDFRenderer(i);
					for (int p = 0; p < b.getNumberOfPages(); p++) {
						BufferedImage a = rb.renderImageWithDPI(p, DPI);
						BufferedImage c = ri.renderImageWithDPI(p, DPI);
						int stray = 0;
						float[] box = { 9999, 9999, 0, 0 };
						Map<String, Integer> perGlyph = new LinkedHashMap<>();
						for (int y = 0; y < a.getHeight(); y++) {
							for (int x = 0; x < a.getWidth(); x++) {
								if (a.getRGB(x, y) == c.getRGB(x, y)) {
									continue;
								}
								float xp = x / (DPI / 72f);
								float yp = y / (DPI / 72f);
								SelectionPlacement mark = null;
								for (SelectionPlacement g : glyphs) {
									float m = SelectionMarkWriter.MARGIN + 2f; // the frame, its stroke and anti-aliasing
									float cy = (g.top() + g.bottom()) / 2f;
									float half = (g.x1() - g.x0()) / 2f + m;
									if (g.page() == p + 1 && xp >= g.x0() - m && xp <= g.x1() + m && yp >= cy - half && yp <= cy + half) {
										mark = g;
									}
								}
								if (mark != null) {
									perGlyph.merge(mark.key(), 1, Integer::sum);
								}
								else if (!inBlank(values, p + 1, xp, yp) && yp < 800f) {
									stray++;
									box[0] = Math.min(box[0], xp);
									box[1] = Math.min(box[1], yp);
									box[2] = Math.max(box[2], xp);
									box[3] = Math.max(box[3], yp);
								}
							}
						}
						assertThat(stray).as(f.name() + " page " + (p + 1) + ": pixels changed outside value blanks and marks, box " + java.util.Arrays.toString(box)).isZero();
						for (SelectionPlacement g : glyphs) {
							if (g.page() != p + 1) {
								continue;
							}
							boolean selected = java.util.Arrays.asList(sel.getOrDefault("selection." + g.group().key(), "").split("\\s*,\\s*")).contains(g.option().code());
							assertThat(perGlyph.getOrDefault(g.key(), 0) > 0).as(f.name() + " option " + g.key() + " marked=" + selected).isEqualTo(selected);
						}
					}
				}
			}
		}
	}

	@Test
	void longNamesWithAccentsFitOrFailWithAClearMessageAndNeverOverflow() throws Exception {
		for (Format f : formats()) {
			String name = "María José de los Ángeles Núñez-Peñaranda Echeverría";
			try {
				byte[] issued = issue(f, false, chosen(f.name()), name);
				try (PDDocument d = Loader.loadPDF(issued)) {
					assertThat(new PDFTextStripper().getText(d).replaceAll("\\s+", " ")).contains("Núñez");
				}
			}
			catch (ApiException ex) {
				assertThat(ex.getMessage()).contains("no caben");
			}
			assertThatThrownBy(() -> issue(f, false, chosen(f.name()), "X".repeat(400))).isInstanceOf(ApiException.class)
					.hasMessageContaining("no caben");
		}
	}

	private static boolean inBlank(List<FieldPlacement> values, int page, float x, float y) {
		for (FieldPlacement v : values) {
			if (v.page() == page && x >= v.x0() - 3 && x <= v.x1() + 3 && y >= v.lineY() - 14 && y <= v.lineY() + 6) {
				return true;
			}
			if (v.slots() != null && v.page() == page && y >= v.lineY() - 14 && y <= v.lineY() + 6) {
				return true;
			}
		}
		return false;
	}
}
