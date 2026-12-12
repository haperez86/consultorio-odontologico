package com.sonrisa.clinical.visual.persistence;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import com.sonrisa.clinical.visual.domain.Author;
import com.sonrisa.clinical.visual.domain.TimelineItem;

/**
 * Read-only union of every dated clinical entry of one record. Titles are built here from codes, catalog names and
 * version numbers only: free clinical text never reaches the timeline.
 */
@Repository
public class TimelineRepository {

	public static final List<String> TYPES = List.of("ENCOUNTER", "ANAMNESIS", "DIAGNOSIS", "FINDING", "PLAN",
			"PLAN_EVENT", "ADDENDUM", "ALLERGY", "MEDICATION");

	private static final String PLAN_STATUS_WORD = """
			CASE %s WHEN 'EN_CURSO' THEN 'en curso' WHEN 'COMPLETADO' THEN 'completado'
			            WHEN 'CANCELADO' THEN 'cancelado' ELSE 'propuesto' END""";

	private static final String UNION = """
			SELECT 'ENCOUNTER' AS type, COALESCE(e.closed_at, e.started_at) AS occurred_at,
			       e.professional_id AS author_id, u.display_name AS author_name,
			       CASE WHEN e.status = 'CLOSED' THEN 'Evolución cerrada' ELSE 'Atención en curso' END AS title,
			       'ENCOUNTER' AS ref_type, e.id AS ref_id, e.id AS encounter_id
			FROM clinical_encounter e JOIN app_user u ON u.id = e.professional_id WHERE e.record_id = :recordId
			UNION ALL
			SELECT 'ANAMNESIS', a.created_at, a.created_by, u.display_name, 'Anamnesis v' || a.version,
			       'ANAMNESIS', a.id, a.encounter_id
			FROM clinical_anamnesis a JOIN app_user u ON u.id = a.created_by WHERE a.record_id = :recordId
			UNION ALL
			SELECT 'DIAGNOSIS', d.created_at, d.created_by, u.display_name,
			       CASE WHEN d.supersedes_id IS NULL THEN 'Diagnóstico registrado'
			            WHEN d.status = 'RESOLVED' THEN 'Diagnóstico resuelto' ELSE 'Diagnóstico revisado' END,
			       'DIAGNOSIS', d.id, d.encounter_id
			FROM clinical_diagnosis d JOIN app_user u ON u.id = d.created_by WHERE d.record_id = :recordId
			UNION ALL
			SELECT 'FINDING', f.created_at, f.created_by, u.display_name,
			       'Hallazgo: ' || c.name || ' pieza ' || f.tooth_code || COALESCE(' (' || f.surface::text || ')', ''),
			       'FINDING', f.id, f.encounter_id
			FROM tooth_finding f JOIN tooth_condition c ON c.code = f.condition_code
			JOIN app_user u ON u.id = f.created_by WHERE f.record_id = :recordId
			UNION ALL
			SELECT 'PLAN', p.created_at, p.created_by, u.display_name, 'Plan de tratamiento creado',
			       'PLAN', p.id, NULL::uuid
			FROM treatment_plan p JOIN app_user u ON u.id = p.created_by WHERE p.record_id = :recordId
			UNION ALL
			SELECT 'PLAN_EVENT', te.occurred_at, te.actor_user_id, u.display_name,
			       CASE te.event_type
			            WHEN 'PLAN_UPDATED' THEN 'Plan de tratamiento actualizado'
			            WHEN 'PLAN_STATUS' THEN 'Plan de tratamiento ' || %s
			            WHEN 'ITEM_ADDED' THEN 'Ítem de plan agregado'
			            WHEN 'ITEM_UPDATED' THEN 'Ítem de plan actualizado'
			            ELSE 'Ítem de plan ' || %s END,
			       'PLAN_EVENT', te.id, te.encounter_id
			FROM treatment_event te JOIN app_user u ON u.id = te.actor_user_id
			JOIN treatment_plan tp ON tp.id = te.plan_id
			WHERE te.record_id = :recordId AND te.event_type <> 'PLAN_CREATED'
			  AND NOT (te.event_type = 'ITEM_ADDED' AND te.occurred_at = tp.created_at)
			UNION ALL
			SELECT 'ADDENDUM', ad.created_at, ad.created_by, u.display_name,
			       'Adenda a ' || CASE ad.target_type WHEN 'ENCOUNTER' THEN 'evolución' WHEN 'ANAMNESIS' THEN 'anamnesis'
			            WHEN 'DIAGNOSIS' THEN 'diagnóstico' ELSE 'plan de tratamiento' END,
			       'ADDENDUM', ad.id, CASE WHEN ad.target_type = 'ENCOUNTER' THEN ad.target_id END
			FROM clinical_addendum ad JOIN app_user u ON u.id = ad.created_by WHERE ad.record_id = :recordId
			UNION ALL
			SELECT 'ALLERGY', al.created_at, al.created_by, u.display_name, 'Alergia registrada',
			       'ALLERGY', al.id, NULL::uuid
			FROM clinical_allergy al JOIN app_user u ON u.id = al.created_by WHERE al.record_id = :recordId
			UNION ALL
			SELECT 'ALLERGY', al.ended_at, al.ended_by, u.display_name, 'Alergia finalizada',
			       'ALLERGY', al.id, NULL::uuid
			FROM clinical_allergy al JOIN app_user u ON u.id = al.ended_by
			WHERE al.record_id = :recordId AND al.ended_at IS NOT NULL
			UNION ALL
			SELECT 'MEDICATION', m.created_at, m.created_by, u.display_name, 'Medicamento registrado',
			       'MEDICATION', m.id, NULL::uuid
			FROM clinical_medication m JOIN app_user u ON u.id = m.created_by WHERE m.record_id = :recordId
			UNION ALL
			SELECT 'MEDICATION', m.ended_at, m.ended_by, u.display_name, 'Medicamento finalizado',
			       'MEDICATION', m.id, NULL::uuid
			FROM clinical_medication m JOIN app_user u ON u.id = m.ended_by
			WHERE m.record_id = :recordId AND m.ended_at IS NOT NULL""".formatted(
					PLAN_STATUS_WORD.formatted("te.to_status"), PLAN_STATUS_WORD.formatted("te.to_status"));

	private final JdbcClient jdbc;

	TimelineRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	public long count(UUID recordId, List<String> types) {
		return jdbc.sql("WITH t AS (" + UNION + ") SELECT count(*) FROM t WHERE type IN (:types)")
				.param("recordId", recordId).param("types", types).query(Long.class).single();
	}

	/** Most recent first, with a deterministic tie-break. */
	public List<TimelineItem> page(UUID recordId, List<String> types, int limit, long offset) {
		return jdbc.sql("WITH t AS (" + UNION + """
				) SELECT * FROM t WHERE type IN (:types)
				ORDER BY occurred_at DESC, type, ref_id LIMIT :limit OFFSET :offset""")
				.param("recordId", recordId).param("types", types).param("limit", limit).param("offset", offset)
				.query((rs, n) -> new TimelineItem(rs.getString("type"),
						rs.getObject("occurred_at", OffsetDateTime.class).toInstant(),
						new Author(rs.getObject("author_id", UUID.class), rs.getString("author_name")),
						rs.getString("title"), rs.getString("ref_type"), rs.getObject("ref_id", UUID.class),
						rs.getObject("encounter_id", UUID.class)))
				.list();
	}
}
