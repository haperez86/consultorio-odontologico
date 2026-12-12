package com.sonrisa.patient;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import org.springframework.dao.DataAccessException;

import com.sonrisa.patient.application.CommunicationCheck;
import com.sonrisa.patient.application.PatientService;
import com.sonrisa.shared.web.ApiException;
import com.sonrisa.support.ApiClient;

class PrivacyIntegrationTest extends PatientTestSupport {

	@Autowired
	private PatientService patients;
	@Autowired
	private Environment env;

	private static String consent(String decision, Object... extra) {
		StringBuilder sb = new StringBuilder("{\"decision\":\"" + decision + "\",\"policyVersion\":\"v-prueba-1\","
				+ "\"channel\":\"IN_PERSON\",\"givenBy\":\"PATIENT\"");
		for (int i = 0; i < extra.length; i += 2) {
			sb.append(",\"").append(extra[i]).append("\":").append(extra[i + 1]);
		}
		return sb.append('}').toString();
	}

	private static String preference(String channel, String status) {
		return "{\"channel\":\"" + channel + "\",\"status\":\"" + status + "\",\"source\":\"IN_PERSON\"}";
	}

	// ---- authorization ----------------------------------------------------------------------------

	@Test
	void anonymousIs401AndNoPermissionIs403() throws Exception {
		String id = createPatient(assistant());
		String consents = "/api/patients/" + id + "/privacy-consents";
		String prefs = "/api/patients/" + id + "/communication-preferences";
		ApiClient anonymous = client().primeCsrf();
		anonymous.get(consents).andExpect(status().isUnauthorized());
		anonymous.post(consents, consent("ACCEPTED")).andExpect(status().isUnauthorized());
		anonymous.get(prefs).andExpect(status().isUnauthorized());
		anonymous.post(prefs, preference("WHATSAPP", "OPT_IN")).andExpect(status().isUnauthorized());
		ApiClient nobody = withoutPermissions();
		nobody.get(consents).andExpect(status().isForbidden());
		nobody.post(consents, consent("ACCEPTED")).andExpect(status().isForbidden());
		nobody.get(prefs).andExpect(status().isForbidden());
		nobody.post(prefs, preference("WHATSAPP", "OPT_IN")).andExpect(status().isForbidden());
	}

	@Test
	void dentistReadsButCannotRecordWhileAssistantAndAdminCan() throws Exception {
		String id = createPatient(assistant());
		String consents = "/api/patients/" + id + "/privacy-consents";
		String prefs = "/api/patients/" + id + "/communication-preferences";
		ApiClient dentist = dentist();
		dentist.get(consents).andExpect(status().isOk());
		dentist.get(prefs).andExpect(status().isOk());
		dentist.post(consents, consent("ACCEPTED")).andExpect(status().isForbidden());
		dentist.post(prefs, preference("EMAIL", "OPT_IN")).andExpect(status().isForbidden());
		assistant().post(consents, consent("ACCEPTED")).andExpect(status().isCreated());
		assistant().post(prefs, preference("EMAIL", "OPT_IN")).andExpect(status().isCreated());
		admin().post(consents, consent("ACCEPTED")).andExpect(status().isCreated());
		admin().post(prefs, preference("PHONE", "OPT_OUT")).andExpect(status().isCreated());
		assertThat(jdbc.sql("SELECT count(*) FROM privacy_consent WHERE patient_id = :id")
				.param("id", UUID.fromString(id)).query(Long.class).single()).isEqualTo(2);
	}

	// ---- consents ---------------------------------------------------------------------------------

	@Test
	void consentHistoryKeepsEveryRecordWithAuthorAndNoPersonalDataInAudit() throws Exception {
		String email = createUser("ASSISTANT");
		ApiClient assistant = loggedIn(email);
		String id = createPatient(assistant);
		String url = "/api/patients/" + id + "/privacy-consents";
		assistant.get(url).andExpect(status().isOk()).andExpect(jsonPath("$.current").doesNotExist())
				.andExpect(jsonPath("$.history", hasSize(0)));
		assistant.post(url, consent("ACCEPTED", "evidenceNote", "\"Nota de evidencia sintética\"",
				"grantedAt", "\"2026-01-02T10:00:00Z\"")).andExpect(status().isCreated())
				.andExpect(jsonPath("$.decision").value("ACCEPTED"))
				.andExpect(jsonPath("$.policyVersion").value("v-prueba-1"))
				.andExpect(jsonPath("$.recordedByName").value("Usuario de prueba"))
				.andExpect(jsonPath("$.grantedAt").value("2026-01-02T10:00:00Z"))
				.andExpect(jsonPath("$.recordedAt").exists());
		assistant.post(url, consent("REVOKED")).andExpect(status().isCreated());
		assistant.get(url).andExpect(jsonPath("$.history", hasSize(2)))
				.andExpect(jsonPath("$.current.decision").value("REVOKED"))
				.andExpect(jsonPath("$.history[0].decision").value("REVOKED"))
				.andExpect(jsonPath("$.history[1].decision").value("ACCEPTED"))
				.andExpect(jsonPath("$.history[1].evidenceNote").value("Nota de evidencia sintética"));
		assertThat(auditCount("PRIVACY_CONSENT_RECORDED", email)).isEqualTo(2);
		String details = jdbc.sql("SELECT string_agg(details::text, ' ') FROM audit_event "
				+ "WHERE event_type = 'PRIVACY_CONSENT_RECORDED' AND actor_email = :e").param("e", email)
				.query(String.class).single();
		assertThat(details).doesNotContain("Nota de evidencia", "v-prueba-1", "Paciente");
	}

