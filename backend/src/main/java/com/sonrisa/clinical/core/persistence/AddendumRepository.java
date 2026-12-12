package com.sonrisa.clinical.core.persistence;

import java.util.List;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import com.sonrisa.clinical.core.domain.ClinicalCommands.AddendumInput;
import com.sonrisa.clinical.core.domain.ClinicalViews.Addendum;

/** SQL access to addenda and to the target lookups that validate them. */
@Repository
public class AddendumRepository {

	private static final String SELECT = """
			SELECT a.id, a.target_type, a.target_id, a.reason, a.content, a.created_at,
			       u.id AS au_id, u.display_name AS au_name
			FROM clinical_addendum a JOIN app_user u ON u.id = a.created_by""";

	private final JdbcClient jdbc;

	AddendumRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	static List<Addendum> query(JdbcClient jdbc, UUID recordId, String targetType, UUID targetId) {
		StringBuilder sql = new StringBuilder(SELECT).append(" WHERE a.record_id = :r");
		if (targetType != null) {
			sql.append(" AND a.target_type = :t");
		}
		if (targetId != null) {
			sql.append(" AND a.target_id = :i");
		}
		sql.append(" ORDER BY a.created_at, a.id");
		var spec = jdbc.sql(sql.toString()).param("r", recordId);
		if (targetType != null) {
			spec = spec.param("t", targetType);
		}
		if (targetId != null) {
			spec = spec.param("i", targetId);
		}
		return spec.query((rs, n) -> new Addendum(Rows.uuid(rs, "id"), rs.getString("target_type"),
				Rows.uuid(rs, "target_id"), rs.getString("reason"), rs.getString("content"),
				Rows.instant(rs, "created_at"), Rows.author(rs, "au"))).list();
	}

	public List<Addendum> list(UUID recordId, String targetType, UUID targetId) {
		return query(jdbc, recordId, targetType, targetId);
	}

	public Addendum find(UUID recordId, UUID id) {
		return jdbc.sql(SELECT + " WHERE a.id = :id AND a.record_id = :r").param("id", id).param("r", recordId)
				.query((rs, n) -> new Addendum(Rows.uuid(rs, "id"), rs.getString("target_type"),
						Rows.uuid(rs, "target_id"), rs.getString("reason"), rs.getString("content"),
						Rows.instant(rs, "created_at"), Rows.author(rs, "au")))
				.single();
	}

	/** Whether the target of {@code type} exists inside this record. DIAGNOSIS and TREATMENT_PLAN are read only. */
	public boolean targetExists(UUID recordId, String type, UUID targetId) {
		String table = switch (type) {
			case "ENCOUNTER" -> "clinical_encounter";
			case "ANAMNESIS" -> "clinical_anamnesis";
			case "DIAGNOSIS" -> "clinical_diagnosis";
			case "TREATMENT_PLAN" -> "treatment_plan";
			default -> throw new IllegalArgumentException("Unknown target type");
		};
		return jdbc.sql("SELECT EXISTS (SELECT 1 FROM " + table + " WHERE id = :i AND record_id = :r)")
				.param("i", targetId).param("r", recordId).query(Boolean.class).single();
	}

	public boolean encounterClosed(UUID recordId, UUID encounterId) {
		return jdbc.sql("SELECT status = 'CLOSED' FROM clinical_encounter WHERE id = :i AND record_id = :r")
				.param("i", encounterId).param("r", recordId).query(Boolean.class).single();
	}

	public void insert(UUID id, UUID recordId, AddendumInput in, UUID by) {
		jdbc.sql("""
				INSERT INTO clinical_addendum (id, record_id, target_type, target_id, reason, content, created_by)
				VALUES (:id, :r, :t, :i, :reason, :c, :by)""")
				.param("id", id).param("r", recordId).param("t", in.targetType()).param("i", in.targetId())
				.param("reason", in.reason()).param("c", in.content()).param("by", by).update();
	}
}
