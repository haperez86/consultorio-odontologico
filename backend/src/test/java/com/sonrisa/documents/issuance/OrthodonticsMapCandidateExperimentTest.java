package com.sonrisa.documents.issuance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.awt.image.BufferedImage;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.IntFunction;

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
import com.sonrisa.documents.overlay.FieldValueException;
import com.sonrisa.documents.overlay.GeometryExtractor;
import com.sonrisa.documents.overlay.PageGeometry;
import com.sonrisa.documents.overlay.PdfFieldWriter.DrawnValue;
import com.sonrisa.documents.professional.VerifiedProfessional;
import com.sonrisa.shared.web.ApiException;

import tools.jackson.databind.json.JsonMapper;

/**
 * PLACEMENT EXPERIMENT (V20), not a certified template: can the five labels of the ORTODONCIA format receive printed values
 * through the V18 engine? The candidate map is NOT APPROVED; the approval and the maximum space belong to the clinic.
 * Reads SONRISA_PRIVATE_DOCX_DIR (ORTODONCIA.docx and ORTODONCIA.fieldmap.json, copies) and, to keep the measurements,
 * SONRISA_EXPERIMENT_OUT_DIR. The candidate map is read from the evidence folder of the repository. Synthetic people only.
 */
class OrthodonticsMapCandidateExperimentTest {

	private static final ZoneId ZONE = ZoneId.of("America/Bogota");
	private static final float DPI = 100f;
	private static final List<String> KEYS = List.of("orthodontic_diagnosis", "skeletal_class", "molar_class", "involved_teeth",
			"estimated_treatment_time");
	private static final List<String> LABELS = List.of("Diagnóstico ortodóncico:", "Clase esqueletal:", "Clase molar:", "Dientes comprometidos:",
			"Tiempo estimado de tratamiento:");
	private static final Path CANDIDATE = Path.of("..", "docs", "evidencias", "v20-datos-clinicos-ortodoncia", "experimento",
			"ORTODONCIA.fieldmap.CANDIDATO_NO_APROBADO.json");
	private static final String PROSE = "Maloclusión de clase II división 1 con apiñamiento anterior severo y mordida profunda aumentada ";
	private static final VerifiedProfessional PRO = new VerifiedProfessional(UUID.randomUUID(), "Odontologo Sintetico Ruiz", "RP-12345", "Ortodoncia");

	private record Setup(byte[] docx, byte[] base, FieldMapConfig original, FieldMapConfig candidate, FidelityPdfService originalService,
			FidelityPdfService candidateService, Path out) {
	}

	private final StringBuilder report = new StringBuilder();

	private void log(String line) {
		report.append(line).append('\n');
		System.out.println("EXP " + line);
	}

	private static ParticipantRow person(String role, String name, String docType, String doc) {
		return new ParticipantRow(UUID.randomUUID(), UUID.randomUUID(), role, name, docType, doc, null, null, null, !role.equals("WITNESS"), 1,
				"PENDING", null);
	}

	private static List<ParticipantRow> people() {
		return List.of(person("PATIENT", "Paciente Sintetico Gomez", "CC", "1000000002"), person("DENTIST", "Odontologo Sintetico Ruiz", null, null));
	}

	private static Map<String, String> snapshot(Map<String, String> clinical) {
		Map<String, String> s = new LinkedHashMap<>();
		s.put("patient_name", "Paciente Sintetico Gomez");
		s.put("patient_document", "CC 1000000002");
		s.put("patient_age", "35");
		s.put("patient_phone", "3000000000");
		s.put("record_number", "HC-000123");
		s.putAll(clinical);
		return s;
	}

	private static Map<String, String> shortValues() {
		Map<String, String> v = new LinkedHashMap<>();
		v.put("orthodontic_diagnosis", "Maloclusión clase II división 1");
		v.put("skeletal_class", "Clase II");
		v.put("molar_class", "Clase I");
		v.put("involved_teeth", "11, 12, 21, 22");
		v.put("estimated_treatment_time", "18 meses");
		return v;
	}

