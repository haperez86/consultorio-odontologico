package com.sonrisa.documents.importer;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/** Key stability across imports of one template: same file, small format changes, known keys, and changes of meaning. */
class DocxImporterKeyStabilityTest {

	private static final Map<String, String> MANIFEST = Map.of("nombre", "patient_name", "fecha", "document_date",
			"n", "record_number");
	private static final FieldKeyResolver RESOLVER = label -> Optional
			.ofNullable(MANIFEST.get(FieldClassifier.normalize(label).toLowerCase(java.util.Locale.ROOT)));

	private final DocxImporter importer = new DocxImporter();

	private static String paragraphs(String... lines) {
		StringBuilder sb = new StringBuilder();
		for (String line : lines) {
			sb.append(DocxBuilder.paragraph(line));
		}
		return sb.toString();
	}

	private ImportedTemplate imported(String body, Map<String, List<String>> prior) {
		return importer.importDocx(DocxBuilder.withBody(body).build(), RESOLVER, prior);
	}

	private static List<String> keys(ImportedTemplate t) {
		return t.fields().stream().map(DetectedField::key).toList();
	}

	private static Map<String, List<String>> priorOf(ImportedTemplate t) {
		Map<String, List<String>> prior = new LinkedHashMap<>();
		t.fields().forEach(f -> prior.computeIfAbsent(DocxImporter.normalizeLabel(f.label()), k -> new java.util.ArrayList<>())
				.add(f.key()));
		return prior;
	}

	private static final String BODY = paragraphs("Nombre: ____", "Antecedente especial: ____", "Fecha: __/__/____",
			"Comprendo que debo:");

	@Test
	void importingTheSameDocumentTwiceGivesTheSameKeysInTheSameOrder() {
		ImportedTemplate first = imported(BODY, Map.of());
		ImportedTemplate second = imported(BODY, Map.of());
		assertThat(keys(second)).isEqualTo(keys(first)).doesNotHaveDuplicates();
		assertThat(second.review().fields()).isEqualTo(first.review().fields());
	}

	@Test
	void aReimportWithSmallFormatChangesKeepsEveryKey() {
		ImportedTemplate first = imported(BODY, Map.of());
		String changed = paragraphs("Nombre:  ______", "  Antecedente   especial :____", "Fecha: ___ / ___ / ______",
				"Comprendo que debo:");
		ImportedTemplate second = imported(changed, priorOf(first));
		assertThat(keys(second)).isEqualTo(keys(first));
	}

	@Test
	void aKeyTheStoredVersionAlreadyUsesIsKeptEvenWhenTheManifestWouldNowChooseAnother() {
		// The stored version called this field "historia_clinica_n" (older importer); today's manifest says record_number.
		Map<String, List<String>> prior = Map.of(DocxImporter.normalizeLabel("N"), List.of("historia_clinica_n"));
		ImportedTemplate t = imported(paragraphs("N: ____"), prior);
		assertThat(keys(t)).containsExactly("historia_clinica_n");
		// Without history the new manifest key applies.
		assertThat(keys(imported(paragraphs("N: ____"), Map.of()))).containsExactly("record_number");
	}

	@Test
	void sameLabelsInDifferentRolesAreNotConfusedAndAChangeOfMeaningIsReported() {
		// Stored version: "Nombre" was the patient's field. Now the same label sits under the dentist's heading.
		String body = paragraphs("Nombre: ____", "ODONTÓLOGO TRATANTE", "Nombre: ____");
		Map<String, List<String>> prior = Map.of(DocxImporter.normalizeLabel("Nombre"), List.of("patient_name"));
		ImportedTemplate t = imported(body, prior);
		assertThat(keys(t)).contains("patient_name", "dentist_name");
		assertThat(t.review().notes()).anySatisfy(n -> {
			assertThat(n.code()).isEqualTo("KEY_CHANGED");
			assertThat(n.text()).contains("patient_name").contains("dentist_name");
		});
	}

	@Test
	void aNewLabelGetsANewKeyAndNeverTakesAnotherFieldsKey() {
		Map<String, List<String>> prior = Map.of(DocxImporter.normalizeLabel("Antecedente especial"), List.of("antecedente_especial"));
		ImportedTemplate t = imported(paragraphs("Antecedente especial: ____", "Alergia a latex: ____"), prior);
		assertThat(keys(t)).containsExactly("antecedente_especial", "alergia_a_latex");
	}

	@Test
	void consecutiveSignerHeadingsAreReportedAsAmbiguousColumnsAndNothingIsAssignedToOne() {
		ImportedTemplate t = imported(paragraphs("ODONTÓLOGO TRATANTE", "PACIENTE O REPRESENTANTE LEGAL", "TESTIGO (OPCIONAL)",
				"Nombre: ____"), Map.of());
		assertThat(t.review().notes()).anySatisfy(n -> assertThat(n.code()).isEqualTo("AMBIGUOUS_COLUMNS"));
		assertThat(keys(t)).containsExactly("patient_name");
	}

	@Test
	void aBoxDrawnAsAShapeWithoutTextIsReportedAsPendingNotInvented() {
		String shape = "<w:p><w:r><w:drawing><wps:wsp><wps:spPr/></wps:wsp></w:drawing></w:r></w:p>";
		ImportedTemplate t = imported(shape + paragraphs("Nombre: ____"), Map.of());
		assertThat(t.review().notes()).anySatisfy(n -> {
			assertThat(n.code()).isEqualTo("DRAWN_SHAPES");
			assertThat(n.text()).isEqualTo("1");
		});
		assertThat(keys(t)).containsExactly("patient_name");
		assertThat(t.review().selections()).isEmpty();
	}
}
