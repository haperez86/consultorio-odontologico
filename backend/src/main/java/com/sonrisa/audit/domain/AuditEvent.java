package com.sonrisa.audit.domain;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/** A stored audit row. */
public record AuditEvent(
		long id,
		Instant occurredAt,
		String eventType,
		String outcome,
		UUID actorUserId,
		String actorEmail,
		UUID targetUserId,
		String ipAddress,
		Map<String, Object> details) {
}
