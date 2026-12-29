package com.sonrisa.documents.issuance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import tools.jackson.databind.JsonNode;

/** Remote signing by one-time link and OTP (delivery SIMULATED) and the session-control table. Synthetic data only. */
class RemoteSigningIntegrationTest extends DocumentTestSupport {

	private ResultActions pub(String path, String body) throws Exception {
		// No session and no CSRF token: the endpoint authenticates by token and OTP only.
		return mvc.perform(MockMvcRequestBuilders.post("/api/public/signing/" + path).contentType(MediaType.APPLICATION_JSON).content(body));
	}

	private record Link(String token, String otp) {
		String auth() {
			return "{\"token\":\"" + token + "\",\"otp\":\"" + otp + "\"}";
		}

		String authWith(String code) {
			return "{\"token\":\"" + token + "\",\"otp\":\"" + code + "\"}";
		}

		String signWith(String inner) {
			return "{\"token\":\"" + token + "\",\"otp\":\"" + otp + "\",\"signature\":" + inner + "}";
		}
	}

	private record Fixture(Actor dentist, JsonNode doc, String id, String participant) {
	}

	private Fixture fixture(String code) throws Exception {
		Actor dentist = actor("DENTIST");
		String template = approvedTemplate(dentist, code, FIELDS_BASIC, SIGNERS_PATIENT_ONLY, "DIENTE");
		JsonNode doc = issued(dentist, patient(LocalDate.now().minusYears(35)), template, participants(patientParticipant()));
		return new Fixture(dentist, doc, doc.get("id").asString(), participantId(doc, "PATIENT"));
	}

	private Link link(Fixture f) throws Exception {
		String response = f.dentist().client().post("/api/patient-documents/" + f.id() + "/participants/" + f.participant() + "/signing-link", "{}")
				.andExpect(status().isCreated()).andExpect(jsonPath("$.delivery").value("SIMULATED")).andReturn().getResponse()
				.getContentAsString(StandardCharsets.UTF_8);
		JsonNode n = JSON.readTree(response);
		return new Link(n.get("token").asString(), n.get("otp").asString());
	}

	@Test
	void aLinkWithItsCodeLetsSomeoneWithoutAccountReadAndSignExactlyOnce() throws Exception {
		Fixture f = fixture("REM_OK");
		Link link = link(f);
		assertThat(statusOf(f.id())).isEqualTo("ENVIADO");
		// Only hashes are stored; the secrets never reach the database or the audit trail.
		assertThat(jdbc.sql("SELECT count(*) FROM signing_link WHERE token_hash = :t OR otp_hash = :o").param("t", link.token()).param("o", link.otp())
				.query(Long.class).single()).isZero();
		assertThat(jdbc.sql("SELECT count(*) FROM audit_event WHERE details::text LIKE :p").param("p", "%" + link.token() + "%").query(Long.class).single()).isZero();

		pub("open", "{\"token\":\"" + link.token() + "\"}").andExpect(status().isOk()).andExpect(jsonPath("$.role").value("PATIENT"))
				.andExpect(jsonPath("$.decisions[0].key").value("authorize_photos")).andExpect(jsonPath("$.decisions[0].label").value("Fotografias"));
		// The document is only delivered with the code, and viewing it is recorded.
		byte[] pdf = pub("document", link.auth()).andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
		assertThat(new String(pdf, 0, 4, StandardCharsets.US_ASCII)).isEqualTo("%PDF");
		assertThat(statusOf(f.id())).isEqualTo("VISTO");

		String sig = signBodyInner(stroke());
		pub("sign", link.signWith(sig)).andExpect(status().isOk()).andExpect(jsonPath("$.documentStatus").value("FIRMADO"));
		assertThat(jdbc.sql("SELECT method || ':' || identity_verification FROM signature_evidence WHERE participant_id = CAST(:p AS uuid)").param("p", f.participant())
				.query(String.class).single()).isEqualTo("REMOTE:OTP_REGISTERED_CONTACT");
		assertThat(jdbc.sql("SELECT status FROM signing_link WHERE participant_id = CAST(:p AS uuid)").param("p", f.participant()).query(String.class).single())
				.isEqualTo("USED");

		// Reusing the link, with the right code, tells nothing and does nothing.
		pub("sign", link.signWith(sig)).andExpect(status().isGone());
		pub("document", link.auth()).andExpect(status().isGone());
		pub("open", "{\"token\":\"" + link.token() + "\"}").andExpect(status().isGone());
		assertThat(jdbc.sql("SELECT count(*) FROM signature_evidence WHERE document_id = CAST(:d AS uuid)").param("d", f.id()).query(Long.class).single()).isEqualTo(1L);
		assertThat(jdbc.sql("SELECT count(*) FROM document_event WHERE document_id = CAST(:d AS uuid) AND event_type IN ('SENT','VIEWED','SIGNED')").param("d", f.id())
				.query(Long.class).single()).isEqualTo(3L);
	}

