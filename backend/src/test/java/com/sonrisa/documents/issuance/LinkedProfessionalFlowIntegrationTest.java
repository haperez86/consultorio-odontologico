package com.sonrisa.documents.issuance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import com.sonrisa.documents.professional.ProfessionalSnapshots;
import com.sonrisa.documents.professional.VerifiedProfessional;
import com.sonrisa.shared.web.ApiException;

import tools.jackson.databind.JsonNode;

/**
 * Issuing and signing with the REAL professional resolver (V16): the responsible professional comes from the current
 * link, is re-validated at issuing and at signing, is copied immutably into the document, and a failure to record it
 * leaves nothing issued. Synthetic data only.
 */
@TestPropertySource(properties = "sonrisa.test.real-professionals=true")
class LinkedProfessionalFlowIntegrationTest extends DocumentTestSupport {

	private static final String FIELDS = ProfessionalProfileIntegrationTest.FIELDS_WITH_PROFESSIONAL;

	@MockitoSpyBean
	ProfessionalSnapshots snapshots;

	private record Provisioned(Actor dentist, UUID professionalId, UUID linkId, String license, String name) {
	}

	private Actor admin;

	private Actor admin() throws Exception {
		if (admin == null) {
			admin = actor("ADMIN");
		}
		return admin;
	}

	/** A DENTIST account with an active, complete profile linked by an ADMIN through the real endpoints. */
	private Provisioned provision() throws Exception {
		Actor dentist = actor("DENTIST");
		String license = "RP-" + UUID.randomUUID().toString().substring(0, 8);
		String name = "Dra. Sintetica " + license;
		String created = admin().client().post("/api/clinic/professionals",
				"{\"fullName\":\"" + name + "\",\"title\":\"Dra.\",\"specialty\":\"Endodoncia\",\"licenseNumber\":\"" + license + "\"}")
				.andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
		UUID professional = UUID.fromString(JSON.readTree(created).get("id").asString());
		UUID link = link(dentist, professional);
		return new Provisioned(dentist, professional, link, license, name);
	}

	private UUID link(Actor dentist, UUID professional) throws Exception {
		String response = admin().client().post("/api/clinic/professional-links",
				"{\"userId\":\"" + dentist.id() + "\",\"professionalId\":\"" + professional + "\"}").andExpect(status().isCreated())
				.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
		return UUID.fromString(JSON.readTree(response).get("id").asString());
	}

	private void unlink(UUID link) throws Exception {
		admin().client().post("/api/clinic/professional-links/" + link + "/unlink", "{\"reason\":\"Cambio de prueba\"}").andExpect(status().isOk());
	}

	private String template() throws Exception {
		return approvedTemplate(actor("DENTIST"), "LNK_" + UUID.randomUUID().toString().substring(0, 8).toUpperCase(), FIELDS, SIGNERS_PATIENT_DENTIST, "DIENTE");
	}

	private String draft(Provisioned p, String template) throws Exception {
		JsonNode doc = createDocument(p.dentist(), patient(LocalDate.now().minusYears(30)), template,
				participants(patientParticipant(), dentistParticipant(p.dentist().id())), 201);
		String id = doc.get("id").asString();
		p.dentist().client().put("/api/patient-documents/" + id + "/fields", "{\"values\":{\"tooth\":\"16\"}}").andExpect(status().isOk());
		return id;
	}

	private ResultView issue(Provisioned p, String id, int expected) throws Exception {
		var result = p.dentist().client().post("/api/patient-documents/" + id + "/issue", "{}").andExpect(status().is(expected)).andReturn();
		return new ResultView(result.getResponse().getStatus(), result.getResponse().getContentAsString(StandardCharsets.UTF_8));
	}

	private record ResultView(int status, String body) {
		String detail() {
			return JSON.readTree(body).path("detail").asString("");
		}
	}

	private void sign(Actor who, String documentId, String participantId, String body, int expected) throws Exception {
		who.client().post("/api/patient-documents/" + documentId + "/participants/" + participantId + "/sign", body).andExpect(status().is(expected));
	}

	private long snapshots(String id) {
		return jdbc.sql("SELECT count(*) FROM document_professional_snapshot WHERE document_id = CAST(:d AS uuid)").param("d", id).query(Long.class).single();
	}

