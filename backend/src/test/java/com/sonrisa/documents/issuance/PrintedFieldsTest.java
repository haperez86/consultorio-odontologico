package com.sonrisa.documents.issuance;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.ZoneId;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.sonrisa.documents.overlay.FieldFiller;
import com.sonrisa.documents.overlay.FieldMapConfig;
import com.sonrisa.documents.overlay.FieldMapConfig.FieldSpec;
import com.sonrisa.documents.overlay.FieldMapConfig.Participant;
import com.sonrisa.documents.overlay.FieldMapConfig.Source;

/** Which captured data a reviewed map puts on paper, so nothing is lost in silence. */
class PrintedFieldsTest {

	private static FieldSpec field(String key) {
		return new FieldSpec(key, "Etiqueta", null, null, 1, Participant.PATIENT, Source.MANUAL, false);
	}

	private static FieldMapConfig map(String... keys) {
		return new FieldMapConfig(List.of(), List.of(), java.util.Arrays.stream(keys).map(PrintedFieldsTest::field).toList());
	}

	@Test
	void onlyWhatTheMapPlacesCountsAsPrinted() {
		var printed = FidelityPdfService.printedDraftKeys(map("patient.name", "professional.registry", "record.number",
				"orthodontic.diagnosis", "sign.witness.name"));

		assertThat(printed).contains("patient_name", "dentist_license", "record_number", "orthodontic_diagnosis");
		// The witness column is filled from the registered participant, never from what was typed in the draft.
		assertThat(printed).doesNotContain("witness_name", "document_date", "molar_class");
	}

	@Test
	void theDocumentDateIsPrintedAsDayMonthYear() {
		var service = new FidelityPdfService(code -> java.util.Optional.empty(), docx -> docx, new FieldFiller(),
				() -> ZoneId.of("America/Bogota"), tools.jackson.databind.json.JsonMapper.builder().build());

		assertThat(service.automaticValues(map("document.date"), Map.of("document_date", "2026-12-28"), null, List.of()))
				.containsEntry("document.date", "28/12/2026");
	}
}