	@Test
	void consentValidation() throws Exception {
		ApiClient assistant = assistant();
		String id = createPatient(assistant);
		String url = "/api/patients/" + id + "/privacy-consents";
		assistant.post(url, "{}").andExpect(status().isBadRequest());
		assistant.post(url, consent("MAYBE")).andExpect(status().isBadRequest());
		assistant.post(url, "{\"decision\":\"ACCEPTED\",\"channel\":\"IN_PERSON\",\"givenBy\":\"PATIENT\"}")
				.andExpect(status().isBadRequest());
		assistant.post(url, consent("ACCEPTED").replace("v-prueba-1", "x".repeat(51))).andExpect(status().isBadRequest());
		assistant.post(url, consent("ACCEPTED").replace("IN_PERSON", "SMOKE")).andExpect(status().isBadRequest());
		assistant.post(url, consent("ACCEPTED").replace("PATIENT", "STRANGER")).andExpect(status().isBadRequest());
		assistant.post(url, consent("ACCEPTED", "evidenceNote", "\"" + "x".repeat(301) + "\""))
				.andExpect(status().isBadRequest());
		assistant.post(url, consent("ACCEPTED", "grantedAt", "\"" + Instant.now().plusSeconds(3600) + "\""))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.detail").value("La fecha del consentimiento no puede ser futura."));
		assistant.post(url, consent("ACCEPTED", "representativeId", "\"" + randomId() + "\""))
				.andExpect(status().isBadRequest());
		assistant.get("/api/patients/" + randomId() + "/privacy-consents").andExpect(status().isNotFound());
		assistant.post("/api/patients/" + randomId() + "/privacy-consents", consent("ACCEPTED"))
				.andExpect(status().isNotFound());
		assertThat(jdbc.sql("SELECT count(*) FROM privacy_consent WHERE patient_id = :id")
				.param("id", UUID.fromString(id)).query(Long.class).single()).isZero();
	}

	@Test
	void consentByRepresentativeRequiresAnActiveRepresentativeOfThePatient() throws Exception {
		ApiClient assistant = assistant();
		String id = createPatient(assistant);
		String other = createPatient(assistant);
		String url = "/api/patients/" + id + "/privacy-consents";
		String rid = idOf(assistant.post("/api/patients/" + id + "/representatives", representative())
				.andExpect(status().isCreated()));
		String foreign = idOf(assistant.post("/api/patients/" + other + "/representatives", representative())
				.andExpect(status().isCreated()));
		String byRepresentative = consent("ACCEPTED").replace("PATIENT", "REPRESENTATIVE");

		assistant.post(url, byRepresentative).andExpect(status().isBadRequest());
		assistant.post(url, consent("ACCEPTED", "representativeId", "\"" + foreign + "\"").replace("PATIENT", "REPRESENTATIVE"))
				.andExpect(status().isBadRequest());
		assistant.post(url, byRepresentative.substring(0, byRepresentative.length() - 1)
				+ ",\"representativeId\":\"" + rid + "\"}").andExpect(status().isCreated())
				.andExpect(jsonPath("$.givenBy").value("REPRESENTATIVE"))
				.andExpect(jsonPath("$.representativeId").value(rid));
		assistant.post("/api/patients/" + id + "/representatives/" + rid + "/deactivate", null).andExpect(status().isOk());
		assistant.post(url, byRepresentative.substring(0, byRepresentative.length() - 1)
				+ ",\"representativeId\":\"" + rid + "\"}").andExpect(status().isBadRequest());
	}

	// ---- communication preferences ----------------------------------------------------------------

