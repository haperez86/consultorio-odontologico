package com.sonrisa.identity.web;

import java.util.List;
import java.util.UUID;

import com.sonrisa.identity.domain.SonrisaUserDetails;

/** Response of login and {@code /api/auth/me}. */
public record AuthenticatedUser(
		UUID id,
		String username,
		String displayName,
		List<String> roles,
		List<String> permissions,
		boolean mustChangePassword) {

	static AuthenticatedUser from(SonrisaUserDetails user) {
		return new AuthenticatedUser(user.id(), user.username(), user.displayName(),
				user.roles().stream().sorted().toList(), user.permissions().stream().sorted().toList(),
				user.mustChangePassword());
	}
}