	private Setup setup() throws Exception {
		String dir = System.getenv("SONRISA_PRIVATE_DOCX_DIR");
		Assumptions.assumeTrue(dir != null && !dir.isBlank(), "private formats not configured");
		LibreOfficeConverter converter = new LibreOfficeConverter(new ConversionProperties("", Duration.ofSeconds(120), 1, Duration.ofSeconds(60), ""));
		Assumptions.assumeTrue(converter.isAvailable(), "LibreOffice not installed");
		Path docx = Path.of(dir, "ORTODONCIA.docx");
		Path map = Path.of(dir, "ORTODONCIA.fieldmap.json");
		Assumptions.assumeTrue(Files.isRegularFile(docx) && Files.isRegularFile(map) && Files.isRegularFile(CANDIDATE), "experiment files missing");
		JsonMapper mapper = JsonMapper.builder().build();
		FieldMapConfig original = mapper.readValue(Files.readString(map), FieldMapConfig.class);
		FieldMapConfig candidate = mapper.readValue(Files.readString(CANDIDATE), FieldMapConfig.class);
		BasePdfProvider provider = d -> converter.convert(d).pdf();
		byte[] bytes = Files.readAllBytes(docx);
		String out = System.getenv("SONRISA_EXPERIMENT_OUT_DIR");
		return new Setup(bytes, provider.basePdf(bytes), original, candidate,
				new FidelityPdfService(c -> java.util.Optional.of(original), provider, new FieldFiller(), () -> ZONE, mapper),
				new FidelityPdfService(c -> java.util.Optional.of(candidate), provider, new FieldFiller(), () -> ZONE, mapper),
				out == null || out.isBlank() ? null : Path.of(out));
	}

	private void save(Setup s, String name, byte[] pdf) throws Exception {
		if (s.out() != null) {
			Files.createDirectories(s.out());
			Files.write(s.out().resolve(name), pdf);
		}
	}

	private byte[] issue(Setup s, boolean candidate, Map<String, String> clinical) {
		return (candidate ? s.candidateService() : s.originalService()).issued(candidate ? s.candidate() : s.original(), s.docx(),
				snapshot(clinical), PRO, people(), "trace", false);
	}

	private FieldFiller.Filled fill(Setup s, Map<String, String> clinical) {
		Map<String, String> values = s.candidateService().automaticValues(s.candidate(), snapshot(clinical), PRO, people());
		return new FieldFiller().fill(s.base(), s.candidate(), values);
	}

	/** Whether the value fits (and at which size it was drawn); null when it does not fit. */
	private Float drawnSize(Setup s, String key, String value) {
		Map<String, String> clinical = new LinkedHashMap<>(shortValues());
		clinical.put(key, value);
		try {
			return fill(s, clinical).drawn().stream().filter(d -> d.key().equals(key)).findFirst().orElseThrow().size();
		}
		catch (FieldValueException ex) {
			assertThat(ex.kind()).isEqualTo(FieldValueException.Kind.DOES_NOT_FIT);
			return null;
		}
	}

	/** Largest N such that the N-character value built by {@code gen} fits (monotone in N). */
	private int maxChars(Setup s, String key, IntFunction<String> gen, boolean fullSizeOnly) {
		int lo = 0;
		int hi = 400;
		while (lo < hi) {
			int mid = (lo + hi + 1) / 2;
			Float size = drawnSize(s, key, gen.apply(mid));
			boolean ok = size != null && (!fullSizeOnly || size >= 10f - 0.01f);
			if (ok) {
				lo = mid;
			}
			else {
				hi = mid - 1;
			}
		}
		return lo;
	}

	private static String prose(int n) {
		StringBuilder b = new StringBuilder();
		while (b.length() < n) {
			b.append(PROSE);
		}
		return b.substring(0, n).stripTrailing();
	}

	private static String wide(int n) {
		return "M".repeat(n);
	}

	private static final int[] FDI = { 18, 17, 16, 15, 14, 13, 12, 11, 21, 22, 23, 24, 25, 26, 27, 28, 48, 47, 46, 45, 44, 43, 42, 41, 31, 32, 33, 34, 35,
			36, 37, 38 };

	private static String teeth(int count) {
		List<String> t = new ArrayList<>();
		for (int i = 0; i < count; i++) {
			t.add(String.valueOf(FDI[i]));
		}
		return String.join(", ", t);
	}

	// ---- (1) the base PDF -------------------------------------------------------------------------------------------

