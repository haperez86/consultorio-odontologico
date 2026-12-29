package com.sonrisa.identity.web;

import static com.sonrisa.support.RoleSessions.as;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import com.sonrisa.audit.application.AuditService;
import com.sonrisa.audit.domain.AuditEventType;
import com.sonrisa.audit.domain.AuditOutcome;
import com.sonrisa.identity.application.TemporaryPasswordGenerator;
import com.sonrisa.identity.application.UserAdminService;
import com.sonrisa.identity.application.UserSessionService;
import com.sonrisa.identity.domain.UserAccount;
import com.sonrisa.identity.persistence.UserRepository;
import com.sonrisa.shared.config.SonrisaProperties;
import com.sonrisa.support.NoOpTransactionManager;
import com.sonrisa.support.WebSecurityImports;

/** An administrator cannot obtain clinical access through user administration. Real controller, service and security; no database. */
@WebMvcTest(controllers = AdminUserController.class)
@Import({ WebSecurityImports.class, UserAdminService.class, NoOpTransactionManager.class })
@EnableConfigurationProperties(SonrisaProperties.class)
class RoleAdministrationWebTest {

	private static final UUID ADMIN = UUID.randomUUID();
	private static final UUID OTHER = UUID.randomUUID();

	@Autowired
	private MockMvc mvc;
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
	void anAdministratorAndAnAssistant() {
		when(users.findExistingRoleCodes()).thenReturn(Set.of("ADMIN", "DENTIST", "ASSISTANT"));
		when(users.findEnabledAdminIds()).thenReturn(List.of(ADMIN));
		when(passwords.generate()).thenReturn("Synthetic-Passw0rd-1");
		when(encoder.encode(any())).thenReturn("hash");
		account(ADMIN, "admin@example.test", "ADMIN");
		account(OTHER, "other@example.test", "ASSISTANT");
	}

	private void account(UUID id, String email, String role) {
		when(users.findById(id)).thenReturn(Optional.of(
				new UserAccount(id, email, email, "Prueba", "hash", true, false, 0, null, null, Instant.EPOCH)));
		when(users.findRoleCodes(id)).thenReturn(Set.of(role));
	}

	private ResultActions changeRoles(UUID target, String roles) throws Exception {
		return mvc.perform(put("/api/admin/users/{id}/roles", target).with(as("ADMIN", ADMIN)).with(csrf())
				.contentType(MediaType.APPLICATION_JSON).content("{\"roles\":[" + roles + "]}"));
	}

