package com.sonrisa.documents.templates;

import com.sonrisa.documents.core.DocumentContent;
import com.sonrisa.documents.core.DocumentContent.Block;
import com.sonrisa.documents.core.DocumentContent.Cell;
import com.sonrisa.documents.core.DocumentContent.SignatureBlock;
import com.sonrisa.documents.core.DocumentContent.TableBlock;
import com.sonrisa.documents.importer.DocxImporter;
import com.sonrisa.documents.importer.ImportedTemplate;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/**
 * Measurement harness, not a gate: imports the clinic's private formats and writes what the importer detects as JSON so
 * two versions of the importer can be compared. Skipped unless {@code SONRISA_PRIVATE_DOCX_DIR} (the formats) and
 * {@code IMPORTER_REPORT_OUT} (the output file) are set. The formats never enter the repository.
 */
class ClinicFormatsImporterReportTest {

	private static void signatures(List<Block> blocks, List<Map<String, String>> out) {
		for (Block block : blocks) {
			if (block instanceof SignatureBlock s) {
				out.add(Map.of("role", s.role().name(), "label", s.label()));
			}
			else if (block instanceof TableBlock t) {
				for (List<Cell> row : t.rows()) {
					for (Cell cell : row) {
						signatures(cell.blocks(), out);
					}
				}
			}
		}
	}

	/** One line per block, tables cell by cell, so the order in which labels and headings appear can be inspected. */
	private static void outline(List<Block> blocks, String prefix, List<String> out) {
		for (Block block : blocks) {
			if (block instanceof SignatureBlock s) {
				out.add(prefix + "SIG[" + s.role() + "] " + s.label());
			}
			else if (block instanceof TableBlock t) {
				int r = 0;
				for (List<Cell> row : t.rows()) {
					int c = 0;
					for (Cell cell : row) {
						outline(cell.blocks(), prefix + "T" + r + "." + c + " ", out);
						c++;
					}
					r++;
				}
			}
			else if (block instanceof DocumentContent.ParagraphBlock p) {
				StringBuilder sb = new StringBuilder();
				for (DocumentContent.Run run : p.runs()) {
					sb.append(run.fieldKey() != null ? "{" + run.fieldKey() + "}" : run.text());
				}
				out.add(prefix + "P " + sb);
			}
			else {
				out.add(prefix + block.getClass().getSimpleName());
			}
		}
	}

	@Test
	void writesWhatTheImporterDetectsInEveryFormat() throws Exception {
		String dir = System.getenv("SONRISA_PRIVATE_DOCX_DIR");
		String outFile = System.getenv("IMPORTER_REPORT_OUT");
		Assumptions.assumeTrue(dir != null && !dir.isBlank() && outFile != null && !outFile.isBlank(), "private formats not configured");
		JsonMapper mapper = JsonMapper.builder().build();
		FieldManifest manifest = new FieldManifest(mapper);
		DocxImporter importer = new DocxImporter();
		Map<String, Object> report = new LinkedHashMap<>();
		List<Path> files;
		try (Stream<Path> s = Files.list(Path.of(dir))) {
			files = s.filter(p -> p.toString().endsWith(".docx")).sorted().toList();
		}
		for (Path file : files) {
			ImportedTemplate imported = importer.importDocx(Files.readAllBytes(file), label -> manifest.match(label).map(FieldManifest.Entry::key));
			DocumentContent content = imported.content();
			List<Map<String, String>> blocks = new ArrayList<>();
			List<Block> all = new ArrayList<>(content.body());
			all.addAll(content.header());
			all.addAll(content.footer());
			signatures(all, blocks);
			Map<String, Object> doc = new LinkedHashMap<>();
			doc.put("fields", imported.fields().stream().map(f -> {
				Map<String, Object> m = new LinkedHashMap<>();
				m.put("key", f.key());
				m.put("label", f.label());
				m.put("type", manifest.byKey(f.key()).map(FieldManifest.Entry::type).orElse("TEXT"));
				return m;
			}).toList());
			doc.put("signatureBlocks", blocks);
			doc.put("suggestedSigners", TemplateService.suggestedSigners(content));
			doc.put("warnings", imported.warnings());
			doc.put("review", imported.review());
			List<String> lines = new ArrayList<>();
			outline(content.body(), "", lines);
			doc.put("outline", lines);
			report.put(file.getFileName().toString().replace(".docx", ""), doc);
		}
		Files.writeString(Path.of(outFile), mapper.writerWithDefaultPrettyPrinter().writeValueAsString(report));
	}

