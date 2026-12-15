package com.sonrisa.documents.templates;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.Test;

import com.sonrisa.documents.core.DocumentContent.SignerRole;
import com.sonrisa.documents.overlay.FieldMapConfig;
import com.sonrisa.documents.overlay.FieldMapConfig.Participant;
import com.sonrisa.documents.overlay.FieldMapConfig.SignatureSpec;

/** Which participants have a signature area of their own in a clinic format (field map). Synthetic maps only. */
class SignatureAreaPolicyTest {

	private static FieldMapConfig map(Participant... who) {
		List<SignatureSpec> specs = new java.util.ArrayList<>();
		int n = 0;
		for (Participant p : who) {
			specs.add(new SignatureSpec("signature." + p.name().toLowerCase() + n++, "Firma:", "FIRMAS", "COL" + n, 1, p));
		}
		return new FieldMapConfig(List.of("FIRMAS"), List.of(), List.of(), specs);
	}

	private static Set<String> areas(FieldMapConfig config) {
		return SignatureAreaPolicy.rolesWithArea(new com.sonrisa.documents.core.DocumentContent(null, List.of(), List.of(), List.of()), Optional.of(config));
	}

	@Test
	void aThreeColumnFormatGivesEveryParticipantTheirOwnArea() {
		Set<String> areas = areas(map(Participant.PATIENT, Participant.PROFESSIONAL, Participant.WITNESS));
		assertThat(areas).containsExactlyInAnyOrder("PATIENT", "LEGAL_REPRESENTATIVE", "DENTIST", "ORTHODONTIST", "WITNESS");
		assertThat(SignatureAreaPolicy.withoutArea(List.of("PATIENT", "DENTIST", "WITNESS"), areas)).isEmpty();
	}

	@Test
	void aFormatWithoutAWitnessColumnReportsTheWitnessInsteadOfUsingAnotherArea() {
		Set<String> areas = areas(map(Participant.PATIENT, Participant.PROFESSIONAL));
		assertThat(SignatureAreaPolicy.withoutArea(List.of("PATIENT", "DENTIST", "WITNESS", "WITNESS"), areas)).containsExactly("WITNESS");
		assertThat(SignatureAreaPolicy.message(List.of("WITNESS"))).contains("testigo").contains("área de firma");
	}

	@Test
	void aFormatWithOnlyThePatientAreaReportsTheProfessional() {
		Set<String> areas = areas(map(Participant.PATIENT));
		assertThat(SignatureAreaPolicy.withoutArea(List.of("PATIENT", "ORTHODONTIST"), areas)).containsExactly("ORTHODONTIST");
		assertThat(SignatureAreaPolicy.message(List.of("ORTHODONTIST"))).contains("ortodoncista tratante");
	}

	@Test
	void theRepresentativeUsesThePatientAreaAndTheProfessionalAreaServesBothProfessionalRoles() {
		assertThat(SignatureAreaPolicy.placeFor(SignerRole.LEGAL_REPRESENTATIVE, Set.of(SignerRole.PATIENT))).contains(SignerRole.PATIENT);
		assertThat(SignatureAreaPolicy.placeFor(SignerRole.LEGAL_REPRESENTATIVE, Set.of(SignerRole.PATIENT, SignerRole.LEGAL_REPRESENTATIVE)))
				.contains(SignerRole.LEGAL_REPRESENTATIVE);
		assertThat(SignatureAreaPolicy.placeFor(SignerRole.DENTIST, Set.of(SignerRole.ORTHODONTIST))).contains(SignerRole.ORTHODONTIST);
		assertThat(SignatureAreaPolicy.placeFor(SignerRole.WITNESS, Set.of(SignerRole.PATIENT, SignerRole.DENTIST))).isEmpty();
		assertThat(SignatureAreaPolicy.placeFor(SignerRole.PATIENT, Set.of(SignerRole.WITNESS))).isEmpty();
	}
}