	private void assertStillADraft(String id) {
		assertThat(statusOf(id)).isEqualTo("BORRADOR");
		assertThat(jdbc.sql("SELECT issued_by IS NULL AND issued_at IS NULL AND unsigned_pdf_file_id IS NULL AND unsigned_pdf_sha256 IS NULL FROM patient_document WHERE id = CAST(:d AS uuid)")
				.param("d", id).query(Boolean.class).single()).isTrue();
		assertThat(snapshots(id)).isZero();
		assertThat(jdbc.sql("SELECT count(*) FROM document_event WHERE document_id = CAST(:d AS uuid) AND event_type = 'ISSUED'").param("d", id)
				.query(Long.class).single()).isZero();
		assertThat(jdbc.sql("SELECT count(*) FROM audit_event WHERE event_type = 'DOCUMENT_ISSUED' AND details->>'documentId' = :d").param("d", id)
				.query(Long.class).single()).isZero();
		assertThat(jdbc.sql("SELECT count(*) FROM stored_file WHERE original_name = :n").param("n", "documento-" + id + ".pdf").query(Long.class).single())
				.as("the PDF stored for the failed issuing is rolled back with it").isZero();
	}

	// ---- the happy path ---------------------------------------------------------------------------------------------

	@Test
	void withoutALinkNothingStartsAndOnceLinkedTheDocumentIsIssuedAndSignedWithAnImmutableSnapshot() throws Exception {
		Actor dentist = actor("DENTIST");
		String template = template();
		UUID patient = patient(LocalDate.now().minusYears(30));
		String parts = participants(patientParticipant(), dentistParticipant(dentist.id()));
		JsonNode problem = createDocument(dentist, patient, template, parts, 422);
		assertThat(problem.get("detail").asString()).contains("asociar");
		dentist.client().get("/api/patient-documents/professional-status").andExpect(status().isOk())
				.andExpect(jsonPath("$.verified").value(false)).andExpect(jsonPath("$.status").value("NOT_LINKED"));

		Provisioned p = provisionFor(dentist);
		dentist.client().get("/api/patient-documents/professional-status").andExpect(status().isOk()).andExpect(jsonPath("$.verified").value(true));
		JsonNode draft = createDocument(dentist, patient, template, parts, 201);
		String id = draft.get("id").asString();
		assertThat(draft.get("fieldValues").get("dentist_name").asString()).isEqualTo(p.name());
		assertThat(draft.get("fieldValues").get("dentist_license").asString()).isEqualTo(p.license());
		dentist.client().put("/api/patient-documents/" + id + "/fields", "{\"values\":{\"tooth\":\"16\"}}").andExpect(status().isOk());
		String issued = dentist.client().post("/api/patient-documents/" + id + "/issue", "{}").andExpect(status().isOk()).andReturn().getResponse()
				.getContentAsString(StandardCharsets.UTF_8);
		approve(dentist, id);

		var snap = jdbc.sql("SELECT user_id, professional_id, link_id, full_name, title, specialty, license_number FROM document_professional_snapshot WHERE document_id = CAST(:d AS uuid)")
				.param("d", id).query((rs, n) -> new Object[] { rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getObject(3, UUID.class),
						rs.getString(4), rs.getString(5), rs.getString(6), rs.getString(7) }).single();
		assertThat(snap[0]).isEqualTo(dentist.id());
		assertThat(snap[1]).isEqualTo(p.professionalId());
		assertThat(snap[2]).isEqualTo(p.linkId());
		assertThat(snap[3]).isEqualTo(p.name());
		assertThat(snap[4]).isEqualTo("Dra.");
		assertThat(snap[5]).isEqualTo("Endodoncia");
		assertThat(snap[6]).isEqualTo(p.license());
		assertThat(jdbc.sql("""
				SELECT snapshot_sha256 = professional_snapshot_hash(document_id, professional_id, user_id, full_name, title, specialty, license_number)
				  FROM document_professional_snapshot WHERE document_id = CAST(:d AS uuid)""").param("d", id).query(Boolean.class).single()).isTrue();

		JsonNode view = JSON.readTree(issued);
		sign(dentist, id, participantId(view, "PATIENT"), signBody(true, stroke(), "[]"), 200);
		sign(dentist, id, participantId(view, "DENTIST"), signBody(false, stroke(), "[]"), 200);
		assertThat(statusOf(id)).isEqualTo("FIRMADO");

		// the profile changes and the link is closed afterwards: the signed document keeps its own copy
		jdbc.sql("UPDATE clinic_professional SET full_name = 'Nombre Posterior', license_number = 'RP-POSTERIOR' WHERE id = :p").param("p", p.professionalId()).update();
		unlink(p.linkId());
		assertThat(jdbc.sql("SELECT license_number FROM document_professional_snapshot WHERE document_id = CAST(:d AS uuid)").param("d", id)
				.query(String.class).single()).isEqualTo(p.license());
	}

