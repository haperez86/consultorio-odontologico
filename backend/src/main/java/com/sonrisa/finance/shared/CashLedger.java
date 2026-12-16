package com.sonrisa.finance.shared;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * Writes the single cash movement of an origin (S11): {@code UNIQUE (origin_type, origin_id)} and a deferred trigger guarantee that every
 * expense, lab payment and void has exactly one matching movement. Always called in the same transaction as the origin row.
 */
@Component
public class CashLedger {

	private final JdbcClient jdbc;

	CashLedger(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	public void insert(String direction, String originType, UUID originId, BigDecimal amount, UUID methodId, Instant occurredAt, UUID actor) {
		jdbc.sql("""
				INSERT INTO cash_movement (id, direction, origin_type, origin_id, amount, method_id, occurred_at, created_by)
				VALUES (:id, :direction, :type, :origin, :amount, :method, :at, :by)""")
				.param("id", UUID.randomUUID()).param("direction", direction).param("type", originType).param("origin", originId)
				.param("amount", amount).param("method", methodId).param("at", OffsetDateTime.ofInstant(occurredAt, ZoneOffset.UTC))
				.param("by", actor).update();
	}
}
