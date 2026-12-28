package com.sonrisa.clinic;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.AccessDeniedException;

import com.sonrisa.clinic.application.ProfessionalLinkService;
import com.sonrisa.identity.application.UserAdminService;
import com.sonrisa.identity.domain.SonrisaUserDetails;
import com.sonrisa.shared.web.ApiException;
import com.sonrisa.support.AbstractIntegrationTest;
import com.sonrisa.support.ApiClient;

import tools.jackson.databind.json.JsonMapper;

/** Linking and unlinking accounts and professional profiles: permission, rules, audit, concurrency. Synthetic data only. */
// Needs its own schema: it counts every active professional link, and other classes sharing the cached
// context create links of their own that would be counted too.
@org.springframework.test.context.TestPropertySource(properties = "sonrisa.test.isolated-schema=ProfessionalLinkServiceIntegrationTest")
class ProfessionalLinkServiceIntegrationTest extends AbstractIntegrationTest {

	private static final JsonMapper JSON = JsonMapper.builder().build();

	@Autowired
	private ProfessionalLinkService service;
	@Autowired
	private UserAdminService userAdmin;

	private record Account(String email, UUID id, ApiClient client) {
	}

	private Account account(String... roles) throws Exception {
		String email = createUser(roles);
		return new Account(email, users.findByEmail(email).orElseThrow().id(), loggedIn(email));
	}

	private SonrisaUserDetails principal(Account a, String... roles) {
		return new SonrisaUserDetails(a.id(), a.email(), "Prueba", null, true, false, Set.of(roles), Set.of());
	}

	private UUID profile(boolean active) {
		UUID id = UUID.randomUUID();
		jdbc.sql("INSERT INTO clinic_professional (id, full_name, license_number, active) VALUES (:id, 'Profesional Sintetico', :l, :a)")
				.param("id", id).param("l", "RP-" + id.toString().substring(0, 8)).param("a", active).update();
		return id;
	}

	private String linkBody(UUID user, UUID professional, String note) {
		return "{\"userId\":\"" + user + "\",\"professionalId\":\"" + professional + "\"" + (note == null ? "" : ",\"note\":\"" + note + "\"") + "}";
	}

	private String json(org.springframework.test.web.servlet.ResultActions r) throws Exception {
		return r.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
	}

	private long audits(String type, String outcome, String actorEmail) {
		return jdbc.sql("SELECT count(*) FROM audit_event WHERE event_type = :t AND outcome = :o AND actor_email = :e")
				.param("t", type).param("o", outcome).param("e", actorEmail).query(Long.class).single();
	}

	private String lastRejectionReason(String actorEmail) {
		return jdbc.sql("SELECT details->>'reason' FROM audit_event WHERE event_type = 'PROFESSIONAL_LINK_REJECTED' AND actor_email = :e ORDER BY id DESC LIMIT 1")
				.param("e", actorEmail).query(String.class).single();
	}

	// ---- permission --------------------------------------------------------------------------------------------------

	@Test
	void onlyAdminReachesTheEndpointsAndTheServiceChecksThePermissionAgain() throws Exception {
		Account dentist = account("DENTIST");
		Account assistant = account("ASSISTANT");
		UUID prof = profile(true);
		for (Account denied : new Account[] { dentist, assistant }) {
			denied.client().get("/api/clinic/professional-links").andExpect(status().isForbidden());
			denied.client().post("/api/clinic/professional-links", linkBody(dentist.id(), prof, null)).andExpect(status().isForbidden());
			denied.client().post("/api/clinic/professional-links/" + UUID.randomUUID() + "/unlink", "{\"reason\":\"prueba\"}")
					.andExpect(status().isForbidden());
		}
		// The service does not trust the controller: a principal that merely claims ADMIN but lacks the permission is refused
		// and the attempt is audited (in its own transaction, so it survives the refusal).
		SonrisaUserDetails impostor = principal(dentist, "ADMIN");
		assertThatThrownBy(() -> service.link(impostor, dentist.id(), prof, null)).isInstanceOf(AccessDeniedException.class);
		assertThat(audits("PROFESSIONAL_LINK_REJECTED", "FAILURE", dentist.email())).isEqualTo(1);
		assertThat(lastRejectionReason(dentist.email())).isEqualTo("PERMISSION");
		assertThat(jdbc.sql("SELECT count(*) FROM app_user_professional_link WHERE user_id = :u OR professional_id = :p").param("u", dentist.id())
				.param("p", prof).query(Long.class).single()).isZero();
	}