	@Test
	void preferencesKeepHistoryAndExposeTheLatestPerChannel() throws Exception {
		String email = createUser("ASSISTANT");
		ApiClient assistant = loggedIn(email);
		String id = createPatient(assistant);
		String url = "/api/patients/" + id + "/communication-preferences";
		assistant.get(url).andExpect(jsonPath("$.current.WHATSAPP").doesNotExist())
				.andExpect(jsonPath("$.current.PHONE").doesNotExist()).andExpect(jsonPath("$.history", hasSize(0)));
		assistant.post(url, preference("WHATSAPP", "OPT_IN")).andExpect(status().isCreated())
				.andExpect(jsonPath("$.channel").value("WHATSAPP")).andExpect(jsonPath("$.status").value("OPT_IN"))
				.andExpect(jsonPath("$.source").value("IN_PERSON"))
				.andExpect(jsonPath("$.recordedByName").value("Usuario de prueba"));
		assistant.post(url, preference("WHATSAPP", "OPT_OUT").replace("}", ",\"note\":\"Nota sintética\"}"))
				.andExpect(status().isCreated());
		assistant.post(url, preference("EMAIL", "OPT_IN")).andExpect(status().isCreated());
		assistant.get(url).andExpect(jsonPath("$.history", hasSize(3)))
				.andExpect(jsonPath("$.current.WHATSAPP.status").value("OPT_OUT"))
				.andExpect(jsonPath("$.current.WHATSAPP.note").value("Nota sintética"))
				.andExpect(jsonPath("$.current.EMAIL.status").value("OPT_IN"))
				.andExpect(jsonPath("$.current.PHONE").doesNotExist());
		assistant.post(url, "{}").andExpect(status().isBadRequest());
		assistant.post(url, preference("SMS", "OPT_IN")).andExpect(status().isBadRequest());
		assistant.post(url, preference("WHATSAPP", "MAYBE")).andExpect(status().isBadRequest());
		assistant.post(url, preference("WHATSAPP", "OPT_IN").replace("IN_PERSON", "PIGEON")).andExpect(status().isBadRequest());
		assistant.post(url, preference("WHATSAPP", "OPT_IN").replace("}", ",\"note\":\"" + "x".repeat(301) + "\"}"))
				.andExpect(status().isBadRequest());
		assistant.post("/api/patients/" + randomId() + "/communication-preferences", preference("EMAIL", "OPT_IN"))
				.andExpect(status().isNotFound());
		assistant.get("/api/patients/" + randomId() + "/communication-preferences").andExpect(status().isNotFound());
		assertThat(auditCount("COMMUNICATION_PREFERENCE_RECORDED", email)).isEqualTo(3);
		String details = jdbc.sql("SELECT string_agg(details::text, ' ') FROM audit_event "
				+ "WHERE event_type = 'COMMUNICATION_PREFERENCE_RECORDED' AND actor_email = :e").param("e", email)
				.query(String.class).single();
		assertThat(details).doesNotContain("Nota sintética");
	}

	// ---- immutability -----------------------------------------------------------------------------

	@Test
	void historyTablesRejectUpdateDeleteAndTruncate() throws Exception {
		ApiClient assistant = assistant();
		String id = createPatient(assistant);
		assistant.post("/api/patients/" + id + "/privacy-consents", consent("ACCEPTED")).andExpect(status().isCreated());
		assistant.post("/api/patients/" + id + "/communication-preferences", preference("EMAIL", "OPT_IN"))
				.andExpect(status().isCreated());
		for (String table : new String[] { "privacy_consent", "communication_preference" }) {
			assertThatThrownBy(() -> jdbc.sql("UPDATE " + table + " SET recorded_at = now()").update())
					.as(table + " update").isInstanceOf(DataAccessException.class);
			assertThatThrownBy(() -> jdbc.sql("DELETE FROM " + table).update()).as(table + " delete")
					.isInstanceOf(DataAccessException.class);
			assertThatThrownBy(() -> jdbc.sql("TRUNCATE " + table).update()).as(table + " truncate")
					.isInstanceOf(DataAccessException.class);
		}
		assertThat(jdbc.sql("SELECT count(*) FROM privacy_consent WHERE patient_id = :id")
				.param("id", UUID.fromString(id)).query(Long.class).single()).isEqualTo(1);
	}

	@Test
	void runtimeRoleHoldsOnlyTheMinimumGrantsWhenRolesAreSeparated() {
		String owner = env.getProperty("spring.flyway.user");
		String runtime = env.getProperty("spring.datasource.username");
		assumeTrue(owner != null && !owner.equals(runtime), "Roles are not separated");
		for (String table : new String[] { "privacy_consent", "communication_preference" }) {
			assertThat(hasPrivilege(table, "SELECT")).isTrue();
			assertThat(hasPrivilege(table, "INSERT")).isTrue();
			assertThat(hasPrivilege(table, "UPDATE")).isFalse();
			assertThat(hasPrivilege(table, "DELETE")).isFalse();
			assertThat(hasPrivilege(table, "TRUNCATE")).isFalse();
		}
		for (String table : new String[] { "patient", "patient_representative", "service" }) {
			assertThat(hasPrivilege(table, "INSERT")).isTrue();
			assertThat(hasPrivilege(table, "UPDATE")).isTrue();
			assertThat(hasPrivilege(table, "DELETE")).isFalse();
		}
		assertThat(hasPrivilege("identity_document_type", "SELECT")).isTrue();
		assertThat(hasPrivilege("identity_document_type", "INSERT")).isFalse();
	}