	private Provisioned provisionFor(Actor dentist) throws Exception {
		String license = "RP-" + UUID.randomUUID().toString().substring(0, 8);
		String name = "Dra. Sintetica " + license;
		String created = admin().client().post("/api/clinic/professionals",
				"{\"fullName\":\"" + name + "\",\"title\":\"Dra.\",\"specialty\":\"Endodoncia\",\"licenseNumber\":\"" + license + "\"}")
				.andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
		UUID professional = UUID.fromString(JSON.readTree(created).get("id").asString());
		return new Provisioned(dentist, professional, link(dentist, professional), license, name);
	}

	// ---- B: re-validation at issuing ----------------------------------------------------------------------------------

	private record Scenario(String name, ThrowingRunnable mutate, ThrowingRunnable restore, String message) {
	}

	@FunctionalInterface
	private interface ThrowingRunnable {
		void run() throws Exception;
	}

	@Test
	void everyConditionIsRevalidatedWhenIssuingAndAFailureLeavesTheDraftUntouched() throws Exception {
		String template = template();
		List<Scenario> scenarios = new ArrayList<>();
		Provisioned unlinked = provision();
		Provisioned inactive = provision();
		Provisioned incomplete = provision();
		Provisioned disabled = provision();
		Provisioned noRole = provision();
		String[] ids = new String[5];
		Provisioned[] all = { unlinked, inactive, incomplete, disabled, noRole };
		for (int i = 0; i < all.length; i++) {
			ids[i] = draft(all[i], template);
		}
		scenarios.add(new Scenario("link closed", () -> unlink(unlinked.linkId()), () -> link(unlinked.dentist(), unlinked.professionalId()), "asociar"));
		scenarios.add(new Scenario("profile inactive",
				() -> jdbc.sql("UPDATE clinic_professional SET active = false WHERE id = :p").param("p", inactive.professionalId()).update(),
				() -> jdbc.sql("UPDATE clinic_professional SET active = true WHERE id = :p").param("p", inactive.professionalId()).update(), "inactivo"));
		scenarios.add(new Scenario("profile without registration",
				() -> jdbc.sql("UPDATE clinic_professional SET license_number = NULL WHERE id = :p").param("p", incomplete.professionalId()).update(),
				() -> jdbc.sql("UPDATE clinic_professional SET license_number = :l WHERE id = :p").param("l", incomplete.license()).param("p", incomplete.professionalId()).update(),
				"incompleto"));
		scenarios.add(new Scenario("account disabled",
				() -> jdbc.sql("UPDATE app_user SET enabled = false WHERE id = :u").param("u", disabled.dentist().id()).update(),
				() -> jdbc.sql("UPDATE app_user SET enabled = true WHERE id = :u").param("u", disabled.dentist().id()).update(), "no está habilitada como odontólogo"));
		scenarios.add(new Scenario("DENTIST role removed",
				() -> jdbc.sql("DELETE FROM app_user_role WHERE user_id = :u AND role_code = 'DENTIST'").param("u", noRole.dentist().id()).update(),
				() -> jdbc.sql("INSERT INTO app_user_role (user_id, role_code) VALUES (:u, 'DENTIST')").param("u", noRole.dentist().id()).update(),
				"no está habilitada como odontólogo"));

		for (int i = 0; i < scenarios.size(); i++) {
			Scenario s = scenarios.get(i);
			s.mutate().run();
			ResultView refused = issue(all[i], ids[i], 422);
			assertThat(refused.detail()).as(s.name()).contains(s.message());
			assertStillADraft(ids[i]);
			s.restore().run();
			issue(all[i], ids[i], 200);
			assertThat(snapshots(ids[i])).as(s.name() + " after restoring").isEqualTo(1);
		}
	}

	// ---- B: re-validation at signing -----------------------------------------------------------------------------------

