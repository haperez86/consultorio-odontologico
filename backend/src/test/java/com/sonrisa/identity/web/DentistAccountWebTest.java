package com.sonrisa.identity.web;

import static com.sonrisa.support.RoleSessions.as;
import static com.sonrisa.support.RoleSessions.principal;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.locks.ReentrantLock;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.sonrisa.audit.application.AuditService;
import com.sonrisa.audit.domain.AuditEventType;
import com.sonrisa.audit.domain.AuditOutcome;
import com.sonrisa.identity.application.TemporaryPasswordGenerator;
import com.sonrisa.identity.application.UserAdminService;
import com.sonrisa.identity.application.UserSessionService;
import com.sonrisa.identity.domain.UserAccount;
import com.sonrisa.identity.persistence.UserRepository;
import com.sonrisa.shared.config.SonrisaProperties;
import com.sonrisa.shared.web.ApiException;
import com.sonrisa.support.NoOpTransactionManager;
import com.sonrisa.support.WebSecurityImports;

/**
 * The clinic has one dentist: at most one enabled DENTIST account, whose credentials no administrator ever knows.
 * Real controller, service and security over an in-memory user store; no database.
 */
@WebMvcTest(controllers = AdminUserController.class)
@Import({ WebSecurityImports.class, UserAdminService.class, NoOpTransactionManager.class })
@EnableConfigurationProperties(SonrisaProperties.class)
class DentistAccountWebTest {

	private static final String SECRET = "Synthetic-Passw0rd-1";
	private static final String NO_CHANNEL = "Por ahora la administración no puede crear, asignar ni restablecer el acceso del "
			+ "odontólogo: falta un canal seguro para entregárselo.";
	private static final String ALREADY_ONE = "Ya existe una cuenta de odontólogo activa. El consultorio admite solo una.";
	private static final UUID ADMIN = UUID.randomUUID();
	private static final UUID ASSISTANT = UUID.randomUUID();
	private static final UUID DENTIST = UUID.randomUUID();
	private static final UUID FORMER_DENTIST = UUID.randomUUID();

	private final Map<UUID, UserAccount> accounts = new ConcurrentHashMap<>();
	private final Map<UUID, Set<String>> roles = new ConcurrentHashMap<>();

	@Autowired
	private MockMvc mvc;
	@Autowired
	private UserAdminService service;
	@Autowired
	private PlatformTransactionManager transactions;
	@MockitoBean
	private UserRepository users;
	@MockitoBean
	private AuditService audit;
	@MockitoBean
	private UserSessionService sessions;
	@MockitoBean
	private TemporaryPasswordGenerator passwords;
	@MockitoBean
	private PasswordEncoder encoder;

	@BeforeEach
	void aClinicWithItsDentist() {
		when(passwords.generate()).thenReturn(SECRET);
		when(encoder.encode(any())).thenReturn("hash");
		when(users.findExistingRoleCodes()).thenReturn(Set.of("ADMIN", "DENTIST", "ASSISTANT"));
		when(users.findById(any())).thenAnswer(c -> Optional.ofNullable(accounts.get(c.<UUID>getArgument(0))));
		when(users.findRoleCodes(any())).thenAnswer(c -> roles.getOrDefault(c.<UUID>getArgument(0), Set.of()));
		when(users.findEnabledAdminIds()).thenAnswer(c -> enabledWith("ADMIN"));
		when(users.findEnabledDentistIds()).thenAnswer(c -> enabledWith("DENTIST"));
		doAnswer(c -> roles.put(c.getArgument(0), c.getArgument(1))).when(users).replaceRoles(any(), any());
		doAnswer(c -> accounts.computeIfPresent(c.getArgument(0),
				(id, u) -> account(id, u.email(), c.getArgument(1), u.mustChangePassword()))).when(users).setEnabled(any(), anyBoolean());

		add(ADMIN, "admin@example.test", true, false, "ADMIN");
		add(ASSISTANT, "assistant@example.test", true, false, "ASSISTANT");
		add(DENTIST, "dentist@example.test", true, false, "DENTIST");
		add(FORMER_DENTIST, "former@example.test", false, false, "DENTIST");
	}

	private void add(UUID id, String email, boolean enabled, boolean mustChange, String... codes) {
		accounts.put(id, account(id, email, enabled, mustChange));
		roles.put(id, Set.of(codes));
	}

	private static UserAccount account(UUID id, String email, boolean enabled, boolean mustChange) {
		return new UserAccount(id, email, "Prueba", "hash", enabled, mustChange, 0, null, null, Instant.EPOCH);
	}

	private List<UUID> enabledWith(String role) {
		return accounts.values().stream().filter(UserAccount::enabled).map(UserAccount::id)
				.filter(id -> roles.get(id).contains(role)).toList();
	}