	private boolean hasPrivilege(String table, String privilege) {
		return jdbc.sql("SELECT has_table_privilege(current_user, :t, :p)").param("t", table).param("p", privilege)
				.query(Boolean.class).single();
	}

	// ---- communicationAllowed ---------------------------------------------------------------------

	private String patientWithPhone(ApiClient assistant) throws Exception {
		return createPatient(assistant);
	}

	@Test
	void communicationAllowedCoversEveryReason() throws Exception {
		ApiClient assistant = assistant();
		ApiClient admin = admin();
		String id = patientWithPhone(assistant);
		UUID uuid = UUID.fromString(id);
		String prefs = "/api/patients/" + id + "/communication-preferences";
		String consents = "/api/patients/" + id + "/privacy-consents";

		assertThat(patients.communicationAllowed(uuid, "WHATSAPP")).isEqualTo(CommunicationCheck.blocked("NO_OPT_IN"));
		assistant.post(prefs, preference("WHATSAPP", "OPT_IN")).andExpect(status().isCreated());
		assertThat(patients.communicationAllowed(uuid, "WHATSAPP")).isEqualTo(new CommunicationCheck(true, null));
		// Other channels are independent.
		assertThat(patients.communicationAllowed(uuid, "EMAIL").reason()).isEqualTo("NO_OPT_IN");
		// No consent registered at all does not block; an accepted one does not either.
		assistant.post(consents, consent("ACCEPTED")).andExpect(status().isCreated());
		assertThat(patients.communicationAllowed(uuid, "WHATSAPP").allowed()).isTrue();
		// Withdrawn or rejected consent blocks even with an opt-in; a later acceptance restores it.
		assistant.post(consents, consent("REVOKED")).andExpect(status().isCreated());
		assertThat(patients.communicationAllowed(uuid, "WHATSAPP")).isEqualTo(CommunicationCheck.blocked("CONSENT_WITHDRAWN"));
		assistant.post(consents, consent("REJECTED")).andExpect(status().isCreated());
		assertThat(patients.communicationAllowed(uuid, "WHATSAPP").reason()).isEqualTo("CONSENT_WITHDRAWN");
		assistant.post(consents, consent("ACCEPTED")).andExpect(status().isCreated());
		assertThat(patients.communicationAllowed(uuid, "WHATSAPP").allowed()).isTrue();
		// The latest preference wins.
		assistant.post(prefs, preference("WHATSAPP", "OPT_OUT")).andExpect(status().isCreated());
		assertThat(patients.communicationAllowed(uuid, "WHATSAPP").reason()).isEqualTo("NO_OPT_IN");
		assistant.post(prefs, preference("WHATSAPP", "OPT_IN")).andExpect(status().isCreated());
		assertThat(patients.communicationAllowed(uuid, "WHATSAPP").allowed()).isTrue();
		// Inactive patients are blocked first.
		admin.post("/api/patients/" + id + "/deactivate", "{\"reason\":\"Motivo de prueba\"}").andExpect(status().isOk());
		assertThat(patients.communicationAllowed(uuid, "WHATSAPP")).isEqualTo(CommunicationCheck.blocked("INACTIVE"));
	}

	@Test
	void communicationAllowedRequiresAPhoneForWhatsapp() throws Exception {
		ApiClient assistant = assistant();
		String id = createPatient(assistant, "phone", null, "email", "sin.telefono@example.test");
		UUID uuid = UUID.fromString(id);
		assistant.post("/api/patients/" + id + "/communication-preferences", preference("WHATSAPP", "OPT_IN"))
				.andExpect(status().isCreated());
		assertThat(patients.communicationAllowed(uuid, "WHATSAPP")).isEqualTo(CommunicationCheck.blocked("NO_PHONE"));
		assistant.post("/api/patients/" + id + "/communication-preferences", preference("EMAIL", "OPT_IN"))
				.andExpect(status().isCreated());
		assertThat(patients.communicationAllowed(uuid, "EMAIL").allowed()).isTrue();
	}

	@Test
	void communicationAllowedRejectsUnknownChannelOrPatient() {
		assertThatThrownBy(() -> patients.communicationAllowed(UUID.randomUUID(), "WHATSAPP"))
				.isInstanceOf(ApiException.class).hasMessage("El paciente no existe.");
		assertThatThrownBy(() -> patients.communicationAllowed(UUID.randomUUID(), "SMS"))
				.isInstanceOf(ApiException.class).hasMessage("El canal de comunicación no es válido.");
	}
}