	/** Geometry of the "Firma:" places on the converted PDFs of the formats (SONRISA_PDF_DIR holds the PDFs). */
	@Test
	void writesWhatTheGeometryOfEachSignaturePlaceSays() throws Exception {
		String dir = System.getenv("SONRISA_PDF_DIR");
		String outFile = System.getenv("GEOMETRY_REPORT_OUT");
		Assumptions.assumeTrue(dir != null && !dir.isBlank() && outFile != null && !outFile.isBlank(), "converted formats not configured");
		JsonMapper mapper = JsonMapper.builder().build();
		com.sonrisa.documents.overlay.FieldFiller filler = new com.sonrisa.documents.overlay.FieldFiller();
		Map<String, Object> report = new LinkedHashMap<>();
		List<Path> files;
		try (Stream<Path> s = Files.list(Path.of(dir))) {
			files = s.filter(p -> p.toString().endsWith(".pdf")).sorted().toList();
		}
		for (Path file : files) {
			byte[] pdf = Files.readAllBytes(file);
			List<Map<String, Object>> places = new ArrayList<>();
			String[][] columns = { { "PACIENTE O", "PADRE" }, { "ODONT\u00D3LOGO TRATANTE", "ORTODONCISTA TRATANTE" }, { "TESTIGO" } };
			String[] who = { "PATIENT", "DENTIST", "WITNESS" };
			List<String> allColumns = List.of("PACIENTE O", "PADRE", "ODONT\u00D3LOGO TRATANTE", "ORTODONCISTA TRATANTE", "TESTIGO");
			for (int i = 0; i < columns.length; i++) {
				com.sonrisa.documents.overlay.SignatureAssessment best = null;
				String used = null;
				for (String column : columns[i]) {
					var spec = new com.sonrisa.documents.overlay.FieldMapConfig.SignatureSpec("signature." + who[i], "Firma:", "FIRMAS",
							column, 1, com.sonrisa.documents.overlay.FieldMapConfig.Participant.PATIENT);
					var config = new com.sonrisa.documents.overlay.FieldMapConfig(List.of("FIRMAS"), allColumns, List.of(), List.of(spec));
					var a = filler.assessSignatures(pdf, config).get(0);
					if (best == null || !a.status().equals("MANUAL_REVIEW")) {
						best = a;
						used = column;
					}
				}
				Map<String, Object> m = new LinkedHashMap<>();
				m.put("signer", who[i]);
				m.put("column", used);
				m.put("status", best.status());
				m.put("widthPt", best.widthPt());
				m.put("heightPt", best.heightPt());
				m.put("occupiedBy", best.occupiedBy());
				m.put("reason", best.reason());
				places.add(m);
			}
			List<Map<String, Object>> byOccurrence = new ArrayList<>();
			for (int occurrence = 1; occurrence <= 3; occurrence++) {
				var spec = new com.sonrisa.documents.overlay.FieldMapConfig.SignatureSpec("signature." + occurrence, "Firma:", "FIRMAS",
						null, occurrence, com.sonrisa.documents.overlay.FieldMapConfig.Participant.PATIENT);
				var config = new com.sonrisa.documents.overlay.FieldMapConfig(List.of("FIRMAS"), List.of(), List.of(), List.of(spec));
				var a = filler.assessSignatures(pdf, config).get(0);
				Map<String, Object> m = new LinkedHashMap<>();
				m.put("occurrence", occurrence);
				m.put("status", a.status());
				m.put("widthPt", a.widthPt());
				m.put("heightPt", a.heightPt());
				m.put("occupiedBy", a.occupiedBy());
				m.put("reason", a.reason());
				byOccurrence.add(m);
			}
			Map<String, Object> both = new LinkedHashMap<>();
			both.put("byColumn", places);
			both.put("byOccurrence", byOccurrence);
			report.put(file.getFileName().toString().replace(".pdf", ""), both);
		}
		Files.writeString(Path.of(outFile), mapper.writerWithDefaultPrettyPrinter().writeValueAsString(report));
	}
}
