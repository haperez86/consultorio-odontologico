package com.sonrisa.identity.application;

import java.time.Instant;
import java.util.Set;
import java.util.UUID;

/** Administrative view of a user. Never includes password data. */
public record UserSummary(
		UUID id,
		String username,
		String email,
		String displayName,
		boolean enabled,
		boolean locked,
		boolean mustChangePassword,
		Set<String> roles,
		Instant lastLoginAt,
		Instant createdAt) {
}
