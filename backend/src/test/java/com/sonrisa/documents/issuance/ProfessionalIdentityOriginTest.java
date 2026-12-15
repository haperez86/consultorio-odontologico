package com.sonrisa.documents.issuance;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.sonrisa.documents.issuance.DocumentRepository.ParticipantRow;
import com.sonrisa.documents.overlay.FieldMapConfig;
import com.sonrisa.documents.overlay.FieldMapConfig.FieldSpec;
import com.sonrisa.documents.overlay.FieldMapConfig.Participant;
import com.sonrisa.documents.overlay.FieldMapConfig.Source;
import com.sonrisa.documents.professional.VerifiedProfessional;

import tools.jackson.databind.json.JsonMapper;

/** The professional identity printed by a clinic format has exactly one origin: the verified profile frozen at issuing. */
class ProfessionalIdentityOriginTest {

	private static FieldSpec f(String key, Participant who) {
		return new FieldSpec(key, key, "S", "C", 1, who, Source.PROFESSIONAL, true);
	}

	private final FidelityPdfService service = new FidelityPdfService(c -> java.util.Optional.empty(), null, null, () -> java.time.ZoneOffset.UTC,
			JsonMapper.builder().build());

	private final FieldMapConfig config = new FieldMapConfig(List.of("S"), List.of("C"),
			List.of(f("professional.name", Participant.PROFESSIONAL), f("professional.registry", Participant.PROFESSIONAL),
					f("professional.specialty", Participant.PROFESSIONAL), f("professional.title", Participant.PROFESSIONAL),
					f("sign.professional.name", Participant.PROFESSIONAL), f("sign.professional.registry", Participant.PROFESSIONAL)),
			List.of());

	private static ParticipantRow dentist(String name) {
		return new ParticipantRow(UUID.randomUUID(), UUID.randomUUID(), "DENTIST", name, null, null, null, null, UUID.randomUUID(), true, 0,
				"PENDING", null);
	}

	@Test
	void everyProfessionalValueComesFromTheVerifiedIdentityAndNeverFromTheDraftValues() {
		VerifiedProfessional pro = new VerifiedProfessional(UUID.randomUUID(), "Dra. Ángela Peña Núñez", "RP-0001", "Endodoncia", "Dra.", null, null);
		// Draft values (what a person could have typed or an old snapshot kept) must not win.
		Map<String, String> draft = Map.of("dentist_name", "Nombre escrito a mano", "dentist_license", "RP-FALSO", "professional_specialty", "Otra");
		Map<String, String> out = service.automaticValues(config, draft, pro, List.of(dentist("Otro nombre de la cuenta")));
		assertThat(out).containsEntry("professional.name", "Dra. Ángela Peña Núñez").containsEntry("sign.professional.name", "Dra. Ángela Peña Núñez")
				.containsEntry("professional.registry", "RP-0001").containsEntry("sign.professional.registry", "RP-0001")
				.containsEntry("professional.specialty", "Endodoncia").containsEntry("professional.title", "Dra.");
	}

	@Test
	void withoutAVerifiedIdentityNothingProfessionalIsPrintedSoTheRequiredFieldsBlockTheIssuing() {
		Map<String, String> out = service.automaticValues(config, Map.of("dentist_name", "Escrito", "dentist_license", "X"), null, List.of(dentist("Cuenta")));
		assertThat(out).doesNotContainKeys("professional.name", "professional.registry", "sign.professional.name", "sign.professional.registry");
	}

	@Test
	void optionalSpecialtyAndTitleAreSimplyAbsentWhenTheProfileHasNone() {
		VerifiedProfessional pro = new VerifiedProfessional(UUID.randomUUID(), "Dr. Sin Especialidad", "RP-9", null, null, null, null);
		Map<String, String> out = service.automaticValues(config, Map.of(), pro, List.of(dentist("x")));
		assertThat(out).doesNotContainKeys("professional.specialty", "professional.title").containsEntry("professional.name", "Dr. Sin Especialidad");
	}
}
