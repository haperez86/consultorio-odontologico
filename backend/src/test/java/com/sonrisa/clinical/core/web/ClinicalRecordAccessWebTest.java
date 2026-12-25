package com.sonrisa.clinical.core.web;

import static com.sonrisa.support.RoleSessions.as;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import com.sonrisa.clinical.core.application.ClinicalRecordService;
import com.sonrisa.clinical.core.domain.ClinicalViews.ClinicalSummary;
import com.sonrisa.shared.config.SonrisaProperties;
import com.sonrisa.support.WebSecurityImports;

/** One clinic, one dentist: the dentist opens the record of any patient, and nobody else opens any. No database. */
@WebMvcTest(controllers = ClinicalRecordController.class)
@Import(WebSecurityImports.class)
@EnableConfigurationProperties(SonrisaProperties.class)
class ClinicalRecordAccessWebTest {

	private static final String RECORD = "/api/patients/{patientId}/clinical-record";

	@Autowired
	private MockMvc mvc;
	@MockitoBean
	private ClinicalRecordService service;

	@Test
	void theDentistOpensTheRecordOfEveryPatient() throws Exception {
		UUID dentist = UUID.randomUUID();
		when(service.summary(any(), any())).thenReturn(new ClinicalSummary(false, null, null, null, null, null, null, null, null, null));
		for (UUID patient : new UUID[] { UUID.randomUUID(), UUID.randomUUID() }) {
			mvc.perform(get(RECORD, patient).with(as("DENTIST", dentist))).andExpect(status().isOk());
			verify(service).summary(any(), eq(patient));
		}
	}

	@ParameterizedTest
	@ValueSource(strings = { "ADMIN", "ASSISTANT" })
	void otherRolesOpenNoRecord(String role) throws Exception {
		mvc.perform(get(RECORD, UUID.randomUUID()).with(as(role))).andExpect(status().isForbidden());
		mvc.perform(get(RECORD + "/anamnesis", UUID.randomUUID()).with(as(role))).andExpect(status().isForbidden());
		verifyNoInteractions(service);
	}
}
