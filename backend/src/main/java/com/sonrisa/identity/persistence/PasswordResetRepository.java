package com.sonrisa.identity.persistence;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class PasswordResetRepository {

	private final JdbcClient jdbc;

	PasswordResetRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	public void insert(UUID userId, String tokenHash, Instant createdAt, Instant expiresAt) {
		jdbc.sql("""
				INSERT INTO password_reset_token (id, user_id, token_hash, created_at, expires_at)
				VALUES (:id, :user, :hash, :created, :expires)""")
				.param("id", UUID.randomUUID()).param("user", userId).param("hash", tokenHash)
				.param("created", utc(createdAt)).param("expires", utc(expiresAt)).update();
	}

	public long countSince(UUID userId, Instant since) {
		return jdbc.sql("SELECT count(*) FROM password_reset_token WHERE user_id = :user AND created_at >= :since")
				.param("user", userId).param("since", utc(since)).query(Long.class).single();
	}

	/** Marks the token as used and returns its owner; empty when unknown, expired or already used. Atomic. */
	public Optional<UUID> consume(String tokenHash, Instant now) {
		return jdbc.sql("""
				UPDATE password_reset_token SET used_at = :now
				WHERE token_hash = :hash AND used_at IS NULL AND expires_at > :now
				RETURNING user_id""").param("hash", tokenHash).param("now", utc(now)).query(UUID.class).optional();
	}

	public void retireAll(UUID userId, Instant now) {
		jdbc.sql("UPDATE password_reset_token SET used_at = :now WHERE user_id = :user AND used_at IS NULL")
				.param("user", userId).param("now", utc(now)).update();
	}

	private static OffsetDateTime utc(Instant instant) {
		return OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
	}
}
