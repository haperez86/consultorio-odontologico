package com.sonrisa.documents.issuance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.awt.Color;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import com.sonrisa.documents.overlay.SignatureAreaTest;
import com.sonrisa.shared.config.SonrisaProperties;
import com.sonrisa.support.SyntheticFidelityConfig;

import tools.jackson.databind.JsonNode;

/** The signing security matrix run on the fidelity path (original format → filled PDF → signatures). Synthetic data only. */
class FidelitySecurityIntegrationTest extends DocumentTestSupport {

	@Autowired
	private SonrisaProperties properties;

	private record Fixture(Actor dentist, String id, JsonNode doc, String patientP, String dentistP) {
	}

	private Fixture fixture(String code) throws Exception {
		Actor dentist = actor("DENTIST");
		String template = approvedTemplate(dentist, SyntheticFidelityConfig.PREFIX + code, FidelityPdfIntegrationTest.FIELDS,
				FidelityPdfIntegrationTest.SIGNERS, "DIENTE");
		String id = createDocument(dentist, patient(LocalDate.now().minusYears(35)), template,
				participants(patientParticipant(), dentistParticipant(dentist.id())), 201).get("id").asString();
		JsonNode doc = JSON.readTree(dentist.client().post("/api/patient-documents/" + id + "/issue", "{}").andExpect(status().isOk())
				.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
		approve(dentist, id);
		return new Fixture(dentist, id, doc, participantId(doc, "PATIENT"), participantId(doc, "DENTIST"));
	}

	private ResultActions pub(String path, String body) throws Exception {
		return mvc.perform(MockMvcRequestBuilders.post("/api/public/signing/" + path).contentType(MediaType.APPLICATION_JSON).content(body));
	}

	private static String strokeB64() throws Exception {
		return Base64.getEncoder().encodeToString(SignatureAreaTest.stroke(Color.RED));
	}

	private JsonNode view(Fixture f) throws Exception {
		return JSON.readTree(f.dentist().client().get("/api/patient-documents/" + f.id()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
	}

	private void signDentist(Fixture f) throws Exception {
		f.dentist().client().post("/api/patient-documents/" + f.id() + "/participants/" + f.dentistP() + "/sign", signBody(false, null, "[]"))
				.andExpect(status().isOk());
	}

	private byte[] download(Fixture f, String file, int expected) throws Exception {
		String url = "/api/patient-documents/" + f.id() + "/pdf" + (file == null ? "" : "?file=" + file);
		if (expected != 200) {
			return f.dentist().client().get(url).andExpect(status().is(expected)).andReturn().getResponse().getContentAsByteArray();
		}
		MvcResult started = f.dentist().client().get(url).andExpect(request().asyncStarted()).andReturn();
		return mvc.perform(MockMvcRequestBuilders.asyncDispatch(started)).andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
	}

	@Test
	void remoteSigningWithLinkAndCodeProducesAFidelityPdfAndTheLinkDiesAfterUse() throws Exception {
		Fixture f = fixture("REM");
		JsonNode link = JSON.readTree(f.dentist().client().post("/api/patient-documents/" + f.id() + "/participants/" + f.patientP() + "/signing-link", "{}")
				.andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
		String token = link.get("token").asString();
		String otp = link.get("otp").asString();
		String wrong = otp.equals("000000") ? "111111" : "000000";

		// Wrong code: refused and counted; nothing is delivered or signed.
		pub("document", "{\"token\":\"" + token + "\",\"otp\":\"" + wrong + "\"}").andExpect(status().isForbidden());
		pub("sign", "{\"token\":\"" + token + "\",\"otp\":\"" + wrong + "\",\"signature\":{\"readComplete\":true}}").andExpect(status().isForbidden());
		// With the right code the patient reads the fully filled document, never the editable data.
		byte[] read = pub("document", "{\"token\":\"" + token + "\",\"otp\":\"" + otp + "\"}").andExpect(status().isOk()).andReturn().getResponse()
				.getContentAsByteArray();
		assertThat(FidelityPdfService.isFidelityPdf(read)).isTrue();
		String signature = "{\"readComplete\":true,\"acceptedStatements\":[\"READ_COMPLETE\",\"EXPRESS_ACCEPTANCE\"],\"strokePng\":\"" + strokeB64() + "\",\"decisions\":[]}";
		String body = "{\"token\":\"" + token + "\",\"otp\":\"" + otp + "\",\"signature\":" + signature + "}";
		pub("sign", body).andExpect(status().isOk()).andExpect(jsonPath("$.documentStatus").value("PARCIALMENTE_FIRMADO"));
		// Reusing the link, even with the right code, does nothing.
		pub("sign", body).andExpect(status().isGone());
		pub("document", "{\"token\":\"" + token + "\",\"otp\":\"" + otp + "\"}").andExpect(status().isGone());
		signDentist(f);
		assertThat(view(f).get("status").asString()).isEqualTo("FIRMADO");
		assertThat(FidelityPdfService.isFidelityPdf(download(f, null, 200))).isTrue();
		assertThat(jdbc.sql("SELECT count(*) FROM signature_evidence WHERE document_id = CAST(:d AS uuid)").param("d", f.id()).query(Long.class).single()).isEqualTo(2L);

		// Audit and events keep identifiers only: no token, no code, no stroke.
		assertThat(jdbc.sql("SELECT count(*) FROM audit_event WHERE details::text LIKE :t OR details::text LIKE :o").param("t", "%" + token + "%")
				.param("o", "%\"" + otp + "\"%").query(Long.class).single()).isZero();
		assertThat(jdbc.sql("SELECT count(*) FROM audit_event WHERE details::text LIKE '%iVBOR%' OR details::text LIKE '%Paciente Sintetico%'")
				.query(Long.class).single()).isZero();
	}

	@Test
	void aParticipantSignsOnceAndOnlyTheRightPeopleSign() throws Exception {
		Fixture f = fixture("ONCE");
		Actor other = actor("DENTIST");
		Actor reception = actor("ASSISTANT");
		String url = "/api/patient-documents/" + f.id() + "/participants/";
		f.dentist().client().post(url + f.patientP() + "/sign", signBody(true, strokeB64(), "[]")).andExpect(status().isOk());
		f.dentist().client().post(url + f.patientP() + "/sign", signBody(true, strokeB64(), "[]")).andExpect(status().isConflict());
		other.client().post(url + f.dentistP() + "/sign", signBody(false, null, "[]")).andExpect(status().isForbidden());   // someone else's identity
		reception.client().post(url + f.dentistP() + "/sign", signBody(false, null, "[]")).andExpect(status().isForbidden());  // no permission to sign
		assertThat(jdbc.sql("SELECT count(*) FROM signature_evidence WHERE document_id = CAST(:d AS uuid)").param("d", f.id()).query(Long.class).single()).isEqualTo(1L);
		signDentist(f);
		assertThat(view(f).get("status").asString()).isEqualTo("FIRMADO");
	}

	@Test
	void aRequiredRejectionEndsTheDocumentWithoutAFinalPdfAndAnnulmentKeepsTheSignedOne() throws Exception {
		Fixture rejected = fixture("REJ");
		rejected.dentist().client().post("/api/patient-documents/" + rejected.id() + "/participants/" + rejected.patientP() + "/reject",
				"{\"reason\":\"No desea firmar\"}").andExpect(status().isOk());
		assertThat(view(rejected).get("status").asString()).isEqualTo("RECHAZADO");
		assertThat(view(rejected).get("finalPdfSha256").isNull()).isTrue();

		Fixture signed = fixture("ANN");
		signed.dentist().client().post("/api/patient-documents/" + signed.id() + "/participants/" + signed.patientP() + "/sign", signBody(true, strokeB64(), "[]"))
				.andExpect(status().isOk());
		signDentist(signed);
		String finalSha = view(signed).get("finalPdfSha256").asString();
		signed.dentist().client().post("/api/patient-documents/" + signed.id() + "/annul", "{\"reason\":\"Documento emitido por error sintetico\"}")
				.andExpect(status().isOk()).andExpect(jsonPath("$.status").value("ANULADO"));
		assertThat(view(signed).get("finalPdfSha256").asString()).isEqualTo(finalSha);
	}

	@Test
	void concurrentSigningOfTheSameParticipantProducesExactlyOneSignature() throws Exception {
		Fixture f = fixture("RACE");
		int threads = 4;
		ExecutorService pool = Executors.newFixedThreadPool(threads);
		CountDownLatch ready = new CountDownLatch(threads);
		CountDownLatch go = new CountDownLatch(1);
		try {
			List<Future<Integer>> results = new ArrayList<>();
			for (int i = 0; i < threads; i++) {
				results.add(pool.submit(() -> {
					ready.countDown();
					go.await();
					return f.dentist().client().post("/api/patient-documents/" + f.id() + "/participants/" + f.patientP() + "/sign",
							signBody(true, strokeB64(), "[]")).andReturn().getResponse().getStatus();
				}));
			}
			ready.await();
			go.countDown();
			int ok = 0;
			for (Future<Integer> r : results) {
				int code = r.get();
				if (code == 200) {
					ok++;
				}
				else {
					assertThat(code).as("losers get a clean 4xx").isBetween(400, 499);
				}
			}
			assertThat(ok).isEqualTo(1);
		}
		finally {
			pool.shutdownNow();
		}
		assertThat(jdbc.sql("SELECT count(*) FROM signature_evidence WHERE document_id = CAST(:d AS uuid)").param("d", f.id()).query(Long.class).single()).isEqualTo(1L);
	}

	@Test
	void anAlteredFinalPdfIsNeverDeliveredAndVerificationFailsUntilTheRightBytesAreBack() throws Exception {
		Fixture f = fixture("TAMPER");
		f.dentist().client().post("/api/patient-documents/" + f.id() + "/participants/" + f.patientP() + "/sign", signBody(true, strokeB64(), "[]"))
				.andExpect(status().isOk());
		signDentist(f);
		String finalSha = view(f).get("finalPdfSha256").asString();
		UUID key = jdbc.sql("SELECT s.storage_key FROM patient_document d JOIN stored_file s ON s.id = d.final_pdf_file_id WHERE d.id = CAST(:i AS uuid)")
				.param("i", f.id()).query(UUID.class).single();
		Path file = Path.of(properties.storage().root()).toAbsolutePath().normalize().resolve(key.toString().substring(0, 2)).resolve(key.toString());
		byte[] original = Files.readAllBytes(file);
		assertThat(FidelityPdfService.isFidelityPdf(original)).isTrue();

		byte[] tampered = original.clone();
		tampered[tampered.length / 2] ^= 0x01;
		Files.write(file, tampered, StandardOpenOption.TRUNCATE_EXISTING);
		assertThat(new String(download(f, null, 500), StandardCharsets.UTF_8)).doesNotContain("%PDF");
		JsonNode bad = JSON.readTree(f.dentist().client().post("/api/patient-documents/" + f.id() + "/verify", "{}").andExpect(status().isOk())
				.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
		assertThat(bad.get("valid").asBoolean()).isFalse();
		assertThat(bad.get("problems").toString()).contains("FINAL_PDF_BYTES_ALTERED_OR_MISSING");
		assertThat(bad.get("issuedPdf").get("valid").asBoolean()).as("only the damaged file is blamed").isTrue();

		Files.write(file, original);
		JsonNode good = JSON.readTree(f.dentist().client().post("/api/patient-documents/" + f.id() + "/verify", "{}").andReturn().getResponse()
				.getContentAsString(StandardCharsets.UTF_8));
		assertThat(good.get("valid").asBoolean()).isTrue();
		assertThat(good.toString()).contains(finalSha);
	}
}
