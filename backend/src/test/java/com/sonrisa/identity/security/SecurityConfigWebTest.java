package com.sonrisa.identity.security;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

import com.sonrisa.identity.domain.SonrisaUserDetails;
import com.sonrisa.shared.config.SonrisaProperties;

/**
 * Security rules without a database: probe controllers stand in for the real ones, so authentication, CSRF,
 * default denial and permission checks are exercised against the real {@link SecurityConfig}.
 */
@WebMvcTest(controllers = SecurityConfigWebTest.Probe.class)
@Import({ SecurityConfig.class, SecurityConfigWebTest.Probe.class })
@EnableConfigurationProperties(SonrisaProperties.class)
class SecurityConfigWebTest {

	@RestController
	static class Probe {

		@GetMapping("/api/admin/users")
		@PreAuthorize("hasAuthority('user:read')")
		String users() {
			return "ok";
		}

		@PostMapping("/api/admin/users")
		@PreAuthorize("hasAuthority('user:manage')")
		String create() {
			return "created";
		}

		@GetMapping("/api/public/branding")
		String branding() {
			return "public";
		}

		@GetMapping("/api/auth/me")
		String me() {
			return "me";
		}
	}

	@Autowired
	private MockMvc mvc;

	private static UsernamePasswordAuthenticationToken principal(boolean mustChange, String... permissions) {
		SonrisaUserDetails details = new SonrisaUserDetails(UUID.randomUUID(), "u@example.test", "U", null, true,
				mustChange, Set.of("ASSISTANT"), Set.of(permissions));
		return UsernamePasswordAuthenticationToken.authenticated(details, null, details.getAuthorities());
	}

	@Test
	void anonymousIsUnauthorizedWithSpanishProblemDetail() throws Exception {
		mvc.perform(get("/api/admin/users"))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.detail").value("Debe iniciar sesión para continuar."));
	}

	@Test
	void publicRouteIsOpenAndIssuesReadableCsrfCookie() throws Exception {
		mvc.perform(get("/api/public/branding"))
				.andExpect(status().isOk())
				.andExpect(cookie().exists("XSRF-TOKEN"))
				.andExpect(cookie().httpOnly("XSRF-TOKEN", false));
	}

	@Test
	void missingPermissionIsForbiddenAndGrantedPermissionIsOk() throws Exception {
		mvc.perform(get("/api/admin/users").with(authentication(principal(false, "clinic:read"))))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.detail").value("No tiene permisos para realizar esta acción."));
		mvc.perform(get("/api/admin/users").with(authentication(principal(false, "user:read"))))
				.andExpect(status().isOk());
	}

	@Test
	void postWithoutCsrfTokenIsForbiddenEvenWithPermission() throws Exception {
		mvc.perform(post("/api/admin/users").with(authentication(principal(false, "user:manage"))))
				.andExpect(status().isForbidden());
	}

	@Test
	void postWithCookieAndHeaderCsrfTokenIsAccepted() throws Exception {
		mvc.perform(post("/api/admin/users")
				.with(authentication(principal(false, "user:manage")))
				.cookie(new jakarta.servlet.http.Cookie("XSRF-TOKEN", "token-123"))
				.header("X-XSRF-TOKEN", "token-123"))
				.andExpect(status().isOk());
	}

	@Test
	void undeclaredRoutesAreDeniedByDefault() throws Exception {
		mvc.perform(get("/api/not-declared")).andExpect(status().isUnauthorized());
		mvc.perform(get("/api/not-declared").with(authentication(principal(false, "user:read", "user:manage"))))
				.andExpect(status().isForbidden());
	}

	@Test
	void mustChangePasswordBlocksEverythingExceptIdentityEndpoints() throws Exception {
		mvc.perform(get("/api/admin/users").with(authentication(principal(true, "user:read"))))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.code").value("PASSWORD_CHANGE_REQUIRED"));
		mvc.perform(get("/api/auth/me").with(authentication(principal(true))))
				.andExpect(status().isOk());
	}
}