	private ResultActions create(String codes) throws Exception {
		return mvc.perform(post("/api/admin/users").with(as("ADMIN", ADMIN)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
				.content("{\"email\":\"new@example.test\",\"displayName\":\"Prueba\",\"roles\":[" + codes + "]}"));
	}

	private ResultActions changeRoles(UUID id, String codes) throws Exception {
		return mvc.perform(put("/api/admin/users/{id}/roles", id).with(as("ADMIN", ADMIN)).with(csrf())
				.contentType(MediaType.APPLICATION_JSON).content("{\"roles\":[" + codes + "]}"));
	}

	private ResultActions act(UUID id, String action) throws Exception {
		return mvc.perform(post("/api/admin/users/{id}/" + action, id).with(as("ADMIN", ADMIN)).with(csrf()));
	}

	// ---- credentials --------------------------------------------------------------------------------------------------

	@ParameterizedTest
	@ValueSource(strings = { "\"DENTIST\"", "\"DENTIST\",\"ASSISTANT\"" })
	void withoutASecureChannelTheAdministratorCannotCreateTheDentist(String codes) throws Exception {
		act(DENTIST, "deactivate").andExpect(status().isOk());

		assertRefused(create(codes), NO_CHANNEL, AuditEventType.USER_CREATED, null, "NO_SECURE_DELIVERY");
		verify(users, never()).insert(any(), any(), any(), any(), anyBoolean());
	}

	/** The administrator issued that account's password, so granting it DENTIST would hand over clinical access. */
	@Test
	void withoutASecureChannelTheAdministratorCannotTurnAnotherAccountIntoTheDentist() throws Exception {
		act(DENTIST, "deactivate").andExpect(status().isOk());

		assertRefused(changeRoles(ASSISTANT, "\"DENTIST\""), NO_CHANNEL, AuditEventType.USER_ROLES_CHANGED, ASSISTANT, "NO_SECURE_DELIVERY");
		assertThat(roles.get(ASSISTANT)).containsExactly("ASSISTANT");
	}

	@Test
	void theAdministratorCannotResetTheDentistPasswordWhetherEnabledOrNot() throws Exception {
		for (UUID id : List.of(DENTIST, FORMER_DENTIST)) {
			assertRefused(act(id, "reset-password"), NO_CHANNEL, AuditEventType.USER_PASSWORD_RESET, id, "NO_SECURE_DELIVERY");
		}
		verify(users, never()).updatePassword(any(), any(), anyBoolean());
		verify(sessions, never()).invalidateAll(anyString());
	}

	/** Removing the role, resetting the password and giving the role back must not work around the restriction. */
	@Test
	void theRestrictionCannotBeBypassedByRemovingTheRoleFirst() throws Exception {
		changeRoles(DENTIST, "\"ASSISTANT\"").andExpect(status().isOk());
		act(DENTIST, "reset-password").andExpect(status().isOk());

		assertRefused(changeRoles(DENTIST, "\"DENTIST\""), NO_CHANNEL, AuditEventType.USER_ROLES_CHANGED, DENTIST, "NO_SECURE_DELIVERY");
	}

	@Test
	void aDentistAccountStillHoldingATemporaryPasswordCannotBeReactivated() throws Exception {
		act(DENTIST, "deactivate").andExpect(status().isOk());
		add(FORMER_DENTIST, "former@example.test", false, true, "DENTIST");

		assertRefused(act(FORMER_DENTIST, "activate"), NO_CHANNEL, AuditEventType.USER_ACTIVATED, FORMER_DENTIST, "NO_SECURE_DELIVERY");
	}

	@Test
	void theAssistantPasswordIsStillResetWithForcedChangeAndClosedSessions() throws Exception {
		act(ASSISTANT, "reset-password").andExpect(status().isOk()).andExpect(jsonPath("$.temporaryPassword").value(SECRET));

		verify(users).updatePassword(ASSISTANT, "hash", true);
		verify(sessions).invalidateAll("assistant@example.test");
		verify(audit).record(AuditEventType.USER_PASSWORD_RESET, AuditOutcome.SUCCESS, ADMIN, "admin@example.test", ASSISTANT, Map.of());
	}

	// ---- one enabled dentist ------------------------------------------------------------------------------------------

	@Test
	void aSecondDentistCannotBeCreatedAssignedOrReactivated() throws Exception {
		assertRefused(create("\"DENTIST\""), ALREADY_ONE, AuditEventType.USER_CREATED, null, "DENTIST_ALREADY_ACTIVE");
		assertRefused(changeRoles(ASSISTANT, "\"DENTIST\""), ALREADY_ONE, AuditEventType.USER_ROLES_CHANGED, ASSISTANT, "DENTIST_ALREADY_ACTIVE");
		assertRefused(act(FORMER_DENTIST, "activate"), ALREADY_ONE, AuditEventType.USER_ACTIVATED, FORMER_DENTIST, "DENTIST_ALREADY_ACTIVE");

		assertThat(enabledWith("DENTIST")).containsExactly(DENTIST);
	}

	@Test
	void theDentistIsReplacedByDeactivatingOneAccountAndReactivatingAnother() throws Exception {
		act(DENTIST, "deactivate").andExpect(status().isOk());
		act(FORMER_DENTIST, "activate").andExpect(status().isOk()).andExpect(jsonPath("$.enabled").value(true));

		assertThat(enabledWith("DENTIST")).containsExactly(FORMER_DENTIST);
		assertThat(accounts).as("nobody is deleted").containsKeys(DENTIST, FORMER_DENTIST);
		assertThat(roles.get(DENTIST)).as("the previous dentist keeps the role on record").containsExactly("DENTIST");
		assertRefused(act(DENTIST, "activate"), ALREADY_ONE, AuditEventType.USER_ACTIVATED, DENTIST, "DENTIST_ALREADY_ACTIVE");
	}

	@Test
	void aDisabledAccountCombiningAdministrationAndClinicalAccessIsNotReactivated() throws Exception {
		act(DENTIST, "deactivate").andExpect(status().isOk());
		add(FORMER_DENTIST, "former@example.test", false, false, "ADMIN", "DENTIST");

		act(FORMER_DENTIST, "activate").andExpect(status().isConflict())
				.andExpect(jsonPath("$.detail").value("Una misma cuenta no puede tener los roles de administrador y odontólogo."));
	}

	@Test
	void otherAccountsAreActivatedWhileTheDentistIsActive() throws Exception {
		act(ASSISTANT, "deactivate").andExpect(status().isOk());
		act(ASSISTANT, "activate").andExpect(status().isOk()).andExpect(jsonPath("$.enabled").value(true));
	}

	/** The lock behaves like the database one: held until the transaction ends (opened here: web tests ignore @Transactional). */
	@Test
	@Timeout(value = 30, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
	void twoSimultaneousActivationsLeaveASingleDentist() throws Exception {
		ReentrantLock databaseLock = new ReentrantLock();
		doAnswer(c -> {
			databaseLock.lock();
			TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
				@Override
				public void afterCompletion(int status) {
					databaseLock.unlock();
				}
			});
			return null;
		}).when(users).lockAdminChanges();
		when(users.findEnabledDentistIds()).thenAnswer(c -> {
			List<UUID> seen = enabledWith("DENTIST");
			Thread.sleep(50); // widens the window in which an unlocked check would let both through
			return seen;
		});
		ExecutorService pool = Executors.newFixedThreadPool(2);
		try {
			for (int round = 0; round < 5; round++) {
				add(DENTIST, "dentist@example.test", false, false, "DENTIST");
				add(FORMER_DENTIST, "former@example.test", false, false, "DENTIST");
				CyclicBarrier start = new CyclicBarrier(2);
				int succeeded = 0;
				for (Future<Boolean> result : pool.invokeAll(List.of(activation(start, DENTIST), activation(start, FORMER_DENTIST)))) {
					succeeded += result.get() ? 1 : 0;
				}
				assertThat(succeeded).as("round %d: exactly one activation wins", round).isEqualTo(1);
				assertThat(enabledWith("DENTIST")).as("round %d", round).hasSize(1);
			}
		}
		finally {
			pool.shutdownNow();
		}
	}

	private Callable<Boolean> activation(CyclicBarrier start, UUID id) {
		return () -> {
			start.await();
			try {
				new TransactionTemplate(transactions).executeWithoutResult(tx -> service.activate(principal("ADMIN", ADMIN), id));
				return true;
			}
			catch (ApiException ex) {
				return false;
			}
		};
	}

	/** Refused with 409, with nothing secret in the answer or in the audit trail, and without generating a password. */
	private void assertRefused(ResultActions result, String message, AuditEventType type, UUID target, String reason) throws Exception {
		result.andExpect(status().isConflict()).andExpect(jsonPath("$.detail").value(message))
				.andExpect(jsonPath("$.temporaryPassword").doesNotExist()).andExpect(content().string(not(containsString(SECRET))));
		Map<String, Object> onlyTheReason = new LinkedHashMap<>(Map.of("reason", reason));
		verify(audit).record(eq(type), eq(AuditOutcome.FAILURE), eq(ADMIN), eq("admin@example.test"),
				target == null ? isNull() : eq(target), eq(onlyTheReason));
	}
}