	// ---- link / unlink ------------------------------------------------------------------------------------------------

	@Test
	void anAdminLinksAndUnlinksWithAuditAndHistory() throws Exception {
		Account admin = account("ADMIN");
		Account dentist = account("DENTIST");
		UUID prof = profile(true);

		String created = json(admin.client().post("/api/clinic/professional-links", linkBody(dentist.id(), prof, "Alta inicial"))
				.andExpect(status().isCreated()).andExpect(jsonPath("$.current").value(true))
				.andExpect(jsonPath("$.userId").value(dentist.id().toString())).andExpect(jsonPath("$.professionalId").value(prof.toString()))
				.andExpect(jsonPath("$.linkedBy").value(admin.id().toString())).andExpect(jsonPath("$.note").value("Alta inicial")));
		String linkId = JSON.readTree(created).get("id").asString();
		assertThat(audits("PROFESSIONAL_LINKED", "SUCCESS", admin.email())).isEqualTo(1);
		admin.client().get("/api/clinic/professional-links").andExpect(status().isOk())
				.andExpect(jsonPath("$[?(@.id=='" + linkId + "')].userEmail").value(dentist.email()));

		// a reason is mandatory and nobody unlinks themselves
		admin.client().post("/api/clinic/professional-links/" + linkId + "/unlink", "{\"reason\":\"ab\"}").andExpect(status().isBadRequest());
		assertThat(jdbc.sql("SELECT unlinked_at IS NULL FROM app_user_professional_link WHERE id = CAST(:id AS uuid)").param("id", linkId)
				.query(Boolean.class).single()).isTrue();

		admin.client().post("/api/clinic/professional-links/" + linkId + "/unlink", "{\"reason\":\"Cambio de perfil\"}")
				.andExpect(status().isOk()).andExpect(jsonPath("$.current").value(false))
				.andExpect(jsonPath("$.unlinkReason").value("Cambio de perfil")).andExpect(jsonPath("$.unlinkedBy").value(admin.id().toString()));
		assertThat(audits("PROFESSIONAL_UNLINKED", "SUCCESS", admin.email())).isEqualTo(1);
		admin.client().post("/api/clinic/professional-links/" + linkId + "/unlink", "{\"reason\":\"Otra vez\"}")
				.andExpect(status().isConflict()).andExpect(jsonPath("$.detail").value(containsString("ya estaba cerrada")));

		// the history is kept and the pair can be linked again
		admin.client().post("/api/clinic/professional-links", linkBody(dentist.id(), prof, null)).andExpect(status().isCreated());
		admin.client().get("/api/clinic/professional-links?current=false").andExpect(status().isOk());
		assertThat(jdbc.sql("SELECT count(*) FROM app_user_professional_link WHERE user_id = :u").param("u", dentist.id()).query(Long.class).single())
				.isEqualTo(2);
	}