	@Test
	void signingRevalidatesTheResponsibleProfessionalAndRejectsAnyoneElse() throws Exception {
		String template = template();
		Provisioned a = provision();
		String id = draft(a, template);
		JsonNode view = JSON.readTree(issue(a, id, 200).body());
		approve(a.dentist(), id);
		String dentistP = participantId(view, "DENTIST");
		sign(a.dentist(), id, participantId(view, "PATIENT"), signBody(true, stroke(), "[]"), 200);

		// link closed
		unlink(a.linkId());
		sign(a.dentist(), id, dentistP, signBody(false, stroke(), "[]"), 422);
		// linked again, but to ANOTHER profile: not the one the document was issued with
		Provisioned other = provisionFor(actor("DENTIST"));
		unlink(other.linkId());
		UUID otherLink = link(a.dentist(), other.professionalId());
		sign(a.dentist(), id, dentistP, signBody(false, stroke(), "[]"), 422);
		unlink(otherLink);
		// the original profile again, with the account disabled, then without the role
		UUID back = link(a.dentist(), a.professionalId());
		jdbc.sql("UPDATE app_user SET enabled = false WHERE id = :u").param("u", a.dentist().id()).update();
		sign(a.dentist(), id, dentistP, signBody(false, stroke(), "[]"), 422);
		jdbc.sql("UPDATE app_user SET enabled = true WHERE id = :u").param("u", a.dentist().id()).update();
		jdbc.sql("DELETE FROM app_user_role WHERE user_id = :u AND role_code = 'DENTIST'").param("u", a.dentist().id()).update();
		sign(a.dentist(), id, dentistP, signBody(false, stroke(), "[]"), 422);
		jdbc.sql("INSERT INTO app_user_role (user_id, role_code) VALUES (:u, 'DENTIST')").param("u", a.dentist().id()).update();
		// profile deactivated
		jdbc.sql("UPDATE clinic_professional SET active = false WHERE id = :p").param("p", a.professionalId()).update();
		sign(a.dentist(), id, dentistP, signBody(false, stroke(), "[]"), 422);
		jdbc.sql("UPDATE clinic_professional SET active = true WHERE id = :p").param("p", a.professionalId()).update();

		assertThat(jdbc.sql("SELECT count(*) FROM signature_evidence WHERE document_id = CAST(:d AS uuid) AND participant_id = CAST(:p AS uuid)")
				.param("d", id).param("p", dentistP).query(Long.class).single()).as("no evidence was recorded by any refused attempt").isZero();
		assertThat(statusOf(id)).isEqualTo("PARCIALMENTE_FIRMADO");

		// another dentist (linked and valid) cannot sign in their place
		Provisioned stranger = provisionFor(actor("DENTIST"));
		sign(stranger.dentist(), id, dentistP, signBody(false, stroke(), "[]"), 403);

		// everything holds again: the responsible professional signs
		assertThat(back).isNotNull();
		sign(a.dentist(), id, dentistP, signBody(false, stroke(), "[]"), 200);
		assertThat(statusOf(id)).isEqualTo("FIRMADO");
	}

	// ---- A: a single responsible professional ---------------------------------------------------------------------------

	@Test
	void theIssuingDentistMustBeTheSigningDentist() throws Exception {
		String template = template();
		Provisioned a = provision();
		Provisioned b = provision();
		UUID patient = patient(LocalDate.now().minusYears(30));

		JsonNode problem = createDocument(a.dentist(), patient, template, participants(patientParticipant(), dentistParticipant(b.dentist().id())), 422);
		assertThat(problem.get("detail").asString()).contains("mismo profesional");

		// a draft whose professional participant was swapped (bypassing the API) cannot be issued
		String id = draft(a, template);
		jdbc.sql("UPDATE document_participant SET user_id = :other WHERE document_id = CAST(:d AS uuid) AND role = 'DENTIST'")
				.param("other", b.dentist().id()).param("d", id).update();
		assertThat(issue(a, id, 422).detail()).contains("mismo profesional");
		assertStillADraft(id);
		// and the other dentist cannot issue it either: the draft prints the first dentist's data, not theirs
		assertThat(issue(b, id, 409).detail()).contains("cambiaron");
		assertStillADraft(id);
	}

	// ---- E: transactional integrity -----------------------------------------------------------------------------------

	@Test
	void aFailureToRecordTheSnapshotRollsBackTheWholeIssuing() throws Exception {
		String template = template();
		Provisioned a = provision();
		String id = draft(a, template);

		Mockito.doThrow(new ApiException(org.springframework.http.HttpStatus.CONFLICT, "No se pudo registrar el profesional responsable del documento. La emisión no se realizó."))
				.when(snapshots).record(Mockito.any(), Mockito.any(), Mockito.any(VerifiedProfessional.class));
		issue(a, id, 409);
		assertStillADraft(id);

		Mockito.doCallRealMethod().when(snapshots).record(Mockito.any(), Mockito.any(), Mockito.any(VerifiedProfessional.class));
		issue(a, id, 200);
		assertThat(snapshots(id)).isEqualTo(1);
	}

