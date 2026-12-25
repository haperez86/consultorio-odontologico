package com.sonrisa.support;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;

import java.util.Set;
import java.util.UUID;

import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import com.sonrisa.identity.domain.SonrisaUserDetails;

/** Synthetic sessions carrying exactly the permissions the migrations grant to each role (see {@link RolePermissionGrants}). */
public final class RoleSessions {

	private RoleSessions() {
	}

	public static RequestPostProcessor as(String role) {
		return as(role, UUID.randomUUID());
	}

	/** Same as {@link #as(String)} for a known account, when the test needs the actor to act on itself. */
	public static RequestPostProcessor as(String role, UUID userId) {
		SonrisaUserDetails user = principal(role, userId);
		return authentication(UsernamePasswordAuthenticationToken.authenticated(user, null, user.getAuthorities()));
	}

	public static SonrisaUserDetails principal(String role, UUID userId) {
		return new SonrisaUserDetails(userId, role.toLowerCase() + "@example.test", role, null, true, false, Set.of(role),
				RolePermissionGrants.of(role));
	}
}