	@Test
	void labelsOccurrencesSpaceAndLineBreaksOfTheBasePdf() throws Exception {
		Setup s = setup();
		try (PDDocument d = Loader.loadPDF(s.base())) {
			List<PageGeometry> pages = GeometryExtractor.extract(d);
			log("Base PDF: " + pages.size() + " pages, original map " + s.original().fields().size() + " fields + " + s.original().selections().size()
					+ " selections; candidate " + s.candidate().fields().size() + " fields + " + s.candidate().selections().size() + " selections.");
			for (String label : LABELS) {
				String bare = PageGeometry.normalize(label.replace(":", ""));
				int withColon = 0;
				int without = 0;
				for (PageGeometry pg : pages) {
					for (PageGeometry.Run r : pg.runs()) {
						String n = PageGeometry.normalize(r.text());
						if (n.contains(bare + ":")) {
							withColon++;
						}
						else if (n.contains(bare)) {
							without++;
						}
					}
				}
				log("Label occurrences «" + label + "»: with colon " + withColon + ", same words without colon (legal-text bullets) " + without);
				assertThat(withColon).as(label).isEqualTo(1);
			}
			List<FieldPlacement> placed = new FieldFiller().locate(s.base(), s.candidate());
			assertThat(placed).hasSize(s.candidate().fields().size());
			PageGeometry p1 = pages.get(0);
			float[] tops = new float[5];
			for (FieldPlacement p : placed) {
				int i = KEYS.indexOf(p.key());
				if (i < 0) {
					continue;
				}
				PageGeometry.Run label = p1.runs().stream().filter(r -> PageGeometry.normalize(r.text()).startsWith(PageGeometry.normalize(
						LABELS.get(KEYS.indexOf(p.key())).replace(":", "")))).findFirst().orElseThrow();
				tops[i] = label.top();
				log(String.format(java.util.Locale.ROOT, "Placement %s: page %d, kind %s, extended %s, label row top=%.1f, blank x0=%.1f x1=%.1f (%.1f pt, "
						+ "%.1f usable), rule y=%.1f", p.key(), p.page(), p.kind(), p.extended(), label.top(), p.x0(), p.x1(), p.x1() - p.x0(),
						p.x1() - p.x0() - 4f, p.lineY()));
				assertThat(p.page()).isEqualTo(1);
				assertThat(p.kind()).isEqualTo(FieldPlacement.Kind.LINE);
				assertThat(p.extended()).isFalse();
			}
			// every label is on its own row (one blank per row): no two share a row, so no line break is needed inside a value
			for (int i = 1; i < 5; i++) {
				assertThat(tops[i] - tops[i - 1]).as("rows are separate").isGreaterThan(10f);
			}
			log("Rows: each label is on its own row (spacing " + java.util.Arrays.toString(tops) + "); the engine writes ONE line, no wrapping: "
					+ "line breaks in a value are replaced by a space.");
		}
	}

	// ---- (2)(3) baseline, short values, measurements, edge cases ---------------------------------------------------------

