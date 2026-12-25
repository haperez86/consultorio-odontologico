package com.sonrisa.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import com.sonrisa.identity.application.UserAdminService;
import com.sonrisa.identity.domain.SonrisaUserDetails;
import com.sonrisa.shared.web.ApiException;
import com.sonrisa.support.AbstractIntegrationTest;

/** The system must never be left without an enabled administrator. */
class LastAdminIntegrationTest extends AbstractIntegrationTest {

	@Autowired
	private UserAdminService service;

	@BeforeEach
	void onlyThisTestsAdminsExist() {
		jdbc.sql("UPDATE app_user SET enabled = false").update();
	}

	private UUID adminId(String email) {
		return users.findByEmail(email).orElseThrow().id();
	}

	private SonrisaUserDetails principal(UUID id) {
		return new SonrisaUserDetails(id, "actor@example.test", "Actor", null, true, false, Set.of("ADMIN"), Set.of());
	}

	private long enabledAdmins() {
		return jdbc.sql("""
				SELECT count(*) FROM app_user u WHERE u.enabled
				AND EXISTS (SELECT 1 FROM app_user_role r WHERE r.user_id = u.id AND r.role_code = 'ADMIN')
				""").query(Long.class).single();
	}

	@Test
	void theOnlyEnabledAdministratorCannotBeDeactivatedOrDemoted() {
		UUID only = adminId(createUser("ADMIN"));
		SonrisaUserDetails outsider = principal(UUID.randomUUID());

		assertThatThrownBy(() -> service.deactivate(outsider, only)).isInstanceOf(ApiException.class)
				.hasMessageContaining("al menos un administrador");
		assertThatThrownBy(() -> service.replaceRoles(outsider, only, Set.of("DENTIST")))
				.isInstanceOf(ApiException.class).hasMessageContaining("al menos un administrador");
		assertThat(enabledAdmins()).isEqualTo(1);
	}

	@Test
	void anAdministratorCanBeRemovedWhileAnotherOneRemains() {
		UUID a = adminId(createUser("ADMIN"));
		UUID b = adminId(createUser("ADMIN"));

		service.deactivate(principal(a), b);

		assertThat(enabledAdmins()).isEqualTo(1);
	}

	@Test
	void twoAdministratorsRemovingEachOtherConcurrentlyLeaveOneStanding() throws Exception {
		for (int round = 0; round < 5; round++) {
			jdbc.sql("UPDATE app_user SET enabled = false").update();
			UUID a = adminId(createUser("ADMIN"));
			UUID b = adminId(createUser("ADMIN"));
			CyclicBarrier start = new CyclicBarrier(2);
			ExecutorService pool = Executors.newFixedThreadPool(2);
			try {
				Callable<Boolean> aDeactivatesB = () -> attempt(start, () -> service.deactivate(principal(a), b));
				Callable<Boolean> bDemotesA = () -> attempt(start,
						() -> service.replaceRoles(principal(b), a, Set.of("ASSISTANT")));
				List<Future<Boolean>> results = pool.invokeAll(List.of(aDeactivatesB, bDemotesA));
				int succeeded = 0;
				for (Future<Boolean> r : results) {
					succeeded += r.get() ? 1 : 0;
				}
				assertThat(succeeded).as("round %d: exactly one of the two changes may win", round).isEqualTo(1);
				assertThat(enabledAdmins()).as("round %d", round).isEqualTo(1);
			}
			finally {
				pool.shutdownNow();
			}
		}
	}

	private static boolean attempt(CyclicBarrier start, Runnable action) throws Exception {
		start.await();
		try {
			action.run();
			return true;
		}
		catch (ApiException ex) {
			return false;
		}
	}
}
