package com.sonrisa.identity.domain;

import java.time.Instant;
import java.util.UUID;

/** Persisted user without roles. {@code passwordHash} must never leave the identity module. */
public record UserAccount(
		UUID id,
		String username,
		/** Contact data only; may be null. */
		String email,
		String displayName,
		String passwordHash,
		boolean enabled,
		boolean mustChangePassword,
		int failedAttempts,
		Instant lockedUntil,
		Instant lastLoginAt,
		Instant createdAt) {

	public boolean isLocked(Instant now) {
		return lockedUntil != null && lockedUntil.isAfter(now);
	}

	@Override
	public String toString() {
		return "UserAccount[id=" + id + ", username=" + username + "]";
	}
}
