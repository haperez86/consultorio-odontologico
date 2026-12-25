package com.sonrisa.documents.issuance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mockingDetails;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.util.Arrays;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;

import com.sonrisa.documents.issuance.DocumentRepository.LinkRow;
import com.sonrisa.documents.issuance.DocumentRepository.ParticipantRow;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Remote signing with the simulation explicitly enabled by the test profile. */
@ActiveProfiles("test")
@TestPropertySource(properties = "logging.level.org.springframework.web=DEBUG")
@ExtendWith(OutputCaptureExtension.class)
class RemoteSigningSecurityWebTest extends SigningWebSupport {

	private record Link(String token, String otp) {
	}

	private Link link(ParticipantRow p) throws Exception {
		JsonNode n = new JsonMapper().readTree(requestLink("DENTIST", p.documentId(), p.id()).andExpect(status().isCreated())
				.andExpect(jsonPath("$.delivery").value("SIMULATED")).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
		return new Link(n.get("token").asString(), n.get("otp").asString());
	}

	private LinkRow row(Link l) {
		return state.linksByHash.get(SigningService.sha256(l.token()));
	}

	private static String other(String otp) {
		return "000000".equals(otp) ? "111111" : "000000";
	}

	@Test
	void theValidFlowSignsOnceAndTheLinkCannotBeReused() throws Exception {
		Link l = link(patient);

		pub("open", l.token(), l.otp()).andExpect(status().isOk()).andExpect(jsonPath("$.role").value("PATIENT"));
		pub("document", l.token(), l.otp()).andExpect(status().isOk());
		pub("sign", l.token(), l.otp()).andExpect(status().isOk()).andExpect(jsonPath("$.documentStatus").value("FIRMADO"));

		assertThat(row(l).status()).isEqualTo("USED");
		for (String step : new String[] { "open", "document", "sign", "reject" }) {
			pub(step, l.token(), l.otp()).andExpect(status().isGone());
		}
	}

	@Test
	void anExpiredLinkIsRefusedOnEveryStep() throws Exception {
		for (String step : new String[] { "open", "document", "sign", "reject" }) {
			Link l = link(patient);
			state.replace(row(l), "ACTIVE", 0, OffsetDateTime.now().minusSeconds(1));
			pub(step, l.token(), l.otp()).andExpect(status().isGone());
			assertThat(row(l).status()).isEqualTo("EXPIRED");
		}
	}

	@Test
	void aWrongTokenIsRefusedAndWrongCodesExhaustTheLink() throws Exception {
		Link l = link(patient);
		pub("sign", "A".repeat(43), l.otp()).andExpect(status().isNotFound());

		for (int i = 1; i < 5; i++) {
			pub("document", l.token(), other(l.otp())).andExpect(status().isForbidden());
		}
		pub("document", l.token(), other(l.otp())).andExpect(status().isGone());
		pub("sign", l.token(), l.otp()).andExpect(status().isGone());
		assertThat(row(l).status()).isEqualTo("REVOKED");
	}

	@Test
	void aLinkOnlyReachesTheDocumentOfItsOwnPatient() throws Exception {
		ParticipantRow otherPatient = state.pendingDocument("Paciente Sintético Dos");
		Link mine = link(patient);
		Link theirs = link(otherPatient);

		// The codes are not interchangeable (a one in a million coincidence is replaced).
		if (!mine.otp().equals(theirs.otp())) {
			pub("sign", theirs.token(), mine.otp()).andExpect(status().isForbidden());
		}
		String body = pub("document", mine.token(), mine.otp()).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
		assertThat(body).contains(state.doc(patient.documentId()).unsignedFileId().toString())
				.doesNotContain(state.doc(otherPatient.documentId()).unsignedFileId().toString());
		// Staff cannot mix a document with a participant of another patient's document either.
		requestLink("DENTIST", patient.documentId(), otherPatient.id()).andExpect(status().isNotFound());
	}

	@Test
	void theCodeIsStoredBoundToTheTokenSoTheDatabaseAloneDoesNotRevealIt() throws Exception {
		Link l = link(patient);

		// A plain hash of six digits is reversed by trying a million values; the token, which is never stored, prevents it.
		assertThat(row(l).otpHash()).hasSize(64).isNotEqualTo(SigningService.sha256(l.otp()));
	}

	@Test
	void secretsNeverReachLogsAuditEventsOrErrors(CapturedOutput output) throws Exception {
		Link l = link(patient);
		String wrong = pub("document", l.token(), other(l.otp())).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
		pub("document", l.token(), l.otp()).andExpect(status().isOk());
		pub("sign", l.token(), l.otp()).andExpect(status().isOk());
		String reused = pub("sign", l.token(), l.otp()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);

		String recorded = String.join("\n", mockingDetails(audit).getInvocations().stream().map(i -> Arrays.deepToString(i.getArguments())).toList())
				+ String.join("\n", mockingDetails(repository).getInvocations().stream().map(i -> Arrays.deepToString(i.getArguments())).toList());
		assertThat(recorded).contains("SIGNING_LINK_CREATED").doesNotContain(l.token());
		assertThat(wrong + reused).doesNotContain(l.token()).doesNotContain(l.otp());
		assertThat(output.getAll()).contains("SignBody").doesNotContain(l.token()).doesNotContain("otp=" + l.otp());
	}
}
