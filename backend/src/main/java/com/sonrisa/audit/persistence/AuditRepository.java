package com.sonrisa.audit.persistence;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import com.sonrisa.audit.domain.AuditEvent;

@Repository
public class AuditRepository {

	private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {
	};

	private final JdbcClient jdbc;
	private final JsonMapper jsonMapper;

	AuditRepository(JdbcClient jdbc, JsonMapper jsonMapper) {
		this.jdbc = jdbc;
		this.jsonMapper = jsonMapper;
	}

	public void insert(String eventType, String outcome, UUID actorUserId, String actorEmail, UUID targetUserId,
			String ipAddress, String userAgent, String detailsJson) {
		jdbc.sql("""
				INSERT INTO audit_event
				    (event_type, outcome, actor_user_id, actor_email, target_user_id, ip_address, user_agent, details)
				VALUES
				    (:type, :outcome, :actorId, :actorEmail, :targetId, :ip, :ua, CAST(:details AS jsonb))
				""")
				.param("type", eventType)
				.param("outcome", outcome)
				.param("actorId", actorUserId)
				.param("actorEmail", actorEmail)
				.param("targetId", targetUserId)
				.param("ip", ipAddress)
				.param("ua", userAgent)
				.param("details", detailsJson)
				.update();
	}

	public List<AuditEvent> search(Filter filter, int limit, long offset) {
		Map<String, Object> params = new HashMap<>();
		String where = where(filter, params);
		params.put("limit", limit);
		params.put("offset", offset);
		return jdbc.sql("""
				SELECT id, occurred_at, event_type, outcome, actor_user_id, actor_email, target_user_id,
				       ip_address, CAST(details AS text) AS details
				FROM audit_event
				""" + where + " ORDER BY occurred_at DESC, id DESC LIMIT :limit OFFSET :offset")
				.params(params)
				.query(this::mapRow)
				.list();
	}

	public long count(Filter filter) {
		Map<String, Object> params = new HashMap<>();
		String where = where(filter, params);
		return jdbc.sql("SELECT count(*) FROM audit_event" + where)
				.params(params)
				.query(Long.class)
				.single();
	}

	private static String where(Filter filter, Map<String, Object> params) {
		StringBuilder sql = new StringBuilder(" WHERE 1 = 1");
		if (filter.eventType() != null) {
			sql.append(" AND event_type = :eventType");
			params.put("eventType", filter.eventType());
		}
		if (filter.actor() != null && !filter.actor().isBlank()) {
			sql.append(" AND lower(actor_email) LIKE :actor ESCAPE '\\'");
			params.put("actor", "%" + escapeLike(filter.actor().trim().toLowerCase()) + "%");
		}
		if (filter.from() != null) {
			sql.append(" AND occurred_at >= :from");
			params.put("from", OffsetDateTime.ofInstant(filter.from(), ZoneOffset.UTC));
		}
		if (filter.to() != null) {
			sql.append(" AND occurred_at < :to");
			params.put("to", OffsetDateTime.ofInstant(filter.to(), ZoneOffset.UTC));
		}
		return sql.toString();
	}

	private static String escapeLike(String value) {
		return value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
	}

	private AuditEvent mapRow(ResultSet rs, int rowNum) throws SQLException {
		return new AuditEvent(
				rs.getLong("id"),
				rs.getObject("occurred_at", OffsetDateTime.class).toInstant(),
				rs.getString("event_type"),
				rs.getString("outcome"),
				rs.getObject("actor_user_id", UUID.class),
				rs.getString("actor_email"),
				rs.getObject("target_user_id", UUID.class),
				rs.getString("ip_address"),
				jsonMapper.readValue(rs.getString("details"), MAP_TYPE));
	}

	/** Search criteria; every field is optional. */
	public record Filter(String eventType, String actor, Instant from, Instant to) {
	}
}