	@Test
	void everyRuleIsRefusedWithAClearBusinessErrorAndAnAuditedRejection() throws Exception {
		Account admin = account("ADMIN");
		Account both = account("ADMIN", "DENTIST");
		Account dentist = account("DENTIST");
		Account assistant = account("ASSISTANT");
		UUID prof = profile(true);

		admin.client().post("/api/clinic/professional-links", linkBody(both.id(), prof, null)).andExpect(status().isCreated());
		both.client().post("/api/clinic/professional-links", linkBody(both.id(), profile(true), null)).andExpect(status().isConflict())
				.andExpect(jsonPath("$.detail").value(containsString("propio usuario")));
		assertThat(lastRejectionReason(both.email())).isEqualTo("SELF");

		admin.client().post("/api/clinic/professional-links", linkBody(assistant.id(), profile(true), null)).andExpect(status().isUnprocessableEntity())
				.andExpect(jsonPath("$.detail").value(containsString("rol de odontólogo")));
		assertThat(lastRejectionReason(admin.email())).isEqualTo("NOT_DENTIST");

		admin.client().post("/api/clinic/professional-links", linkBody(dentist.id(), profile(false), null)).andExpect(status().isUnprocessableEntity())
				.andExpect(jsonPath("$.detail").value(containsString("inactivo")));
		assertThat(lastRejectionReason(admin.email())).isEqualTo("PROFILE_INACTIVE");

		admin.client().post("/api/clinic/professional-links", linkBody(dentist.id(), prof, null)).andExpect(status().isConflict())
				.andExpect(jsonPath("$.detail").value(containsString("ya está asociado a otro usuario")));
		assertThat(lastRejectionReason(admin.email())).isEqualTo("PROFILE_ALREADY_LINKED");

		admin.client().post("/api/clinic/professional-links", linkBody(both.id(), profile(true), null)).andExpect(status().isConflict())
				.andExpect(jsonPath("$.detail").value(containsString("ya está asociado a un perfil")));
		assertThat(lastRejectionReason(admin.email())).isEqualTo("USER_ALREADY_LINKED");

		jdbc.sql("UPDATE app_user SET enabled = false WHERE id = :id").param("id", dentist.id()).update();
		admin.client().post("/api/clinic/professional-links", linkBody(dentist.id(), profile(true), null)).andExpect(status().isUnprocessableEntity())
				.andExpect(jsonPath("$.detail").value(containsString("desactivado")));
		assertThat(lastRejectionReason(admin.email())).isEqualTo("USER_DISABLED");

		admin.client().post("/api/clinic/professional-links", linkBody(UUID.randomUUID(), prof, null)).andExpect(status().isNotFound());
		admin.client().post("/api/clinic/professional-links", linkBody(both.id(), UUID.randomUUID(), null)).andExpect(status().isNotFound());
		admin.client().post("/api/clinic/professional-links", "{\"professionalId\":\"" + prof + "\"}").andExpect(status().isBadRequest());

		// nobody closes their own link
		String linkOfBoth = jdbc.sql("SELECT id::text FROM app_user_professional_link WHERE user_id = :u").param("u", both.id()).query(String.class).single();
		both.client().post("/api/clinic/professional-links/" + linkOfBoth + "/unlink", "{\"reason\":\"motivo propio\"}").andExpect(status().isConflict())
				.andExpect(jsonPath("$.detail").value(containsString("propio usuario")));
		assertThat(jdbc.sql("SELECT count(*) FROM app_user_professional_link WHERE unlinked_at IS NULL").query(Long.class).single()).isEqualTo(1);
		assertThat(jdbc.sql("SELECT count(*) FROM audit_event WHERE event_type = 'PROFESSIONAL_LINK_REJECTED' AND outcome = 'FAILURE'")
				.query(Long.class).single()).isGreaterThanOrEqualTo(8);
	}

	@Test
	void theSameAdminAndDentistAccountOfOnePersonStayIndependent() throws Exception {
		// Decision 1: one person may hold an ADMIN account and a separate DENTIST account; the ADMIN one links the DENTIST one.
		Account adminAccount = account("ADMIN");
		Account dentistAccount = account("DENTIST");
		adminAccount.client().post("/api/clinic/professional-links", linkBody(dentistAccount.id(), profile(true), null)).andExpect(status().isCreated());
		// ...but the DENTIST account has no way to link or unlink anything.
		dentistAccount.client().post("/api/clinic/professional-links", linkBody(dentistAccount.id(), profile(true), null)).andExpect(status().isForbidden());
	}

