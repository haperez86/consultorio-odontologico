package com.sonrisa.finance.shared;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import com.sonrisa.audit.domain.AuditEventType;
import com.sonrisa.identity.domain.SonrisaUserDetails;

/**
 * Shared idempotency rules of the operations that carry an idempotency key (payments, work orders, expenses, lab payments).
 * <ul>
 * <li>{@link #lock}: a transaction-scoped advisory lock per (scope, key), taken before looking the key up, so two simultaneous requests
 * with the same key run one after the other: the second one sees the committed row of the first and compares its content.</li>
 * <li>Same key and same content: the caller returns the original result. Same key and different content: {@link #mismatch} answers
 * 409 {@code IDEMPOTENCY_MISMATCH} and audits a FAILURE; nothing is created and the original is untouched.</li>
 * </ul>
 * The comparison is made against what is already stored (no extra column), over canonical values: amounts by value (never by scale),
 * text normalized as it is stored, allocations as a set keyed by target.
 */
@Component
public class IdempotencyGuard {

	public static final String CODE = "IDEMPOTENCY_MISMATCH";

	private final JdbcClient jdbc;
	private final FinanceAudit audit;

	IdempotencyGuard(JdbcClient jdbc, FinanceAudit audit) {
		this.jdbc = jdbc;
		this.audit = audit;
	}

	/** Serializes the requests of one (scope, owner, key) until the current transaction ends. */
	public void lock(String scope, UUID owner, String key) {
		String lockKey = scope + ":" + (owner == null ? "-" : owner) + ":" + key;
		jdbc.sql("SELECT pg_advisory_xact_lock(hashtextextended(:k, 7))").param("k", lockKey).query((rs, n) -> 1).list();
	}

	/** The 409 to throw; the attempt is audited as FAILURE (identifiers only, never the content of the request). */
	public FinanceException mismatch(SonrisaUserDetails actor, AuditEventType type, UUID existingId, Map<String, Object> details) {
		Map<String, Object> failure = new LinkedHashMap<>(details);
		failure.put("code", CODE);
		failure.put("existingId", existingId.toString());
		audit.failure(type, actor, failure);
		return new FinanceException(HttpStatus.CONFLICT, CODE,
				"La clave de idempotencia ya se usó con un contenido distinto. Use una clave nueva para una operación distinta.");
	}

	/** Equality of amounts by value: 100 and 100.00 are the same amount. */
	public static boolean same(BigDecimal a, BigDecimal b) {
		return a == null ? b == null : b != null && a.compareTo(b) == 0;
	}

	/** Instants compare at the precision the database stores (microseconds). */
	public static boolean same(Instant a, Instant b) {
		return a == null ? b == null : b != null && a.truncatedTo(ChronoUnit.MICROS).equals(b.truncatedTo(ChronoUnit.MICROS));
	}
}