	private static String signBodyInner(String stroke) {
		return "{\"readComplete\":true,\"acceptedStatements\":[\"READ_COMPLETE\",\"EXPRESS_ACCEPTANCE\"],\"strokePng\":\"" + stroke + "\",\"decisions\":" + AUTHORIZE_PHOTOS + "}";
	}

	@Test
	void aRemoteSignatureWithoutADrawingIsRefusedAndTheLinkStaysUsable() throws Exception {
		Fixture f = fixture("REM_NOSTROKE");
		Link link = link(f);
		for (String empty : new String[] { "", blankStroke() }) {
			pub("sign", link.signWith(signBodyInner(empty))).andExpect(status().isUnprocessableContent())
					.andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("Dibuje la firma")));
		}
		assertThat(jdbc.sql("SELECT count(*) FROM signature_evidence WHERE document_id = CAST(:d AS uuid)").param("d", f.id()).query(Long.class).single()).isZero();
		pub("sign", link.signWith(signBodyInner(stroke()))).andExpect(status().isOk());
	}

	@Test
	void wrongCodesAreCountedAndTheLinkDiesAfterTheLimit() throws Exception {
		Fixture f = fixture("REM_OTP");
		Link link = link(f);
		int max = 5;
		for (int i = 1; i < max - 1; i++) {
			String wrong = link.otp().equals("000000") ? "111111" : "000000";
			pub("document", link.authWith(wrong)).andExpect(status().isForbidden())
					.andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("Intentos restantes: " + (max - i))));
		}
		assertThat(jdbc.sql("SELECT otp_attempts FROM signing_link WHERE participant_id = CAST(:p AS uuid)").param("p", f.participant()).query(Integer.class).single())
				.isEqualTo(max - 2);
		// A wrong code never signs, and a missing one is refused the same way.
		pub("sign", "{\"token\":\"" + link.token() + "\",\"otp\":\"" + (link.otp().equals("222222") ? "333333" : "222222") + "\",\"signature\":" + signBodyInner(stroke()) + "}")
				.andExpect(status().isForbidden());
		pub("document", "{\"token\":\"" + link.token() + "\"}").andExpect(status().is4xxClientError());

		// The attempt that reaches the limit revokes the link: from now on not even the right code works.
		String wrong = link.otp().equals("000000") ? "111111" : "000000";
		pub("document", link.authWith(wrong)).andExpect(status().is4xxClientError());
		pub("document", link.auth()).andExpect(status().isGone());
		assertThat(jdbc.sql("SELECT status FROM signing_link WHERE participant_id = CAST(:p AS uuid)").param("p", f.participant()).query(String.class).single())
				.isEqualTo("REVOKED");
		assertThat(jdbc.sql("SELECT count(*) FROM signature_evidence WHERE document_id = CAST(:d AS uuid)").param("d", f.id()).query(Long.class).single()).isZero();
		assertThat(jdbc.sql("SELECT count(*) FROM document_event WHERE document_id = CAST(:d AS uuid) AND event_type = 'LINK_REJECTED'").param("d", f.id())
				.query(Long.class).single()).isGreaterThanOrEqualTo(5L);

		// Staff can issue a fresh link; it replaces whatever was there.
		Link fresh = link(f);
		pub("sign", fresh.signWith(signBodyInner(stroke()))).andExpect(status().isOk());
	}

	@Test
	void unknownAndMalformedLinksAreIndistinguishable() throws Exception {
		Fixture f = fixture("REM_UNK");
		link(f);
		pub("open", "{\"token\":\"" + "A".repeat(43) + "\"}").andExpect(status().isNotFound());
		pub("open", "{\"token\":\"corto\"}").andExpect(status().isNotFound());
		pub("open", "{}").andExpect(status().isNotFound());
		pub("sign", "{\"token\":\"" + "A".repeat(43) + "\",\"otp\":\"123456\",\"signature\":" + signBodyInner(stroke()) + "}").andExpect(status().isNotFound());
	}

	@Test
	void annulmentAndStaffRevocationInvalidateOpenLinksAndRejectionIsRecorded() throws Exception {
		Fixture f = fixture("REM_REV");
		Link first = link(f);
		Link second = link(f);   // a new link replaces the previous one
		pub("document", first.auth()).andExpect(status().isGone());
		pub("document", second.auth()).andExpect(status().isOk());
		f.dentist().client().send(MockMvcRequestBuilders.delete("/api/patient-documents/" + f.id() + "/participants/" + f.participant() + "/signing-link")).andExpect(status().isNoContent());
		pub("document", second.auth()).andExpect(status().isGone());

		Link third = link(f);
		f.dentist().client().post("/api/patient-documents/" + f.id() + "/annul", "{\"reason\":\"Se emitio por error sintetico\"}").andExpect(status().isOk());
		pub("sign", third.signWith(signBodyInner(stroke()))).andExpect(status().isGone());
		f.dentist().client().post("/api/patient-documents/" + f.id() + "/participants/" + f.participant() + "/signing-link", "{}").andExpect(status().isConflict());

		Fixture g = fixture("REM_REJ");
		Link l = link(g);
		pub("reject", "{\"token\":\"" + l.token() + "\",\"otp\":\"" + l.otp() + "\",\"reason\":\"No estoy de acuerdo\"}")
				.andExpect(status().isOk()).andExpect(jsonPath("$.documentStatus").value("RECHAZADO"));
		pub("sign", l.signWith(signBodyInner(stroke()))).andExpect(status().isGone());
		assertThat(statusOf(g.id())).isEqualTo("RECHAZADO");
	}

	@Test
	void professionalsDoNotSignWithLinksAndTheEchoOnlyShowsSecretsOnceToStaff() throws Exception {
		Actor dentist = actor("DENTIST");
		String template = approvedTemplate(dentist, "REM_PRO", FIELDS_BASIC, SIGNERS_PATIENT_DENTIST, "DIENTE");
		JsonNode doc = issued(dentist, patient(LocalDate.now().minusYears(35)), template, participants(patientParticipant(), dentistParticipant(dentist.id())));
		dentist.client().post("/api/patient-documents/" + doc.get("id").asString() + "/participants/" + participantId(doc, "DENTIST") + "/signing-link", "{}")
				.andExpect(status().isUnprocessableEntity());
		// Reading the document afterwards never exposes the link secrets.
		String view = dentist.client().get("/api/patient-documents/" + doc.get("id").asString()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
		assertThat(view).doesNotContain("tokenHash").doesNotContain("otpHash").doesNotContain("\"otp\"");
	}

	@Test
	void sessionControlRowsAreAppendOnlyAndFollowTheTemplateTarget() throws Exception {
		Actor dentist = actor("DENTIST");
		UUID patient = patient(LocalDate.now().minusYears(35));
		String tooth = approvedTemplate(dentist, "SES_TOOTH", FIELDS_BASIC, SIGNERS_PATIENT_ONLY, "DIENTE");
		String wire = approvedTemplate(dentist, "SES_WIRE", FIELDS_BASIC, SIGNERS_PATIENT_ONLY, "ALAMBRE");

		JsonNode toothDoc = issued(dentist, patient, tooth, participants(patientParticipant()));
		String tid = toothDoc.get("id").asString();
		String today = LocalDate.now().toString();
		// Not before the document is signed.
		dentist.client().post("/api/patient-documents/" + tid + "/session-controls", "{\"sessionDate\":\"" + today + "\",\"procedureText\":\"Control\",\"toothCode\":11}")
				.andExpect(status().isConflict());
		dentist.client().post("/api/patient-documents/" + tid + "/participants/" + participantId(toothDoc, "PATIENT") + "/sign", signBody(true, stroke(), AUTHORIZE_PHOTOS))
				.andExpect(status().isOk());

		String base = "/api/patient-documents/" + tid + "/session-controls";
		dentist.client().post(base, "{\"sessionDate\":\"" + today + "\",\"procedureText\":\"Control\"}").andExpect(status().isUnprocessableEntity());
		dentist.client().post(base, "{\"sessionDate\":\"" + today + "\",\"procedureText\":\"Control\",\"wireText\":\".014\"}").andExpect(status().isUnprocessableEntity());
		dentist.client().post(base, "{\"sessionDate\":\"" + today + "\",\"procedureText\":\"Control\",\"toothCode\":11}").andExpect(status().isCreated());
		UUID entry = jdbc.sql("SELECT id FROM session_control_entry WHERE document_id = CAST(:d AS uuid)").param("d", tid).query(UUID.class).single();
		// A correction needs a reason and is a new row; the original row stays untouched.
		dentist.client().post(base, "{\"sessionDate\":\"" + today + "\",\"procedureText\":\"Control\",\"toothCode\":12,\"correctsId\":\"" + entry + "\"}")
				.andExpect(status().isUnprocessableEntity());
		dentist.client().post(base, "{\"sessionDate\":\"" + today + "\",\"procedureText\":\"Control\",\"toothCode\":12,\"correctsId\":\"" + entry
				+ "\",\"correctionReason\":\"Diente mal registrado\"}").andExpect(status().isCreated());
		assertThat(jdbc.sql("SELECT count(*) FROM session_control_entry WHERE document_id = CAST(:d AS uuid)").param("d", tid).query(Long.class).single()).isEqualTo(2L);
		org.assertj.core.api.Assertions.assertThatThrownBy(() -> jdbc.sql("UPDATE session_control_entry SET procedure_text = 'x' WHERE id = :id").param("id", entry).update())
				.hasMessageContaining("append");
		org.assertj.core.api.Assertions.assertThatThrownBy(() -> jdbc.sql("DELETE FROM session_control_entry WHERE id = :id").param("id", entry).update())
				.isInstanceOf(org.springframework.dao.DataAccessException.class);

		JsonNode wireDoc = issued(dentist, patient, wire, participants(patientParticipant()));
		String wid = wireDoc.get("id").asString();
		dentist.client().post("/api/patient-documents/" + wid + "/participants/" + participantId(wireDoc, "PATIENT") + "/sign", signBody(true, stroke(), AUTHORIZE_PHOTOS))
				.andExpect(status().isOk());
		dentist.client().post("/api/patient-documents/" + wid + "/session-controls", "{\"sessionDate\":\"" + today + "\",\"procedureText\":\"Control\",\"toothCode\":11}")
				.andExpect(status().isUnprocessableEntity());
		dentist.client().post("/api/patient-documents/" + wid + "/session-controls", "{\"sessionDate\":\"" + today + "\",\"procedureText\":\"Control\",\"wireText\":\".014 NiTi\"}")
				.andExpect(status().isCreated());
	}
}
