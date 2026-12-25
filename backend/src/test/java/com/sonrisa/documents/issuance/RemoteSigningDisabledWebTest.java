package com.sonrisa.documents.issuance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.util.UUID;

import org.junit.jupiter.api.Test;

/** The shipped configuration (no test profile): without a delivery channel nobody in the clinic can obtain a signing link or its code. */
class RemoteSigningDisabledWebTest extends SigningWebSupport {

	@Test
	void theDentistGetsNeitherLinkNorCodeAndNothingIsRecordedAsSent() throws Exception {
		String body = requestLink("DENTIST", patient.documentId(), patient.id()).andExpect(status().isConflict())
				.andExpect(jsonPath("$.token").doesNotExist()).andExpect(jsonPath("$.otp").doesNotExist())
				.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);

		assertThat(body).contains("firma remota no está disponible");
		assertThat(state.doc(patient.documentId()).status()).isEqualTo("PENDIENTE_FIRMA");
		verify(repository, never()).insertLink(any(), any(), any(), any(), any(), anyInt(), any(), any());
		verify(repository, never()).revokeActiveLinks(any());
		verify(repository, never()).insertEvent(any(), any(), any(), any(), any());
		verify(audit, never()).record(any(), any(), any(), any(), any(), any());
	}

	@Test
	void adminAndAssistantCannotEvenAsk() throws Exception {
		requestLink("ADMIN", patient.documentId(), patient.id()).andExpect(status().isForbidden());
		requestLink("ASSISTANT", patient.documentId(), patient.id()).andExpect(status().isForbidden());
	}

	@Test
	void aLinkTheSignerAlreadyHoldsStillWorks() throws Exception {
		String token = "T".repeat(43);
		repository.insertLink(UUID.randomUUID(), patient.documentId(), patient.id(), SigningService.sha256(token),
				SigningService.sha256(token + ":123456"), 5, UUID.randomUUID(), OffsetDateTime.now().plusHours(1));

		pub("document", token, "123456").andExpect(status().isOk());
		pub("sign", token, "123456").andExpect(status().isOk()).andExpect(jsonPath("$.documentStatus").value("FIRMADO"));
	}
}