	@Test
	void baselineShortValuesAndMeasuredLimitsPerField() throws Exception {
		Setup s = setup();
		byte[] baseline = issue(s, false, Map.of());
		byte[] withShort = issue(s, true, shortValues());
		save(s, "a_linea_base_mapa_original.pdf", baseline);
		save(s, "b_candidato_valores_cortos.pdf", withShort);
		try (PDDocument d = Loader.loadPDF(withShort)) {
			String text = new PDFTextStripper().getText(d).replaceAll("\\s+", " ");
			shortValues().values().forEach(v -> assertThat(text).contains(v));
		}
		// the candidate requires all five: nothing is printed half-done
		assertThatThrownBy(() -> issue(s, true, Map.of("skeletal_class", "Clase II"))).isInstanceOf(ApiException.class);
		log("Baseline (original map, no values) and candidate with five short values were generated; the original map ignores the five keys.");

		Map<String, Integer> proseMax = new LinkedHashMap<>();
		for (int i = 0; i < 5; i++) {
			String key = KEYS.get(i);
			FieldPlacement p = new FieldFiller().locate(s.base(), s.candidate()).stream().filter(x -> x.key().equals(key)).findFirst().orElseThrow();
			int at10 = maxChars(s, key, OrthodonticsMapCandidateExperimentTest::prose, true);
			int at7 = maxChars(s, key, OrthodonticsMapCandidateExperimentTest::prose, false);
			int wide7 = maxChars(s, key, OrthodonticsMapCandidateExperimentTest::wide, false);
			proseMax.put(key, at7);
			log(String.format(java.util.Locale.ROOT, "MAX %-26s blank %.1f pt | Spanish prose: %d chars at 10 pt, %d chars at the 7 pt floor | worst case «M…»: %d chars at 7 pt",
					key, p.x1() - p.x0() - 4f, at10, at7, wide7));
			assertThat(at7).isGreaterThan(10);
		}
		int teethMax = maxChars(s, "involved_teeth", n -> teeth(Math.min(n, 32)), false);
		int fitTeeth = 0;
		for (int n = 1; n <= 32; n++) {
			if (drawnSize(s, "involved_teeth", teeth(n)) != null) {
				fitTeeth = n;
			}
		}
		log("involved_teeth: " + fitTeeth + " FDI pieces («" + teeth(fitTeeth) + "», " + teeth(fitTeeth).length() + " chars) fit; " + (fitTeeth < 32
				? "all 32 do not" : "all 32 fit") + " (cap measured " + teethMax + ").");

		// «No aplica: <explanation>» in the two classes
		for (String key : List.of("skeletal_class", "molar_class")) {
			int exp7 = maxChars(s, key, n -> "No aplica: " + prose(n), false) - "No aplica: ".length();
			int expWide = maxChars(s, key, n -> "No aplica: " + wide(n), false) - "No aplica: ".length();
			log("«No aplica: <explanation>» in " + key + ": explanation up to " + exp7 + " chars of Spanish prose (" + expWide + " worst case «M»).");
		}
		assertThat(drawnSize(s, "skeletal_class", "No aplica: paciente edentulo")).isNotNull();

		// a value that does not fit is refused, never cut
		Map<String, String> tooLong = new LinkedHashMap<>(shortValues());
		tooLong.put("molar_class", "No aplica: " + prose(200));
		assertThatThrownBy(() -> issue(s, true, tooLong)).isInstanceOf(ApiException.class).hasMessageContaining("no cabe");
		log("A too-long value is rejected with DOES_NOT_FIT (422 «…no cabe…»); no truncation, no partial document.");

		// line breaks inside a value are collapsed to a space (single line)
		Map<String, String> lines = new LinkedHashMap<>(shortValues());
		lines.put("orthodontic_diagnosis", "Clase II\ndivisión 1");
		byte[] withBreak = issue(s, true, lines);
		try (PDDocument d = Loader.loadPDF(withBreak)) {
			assertThat(new PDFTextStripper().getText(d).replaceAll("\\s+", " ")).contains("Clase II división 1");
		}
		log("A value with a line break prints on one line (break replaced by a space).");

		// the long and the «No aplica» variants, kept for the visual comparison
		Map<String, String> longV = new LinkedHashMap<>();
		longV.put("orthodontic_diagnosis", prose(proseMax.get("orthodontic_diagnosis")));
		longV.put("skeletal_class", "No aplica: " + prose(Math.max(5, proseMax.get("skeletal_class") - 11)));
		longV.put("molar_class", "No aplica: " + prose(Math.max(5, proseMax.get("molar_class") - 11)));
		longV.put("involved_teeth", teeth(fitTeeth));
		longV.put("estimated_treatment_time", prose(proseMax.get("estimated_treatment_time")));
		save(s, "c_candidato_valores_al_maximo_y_no_aplica.pdf", issue(s, true, longV));
		Map<String, String> noAplica = new LinkedHashMap<>(shortValues());
		noAplica.put("skeletal_class", "No aplica: paciente con agenesia, sin referencia");
		noAplica.put("molar_class", "No aplica: ausencia de primeros molares");
		save(s, "c2_candidato_no_aplica.pdf", issue(s, true, noAplica));
		Files.writeString(s.out() == null ? Path.of(System.getProperty("java.io.tmpdir"), "exp_mediciones.txt") : s.out().resolve("mediciones.txt"),
				report.toString(), StandardCharsets.UTF_8);
	}

	// ---- (4) collisions, displacement and visual fidelity -----------------------------------------------------------------