	private ResultActions create(String email, String roles) throws Exception {
		return mvc.perform(post("/api/admin/users").with(as("ADMIN", ADMIN)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
				.content("{\"username\":\"" + email.split("@")[0] + "\",\"email\":\"" + email + "\",\"displayName\":\"Prueba\",\"roles\":[" + roles + "]}"));
	}

	@ParameterizedTest
	@ValueSource(strings = { "\"ADMIN\",\"DENTIST\"", "\"DENTIST\"", "\"ADMIN\",\"ASSISTANT\"", "\"ASSISTANT\"", "\"ADMIN\"" })
	void anAdministratorCannotChangeTheirOwnRoles(String roles) throws Exception {
		changeRoles(ADMIN, roles).andExpect(status().isConflict())
				.andExpect(jsonPath("$.detail").value("No puede modificar sus propios roles."));

		verify(users, never()).replaceRoles(any(), any());
		verify(sessions, never()).invalidateAll(anyString());
		assertRejectionAudited(AuditEventType.USER_ROLES_CHANGED, ADMIN, "SELF");
	}

	@Test
	void anAdministratorChangesTheRolesOfAnotherUserAndItIsAudited() throws Exception {
		changeRoles(OTHER, "\"ADMIN\"").andExpect(status().isOk());

		verify(users).replaceRoles(OTHER, Set.of("ADMIN"));
		verify(audit).record(AuditEventType.USER_ROLES_CHANGED, AuditOutcome.SUCCESS, ADMIN, "admin@example.test", OTHER,
				Map.of("from", Set.of("ASSISTANT"), "to", Set.of("ADMIN")));
		verify(sessions).invalidateAll("other@example.test");
	}

	@Test
	void noExistingAccountCombinesAdministrationAndClinicalAccess() throws Exception {
		changeRoles(OTHER, "\"ADMIN\",\"DENTIST\"").andExpect(status().isConflict())
				.andExpect(jsonPath("$.detail").value("Una misma cuenta no puede tener los roles de administrador y odontólogo."));

		verify(users, never()).replaceRoles(any(), any());
		assertRejectionAudited(AuditEventType.USER_ROLES_CHANGED, OTHER, "ADMIN_WITH_DENTIST");
	}

	@Test
	void noNewAccountCombinesAdministrationAndClinicalAccess() throws Exception {
		create("new@example.test", "\"ADMIN\",\"DENTIST\"").andExpect(status().isConflict());

		verify(users, never()).insert(any(), anyString(), any(), anyString(), anyString(), anyBoolean());
		verify(users, never()).replaceRoles(any(), any());
		assertRejectionAudited(AuditEventType.USER_CREATED, null, "ADMIN_WITH_DENTIST");
	}

	@ParameterizedTest
	@ValueSource(strings = { "ASSISTANT", "ADMIN" })
	void anAdministratorCreatesNonClinicalAccountsAndItIsAuditedWithoutThePassword(String role) throws Exception {
		when(users.findById(argThat(id -> !ADMIN.equals(id) && !OTHER.equals(id)))).thenAnswer(call -> Optional.of(new UserAccount(
				call.getArgument(0), "new", "new@example.test", "Prueba", "hash", true, true, 0, null, null, Instant.EPOCH)));

		create("new@example.test", "\"" + role + "\"").andExpect(status().isCreated())
				.andExpect(jsonPath("$.user.mustChangePassword").value(true))
				.andExpect(jsonPath("$.temporaryPassword").value("Synthetic-Passw0rd-1"));

		verify(users).insert(any(), eq("new"), eq("new@example.test"), eq("Prueba"), eq("hash"), eq(true));
		verify(users).replaceRoles(any(), eq(Set.of(role)));
		verify(audit).record(eq(AuditEventType.USER_CREATED), eq(AuditOutcome.SUCCESS), eq(ADMIN), eq("admin@example.test"), any(),
				eq(Map.of("roles", Set.of(role))));
	}

	@Test
	void registeringTheirOwnEmailAgainDoesNotGiveAnAdministratorAnotherRole() throws Exception {
		when(users.existsByEmail("admin@example.test")).thenReturn(true);

		create("ADMIN@example.test", "\"DENTIST\"").andExpect(status().isConflict());

		verify(users, never()).insert(any(), anyString(), any(), anyString(), anyString(), anyBoolean());
		verify(users, never()).replaceRoles(any(), any());
	}

	@Test
	void theDentistAccountCanAlsoReceiveTheAssistantRole() throws Exception {
		account(OTHER, "other@example.test", "DENTIST");
		when(users.findEnabledDentistIds()).thenReturn(List.of(OTHER));

		changeRoles(OTHER, "\"ASSISTANT\",\"DENTIST\"").andExpect(status().isOk());
		verify(users).replaceRoles(OTHER, Set.of("ASSISTANT", "DENTIST"));
	}

	@Test
	void theLastEnabledAdministratorKeepsTheRole() throws Exception {
		when(users.findEnabledAdminIds()).thenReturn(List.of(OTHER));

		changeRoles(OTHER, "\"DENTIST\"").andExpect(status().isConflict())
				.andExpect(jsonPath("$.detail").value("Debe quedar al menos un administrador activo."));

		verify(users).lockAdminChanges();
		verify(users, never()).replaceRoles(any(), any());
	}

	@ParameterizedTest
	@ValueSource(strings = { "DENTIST", "ASSISTANT" })
	void otherRolesCannotAdministerUsers(String role) throws Exception {
		mvc.perform(get("/api/admin/users").with(as(role))).andExpect(status().isForbidden());
		mvc.perform(get("/api/admin/roles").with(as(role))).andExpect(status().isForbidden());
		mvc.perform(put("/api/admin/users/{id}/roles", OTHER).with(as(role, OTHER)).with(csrf())
				.contentType(MediaType.APPLICATION_JSON).content("{\"roles\":[\"ADMIN\"]}")).andExpect(status().isForbidden());
		mvc.perform(post("/api/admin/users/{id}/reset-password", ADMIN).with(as(role)).with(csrf())).andExpect(status().isForbidden());

		verifyNoInteractions(users);
	}

	@SuppressWarnings("unchecked")
	private void assertRejectionAudited(AuditEventType type, UUID target, String reason) {
		ArgumentCaptor<Map<String, ?>> details = ArgumentCaptor.forClass(Map.class);
		verify(audit).record(eq(type), eq(AuditOutcome.FAILURE), eq(ADMIN), eq("admin@example.test"),
				target == null ? isNull() : eq(target), details.capture());
		assertThat(details.getValue().get("reason")).isEqualTo(reason);
		verify(audit, never()).record(any(), eq(AuditOutcome.SUCCESS), any(), any(), any(), any());
	}
}