	@Test
	void concurrentRequestsLeaveExactlyOneCurrentLinkPerAccountAndPerProfile() throws Exception {
		Account admin1 = account("ADMIN");
		Account admin2 = account("ADMIN");
		Account dentist = account("DENTIST");
		Account other = account("DENTIST");
		UUID profileA = profile(true);
		UUID profileB = profile(true);

		// one dentist, two profiles
		List<Integer> codes = race(
				() -> admin1.client().post("/api/clinic/professional-links", linkBody(dentist.id(), profileA, null)).andReturn().getResponse().getStatus(),
				() -> admin2.client().post("/api/clinic/professional-links", linkBody(dentist.id(), profileB, null)).andReturn().getResponse().getStatus());
		assertThat(codes).containsExactlyInAnyOrder(201, 409);
		assertThat(jdbc.sql("SELECT count(*) FROM app_user_professional_link WHERE user_id = :u AND unlinked_at IS NULL").param("u", dentist.id())
				.query(Long.class).single()).isEqualTo(1);

		// one profile, two dentists
		UUID shared = profile(true);
		Account third = account("DENTIST");
		List<Integer> codes2 = race(
				() -> admin1.client().post("/api/clinic/professional-links", linkBody(other.id(), shared, null)).andReturn().getResponse().getStatus(),
				() -> admin2.client().post("/api/clinic/professional-links", linkBody(third.id(), shared, null)).andReturn().getResponse().getStatus());
		assertThat(codes2).containsExactlyInAnyOrder(201, 409);
		assertThat(jdbc.sql("SELECT count(*) FROM app_user_professional_link WHERE professional_id = :p AND unlinked_at IS NULL").param("p", shared)
				.query(Long.class).single()).isEqualTo(1);
	}

	// ---- the last administrator ---------------------------------------------------------------------------------------

	@Test
	void theLastEnabledAdministratorStaysProtectedWhileLinksExist() throws Exception {
		jdbc.sql("UPDATE app_user SET enabled = false").update();
		Account onlyAdmin = account("ADMIN");
		Account dentist = account("DENTIST");
		onlyAdmin.client().post("/api/clinic/professional-links", linkBody(dentist.id(), profile(true), null)).andExpect(status().isCreated());

		SonrisaUserDetails outsider = new SonrisaUserDetails(UUID.randomUUID(), "otro@example.test", "Otro", null, true, false, Set.of("ADMIN"), Set.of());
		assertThatThrownBy(() -> userAdmin.deactivate(outsider, onlyAdmin.id())).isInstanceOf(ApiException.class)
				.hasMessageContaining("al menos un administrador");
		assertThatThrownBy(() -> userAdmin.replaceRoles(outsider, onlyAdmin.id(), Set.of("DENTIST"))).isInstanceOf(ApiException.class)
				.hasMessageContaining("al menos un administrador");
		// the capability to link therefore cannot be stranded: it still belongs to an enabled administrator
		assertThat(jdbc.sql("""
				SELECT count(*) FROM app_user u JOIN app_user_role r ON r.user_id = u.id
				  JOIN app_role_permission rp ON rp.role_code = r.role_code
				 WHERE u.enabled AND rp.permission_code = 'professional:link'""").query(Long.class).single()).isEqualTo(1);
		onlyAdmin.client().post("/api/clinic/professional-links", linkBody(account("DENTIST").id(), profile(true), null)).andExpect(status().isCreated());

		// Deactivating or demoting the DENTIST account never touches the administrator rule and keeps the history.
		userAdmin.deactivate(principal(onlyAdmin, "ADMIN"), dentist.id());
		assertThat(jdbc.sql("SELECT count(*) FROM app_user_professional_link WHERE user_id = :u AND unlinked_at IS NULL").param("u", dentist.id())
				.query(Long.class).single()).as("a disabled account keeps its link row; the resolver refuses it").isEqualTo(1);
	}

	@SafeVarargs
	private static <T> List<T> race(Callable<T>... tasks) throws Exception {
		ExecutorService pool = Executors.newFixedThreadPool(tasks.length);
		CountDownLatch start = new CountDownLatch(1);
		List<Future<T>> futures = new ArrayList<>();
		for (Callable<T> task : tasks) {
			futures.add(pool.submit(() -> {
				start.await();
				return task.call();
			}));
		}
		start.countDown();
		List<T> out = new ArrayList<>();
		for (Future<T> f : futures) {
			out.add(f.get());
		}
		pool.shutdownNow();
		return out;
	}
}
