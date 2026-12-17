package com.sonrisa.documents.templates;

import static org.assertj.core.api.Assertions.assertThat;

import com.sonrisa.documents.importer.DocxImporter;
import com.sonrisa.documents.importer.ImportReview.SignerSuggestion;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.zip.ZipInputStream;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/**
 * Expected signer suggestions for the clinic's 14 formats, checked against what each format prints. Skipped unless
 * {@code SONRISA_PRIVATE_DOCX_DIR} points at the private copies (they never enter the repository). Notation: role, "?" when
 * the suggestion is not confident, "(op)" when the format prints "opcional". Obligatoriedad is never part of a suggestion.
 */
class ClinicFormatsSignerMatrixTest {

	private static final Set<String> STANDARD = Set.of("DENTIST", "PATIENT?", "WITNESS(op)");

	private static final Map<String, Set<String>> EXPECTED = new LinkedHashMap<>();
	static {
		for (String name : new String[] { "ACLARAMIENTO", "ANESTESIA", "CARILLAS ESTETICAS", "CORONA FIJAS", "EXODONCIA",
				"PROTESIS PARCIAL REMOVIBLE", "PROTESIS TOTAL REMOVIBLE", "PULPECTOMIA", "PULPOTOMIA", "RESINAS",
				"TRATAMIENTO DE CONDUCTOS" }) {
			EXPECTED.put(name, STANDARD);
		}
		EXPECTED.put("ORTODONCIA", Set.of("ORTHODONTIST", "PATIENT?", "WITNESS(op)"));
		// The adult column heading is printed concatenated with the dentist's: no patient signer is invented.
		EXPECTED.put("PACIENTE CRONICO", Set.of("DENTIST", "WITNESS(op)"));
		// The minor is the patient; the representative signs and is a separate signer.
		EXPECTED.put("PACIENTE PEDIATRICO", Set.of("LEGAL_REPRESENTATIVE", "DENTIST", "WITNESS(op)"));
	}

	/** What each suggested role must be backed by in the printed text (normalized, accents ignored). */
	private static final Map<String, String> EVIDENCE = Map.of("DENTIST", "ODONTOLOGO TRATANTE", "WITNESS", "TESTIGO",
			"ORTHODONTIST", "ORTODONCISTA", "LEGAL_REPRESENTATIVE", "REPRESENTANTE LEGAL", "PATIENT", "PACIENTE");

	private static String printedText(byte[] docx) throws Exception {
		try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(docx))) {
			for (var e = zip.getNextEntry(); e != null; e = zip.getNextEntry()) {
				if (e.getName().equals("word/document.xml")) {
					String xml = new String(zip.readAllBytes(), StandardCharsets.UTF_8);
					return DocxImporter.normalizeLabel(xml.replaceAll("(?s)</w:p>", " ").replaceAll("<[^>]+>", ""));
				}
			}
		}
		throw new IllegalStateException("no document.xml");
	}

	@Test
	void everySuggestionMatchesWhatTheFormatPrints() throws Exception {
		String dir = System.getenv("SONRISA_PRIVATE_DOCX_DIR");
		Assumptions.assumeTrue(dir != null && !dir.isBlank(), "SONRISA_PRIVATE_DOCX_DIR not set");
		DocxImporter importer = new DocxImporter();
		int checked = 0;
		for (var entry : EXPECTED.entrySet()) {
			Path file = Path.of(dir, entry.getKey() + ".docx");
			Assumptions.assumeTrue(Files.exists(file), "missing " + file.getFileName());
			byte[] bytes = Files.readAllBytes(file);
			Set<String> actual = importer.importDocx(bytes, null).review().signers().stream().map(ClinicFormatsSignerMatrixTest::notation)
					.collect(Collectors.toCollection(TreeSet::new));
			assertThat(actual).as(entry.getKey()).isEqualTo(new TreeSet<>(entry.getValue()));
			String text = printedText(bytes);
			for (SignerSuggestion s : importer.importDocx(bytes, null).review().signers()) {
				assertThat(text).as(entry.getKey() + " prints the heading of " + s.role()).contains(EVIDENCE.get(s.role().name()));
			}
			checked++;
		}
		assertThat(checked).isEqualTo(14);
	}

	private static String notation(SignerSuggestion s) {
		return s.role().name() + (s.confident() ? "" : "?") + (s.optionalMention() ? "(op)" : "");
	}
}