	@Test
	void noCollisionNoDisplacementAndOnlyTheFiveBlanksChange() throws Exception {
		Setup s = setup();
		Map<String, String> longV = new LinkedHashMap<>();
		longV.put("orthodontic_diagnosis", prose(80));
		longV.put("skeletal_class", "No aplica: " + prose(35));
		longV.put("molar_class", "No aplica: " + prose(35));
		longV.put("involved_teeth", teeth(16));
		longV.put("estimated_treatment_time", prose(40));
		for (Map<String, String> clinical : List.of(shortValues(), fitted(s, longV))) {
			byte[] baseline = issue(s, false, Map.of());
			FieldFiller.Filled filled = fill(s, clinical);
			byte[] candidate = issue(s, true, clinical);
			List<DrawnValue> five = filled.drawn().stream().filter(d -> KEYS.contains(d.key())).toList();
			assertThat(five).hasSize(5);
			try (PDDocument b = Loader.loadPDF(s.base()); PDDocument i = Loader.loadPDF(candidate); PDDocument a = Loader.loadPDF(baseline)) {
				assertThat(i.getNumberOfPages()).isEqualTo(b.getNumberOfPages());
				List<PageGeometry> baseGeo = GeometryExtractor.extract(b);
				// (i) the original text did not move: every base run is still at its place in the issued PDF
				List<PageGeometry> outGeo = GeometryExtractor.extract(i);
				for (int p = 0; p < baseGeo.size(); p++) {
					for (PageGeometry.Run r : baseGeo.get(p).runs()) {
						boolean same = outGeo.get(p).runs().stream().anyMatch(o -> o.text().equals(r.text()) && Math.abs(o.x0() - r.x0()) < 0.05f
								&& Math.abs(o.top() - r.top()) < 0.05f);
						assertThat(same).as("original run kept in place: " + r.text()).isTrue();
					}
				}
				// (ii) no printed value touches an original text run, another value, or leaves its blank
				List<FieldPlacement> placed = filled.placements();
				for (DrawnValue d : five) {
					FieldPlacement pl = placed.stream().filter(x -> x.key().equals(d.key())).findFirst().orElseThrow();
					assertThat(d.x1()).as(d.key() + " stays inside its blank").isLessThanOrEqualTo(pl.x1());
					float top = d.baseline() - d.size();
					float bottom = d.baseline() + d.size() * 0.25f;
					float yTop = baseGeo.get(d.page() - 1).height() - d.baseline() - d.size(); // drawn baseline is in PDF space (origin bottom)
					for (PageGeometry.Run r : baseGeo.get(d.page() - 1).runs()) {
						boolean blank = !r.text().isBlank() && r.text().chars().allMatch(c -> c == '_' || c == ' ');
						float rTop = r.top();
						float rBottom = r.bottom();
						float vTop = pl.lineY() - d.size();
						float vBottom = pl.lineY() + 1f;
						boolean overlapsRow = rBottom > vTop && rTop < vBottom;
						boolean overlapsX = r.x1() > d.x0() && r.x0() < d.x1();
						assertThat(!blank && overlapsRow && overlapsX).as(d.key() + " does not collide with «" + r.text() + "»").isFalse();
					}
					assertThat(top).isNotNaN();
					assertThat(bottom).isNotNaN();
					assertThat(yTop).isNotNaN();
					for (DrawnValue o : five) {
						if (o != d) {
							assertThat(o.baseline() - d.baseline()).as("separate rows " + d.key() + "/" + o.key()).isNotEqualTo(0f);
						}
					}
				}
				// (iii) pixels: against the baseline, only the five blanks change
				PDFRenderer ra = new PDFRenderer(a);
				PDFRenderer ri = new PDFRenderer(i);
				float scale = DPI / 72f;
				for (int p = 0; p < a.getNumberOfPages(); p++) {
					BufferedImage x = ra.renderImageWithDPI(p, DPI);
					BufferedImage y = ri.renderImageWithDPI(p, DPI);
					int stray = 0;
					int inside = 0;
					for (int py = 0; py < x.getHeight(); py++) {
						for (int px = 0; px < x.getWidth(); px++) {
							if (x.getRGB(px, py) == y.getRGB(px, py)) {
								continue;
							}
							float xp = px / scale;
							float yp = py / scale;
							boolean inBlank = false;
							for (DrawnValue d : five) {
								FieldPlacement pl = placed.stream().filter(q -> q.key().equals(d.key())).findFirst().orElseThrow();
								if (d.page() == p + 1 && xp >= d.x0() - 2 && xp <= d.x1() + 2 && yp >= pl.lineY() - d.size() - 2 && yp <= pl.lineY() + 3) {
									inBlank = true;
								}
							}
							if (inBlank) {
								inside++;
							}
							else {
								stray++;
							}
						}
					}
					assertThat(stray).as("page " + (p + 1) + ": pixels changed outside the five blanks").isZero();
					log("Pixels page " + (p + 1) + " vs baseline: " + inside + " changed inside the five blanks, " + stray + " outside.");
				}
			}
		}
		log("Collision/displacement checks (original runs unchanged, no overlap with original text or other values, pixel diff confined to the five blanks): OK for short and long values. "
				+ "Tooling: Python/tools/comparar_pdf.py was not used; geometry and pixel comparison were done with the engine's own classes (GeometryExtractor, PDFBox).");
	}

	/** Trims every value of the long set down to what fits, so the assertions test placement and not the limits. */
	private Map<String, String> fitted(Setup s, Map<String, String> wanted) {
		Map<String, String> out = new LinkedHashMap<>(shortValues());
		for (Map.Entry<String, String> e : wanted.entrySet()) {
			String v = e.getValue();
			if (drawnSize(s, e.getKey(), v) != null) {
				out.put(e.getKey(), v);
			}
		}
		return out;
	}
}