	@Test
	void aProfileEditedBetweenTheCheckAndTheSnapshotIsCaughtByTheDatabaseAndRollsBackTheIssuing() throws Exception {
		String template = template();
		Provisioned a = provision();
		String id = draft(a, template);

		// The profile changes after the application verified it and before the snapshot is inserted (the race).
		Mockito.doAnswer(invocation -> {
			// another connection (another thread) commits the change while the issuing transaction is open
			java.util.concurrent.CompletableFuture.runAsync(() -> jdbc.sql("UPDATE clinic_professional SET license_number = 'CAMBIADO-EN-CARRERA' WHERE id = :p")
					.param("p", a.professionalId()).update()).get();
			return invocation.callRealMethod();
		}).when(snapshots).record(Mockito.any(), Mockito.any(), Mockito.any(VerifiedProfessional.class));
		issue(a, id, 409);
		assertStillADraft(id);

		Mockito.doCallRealMethod().when(snapshots).record(Mockito.any(), Mockito.any(), Mockito.any(VerifiedProfessional.class));
		// the draft still prints the old registration: it must be recreated, never issued with mismatching data
		assertThat(issue(a, id, 409).detail()).contains("cambiaron");
		assertStillADraft(id);
		assertThat(jdbc.sql("SELECT license_number FROM clinic_professional WHERE id = :p").param("p", a.professionalId()).query(String.class).single())
				.isEqualTo("CAMBIADO-EN-CARRERA");
		JsonNode fresh = createDocument(a.dentist(), patient(LocalDate.now().minusYears(30)), template,
				participants(patientParticipant(), dentistParticipant(a.dentist().id())), 201);
		String freshId = fresh.get("id").asString();
		a.dentist().client().put("/api/patient-documents/" + freshId + "/fields", "{\"values\":{\"tooth\":\"16\"}}").andExpect(status().isOk());
		issue(a, freshId, 200);
		id = freshId;
		assertThat(jdbc.sql("SELECT license_number FROM document_professional_snapshot WHERE document_id = CAST(:d AS uuid)").param("d", id)
				.query(String.class).single()).isEqualTo("CAMBIADO-EN-CARRERA");
	}

	@Test
	void concurrentIssuingOfTheSameDocumentLeavesOneIssuedDocumentAndOneSnapshot() throws Exception {
		String template = template();
		Provisioned a = provision();
		String id = draft(a, template);

		int threads = 4;
		ExecutorService pool = Executors.newFixedThreadPool(threads);
		CountDownLatch go = new CountDownLatch(1);
		List<Future<Integer>> futures = new ArrayList<>();
		for (int i = 0; i < threads; i++) {
			Callable<Integer> call = () -> {
				go.await();
				return a.dentist().client().post("/api/patient-documents/" + id + "/issue", "{}").andReturn().getResponse().getStatus();
			};
			futures.add(pool.submit(call));
		}
		go.countDown();
		List<Integer> codes = new ArrayList<>();
		for (Future<Integer> f : futures) {
			codes.add(f.get());
		}
		pool.shutdownNow();

		assertThat(codes.stream().filter(c -> c == 200).count()).isEqualTo(1);
		assertThat(codes.stream().filter(c -> c != 200)).allMatch(c -> c == 409);
		assertThat(statusOf(id)).isEqualTo("PENDIENTE_FIRMA");
		assertThat(snapshots(id)).isEqualTo(1);
		assertThat(jdbc.sql("SELECT count(*) FROM document_event WHERE document_id = CAST(:d AS uuid) AND event_type = 'ISSUED'").param("d", id)
				.query(Long.class).single()).isEqualTo(1);
		assertThat(jdbc.sql("SELECT count(*) FROM audit_event WHERE event_type = 'DOCUMENT_ISSUED' AND details->>'documentId' = :d").param("d", id)
				.query(Long.class).single()).isEqualTo(1);
	}

	@Test
	void theProfessionalStatusEndpointExplainsWhatIsMissing() throws Exception {
		Actor dentist = actor("DENTIST");
		dentist.client().get("/api/patient-documents/professional-status").andExpect(status().isOk())
				.andExpect(jsonPath("$.message").value(containsString("asociar")));
		Provisioned p = provisionFor(dentist);
		jdbc.sql("UPDATE clinic_professional SET active = false WHERE id = :p").param("p", p.professionalId()).update();
		dentist.client().get("/api/patient-documents/professional-status").andExpect(status().isOk()).andExpect(jsonPath("$.status").value("INACTIVE"));
	}
}
