package com.sonrisa.documents.rules;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** SQL access for the service/template matrix (V13 {@code procedure_document_rule}). Rules are never deleted. */
@Repository
class DocumentRuleRepository {

	record RuleRow(UUID id, UUID serviceId, String serviceName, UUID templateId, String templateCode, String templateName,
			boolean templateActive, String level, String condition, boolean active, boolean hasCurrentVersion) {
	}

	record TemplateRef(UUID id, boolean active, String docClass) {
	}

	record ServiceRef(UUID id, boolean active) {
	}

	/** A rule joined with the current version of its template, if any. */
	record ResolvedRule(UUID ruleId, UUID serviceId, UUID templateId, String templateCode, String templateName, String docClass,
			String level, String condition, UUID currentVersionId, Integer currentVersionNo, LocalDate validFrom,
			LocalDate validUntil) {
	}

	private static final String RULE_SELECT = """
			SELECT r.id, r.service_id, s.name AS service_name, r.template_id, t.code, t.name, t.active AS template_active,
			       r.level, r.condition, r.active,
			       EXISTS (SELECT 1 FROM document_template_version v WHERE v.template_id = t.id AND v.status = 'CURRENT') AS has_current
			FROM procedure_document_rule r
			JOIN document_template t ON t.id = r.template_id
			LEFT JOIN service s ON s.id = r.service_id
			""";

	private final JdbcClient jdbc;

	DocumentRuleRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	List<RuleRow> list(UUID serviceId, boolean onlyActive) {
		return jdbc.sql(RULE_SELECT + """
				WHERE (:serviceId::uuid IS NULL OR r.service_id = :serviceId)
				  AND (NOT :onlyActive OR r.active)
				ORDER BY s.name NULLS FIRST, t.code, r.condition
				""").param("serviceId", serviceId).param("onlyActive", onlyActive).query(RuleRepositoryMapper.ROW).list();
	}

	Optional<RuleRow> find(UUID id) {
		return jdbc.sql(RULE_SELECT + " WHERE r.id = :id").param("id", id).query(RuleRepositoryMapper.ROW).optional();
	}

	Optional<TemplateRef> template(UUID id) {
		return jdbc.sql("SELECT id, active, doc_class FROM document_template WHERE id = :id").param("id", id)
				.query((rs, n) -> new TemplateRef(rs.getObject("id", UUID.class), rs.getBoolean("active"),
						rs.getString("doc_class"))).optional();
	}

	/** True when an active rule ties this template to a different service (or to every service). */
	boolean tiedToAnotherService(UUID templateId, UUID serviceId) {
		return jdbc.sql("""
				SELECT EXISTS (SELECT 1 FROM procedure_document_rule
				               WHERE template_id = :t AND active AND service_id IS DISTINCT FROM :s)""")
				.param("t", templateId).param("s", serviceId).query(Boolean.class).single();
	}

	Optional<ServiceRef> service(UUID id) {
		return jdbc.sql("SELECT id, active FROM service WHERE id = :id").param("id", id)
				.query((rs, n) -> new ServiceRef(rs.getObject("id", UUID.class), rs.getBoolean("active"))).optional();
	}

	void insert(UUID id, UUID serviceId, UUID templateId, String level, String condition, UUID createdBy) {
		jdbc.sql("""
				INSERT INTO procedure_document_rule (id, service_id, template_id, level, condition, created_by)
				VALUES (:id, :serviceId, :templateId, :level, :condition, :createdBy)
				""").param("id", id).param("serviceId", serviceId, java.sql.Types.OTHER).param("templateId", templateId)
				.param("level", level).param("condition", condition).param("createdBy", createdBy).update();
	}

	int updateLevel(UUID id, String level) {
		return jdbc.sql("UPDATE procedure_document_rule SET level = :level, updated_at = now() WHERE id = :id")
				.param("level", level).param("id", id).update();
	}

	int setActive(UUID id, boolean active) {
		return jdbc.sql("UPDATE procedure_document_rule SET active = :active, updated_at = now() WHERE id = :id")
				.param("active", active).param("id", id).update();
	}

	Optional<LocalDate> birthDate(UUID patientId) {
		return jdbc.sql("SELECT birth_date FROM patient WHERE id = :id").param("id", patientId)
				.query((rs, n) -> rs.getObject("birth_date", LocalDate.class)).optional();
	}

	/** True/false when the latest anamnesis exists (any systemic condition typed), empty when none was ever recorded. */
	Optional<Boolean> hasSystemicCondition(UUID patientId) {
		return jdbc.sql("""
				SELECT cardinality(a.conditions) > 0
				FROM clinical_record r
				JOIN clinical_anamnesis a ON a.record_id = r.id
				WHERE r.patient_id = :id
				ORDER BY a.version DESC LIMIT 1
				""").param("id", patientId).query(Boolean.class).optional();
	}

	List<ResolvedRule> activeRulesFor(Collection<UUID> serviceIds) {
		return jdbc.sql("""
				SELECT r.id, r.service_id, r.template_id, t.code, t.name, t.doc_class, r.level, r.condition,
				       v.id AS version_id, v.version_no, v.valid_from, v.valid_until
				FROM procedure_document_rule r
				JOIN document_template t ON t.id = r.template_id AND t.active
				LEFT JOIN document_template_version v ON v.template_id = t.id AND v.status = 'CURRENT'
				WHERE r.active AND (r.service_id IS NULL OR r.service_id IN (:ids))
				ORDER BY t.code, r.condition, r.id
				""").param("ids", serviceIds).query((rs, n) -> new ResolvedRule(rs.getObject("id", UUID.class),
				rs.getObject("service_id", UUID.class), rs.getObject("template_id", UUID.class), rs.getString("code"),
				rs.getString("name"), rs.getString("doc_class"), rs.getString("level"), rs.getString("condition"),
				rs.getObject("version_id", UUID.class), (Integer) rs.getObject("version_no"),
				rs.getObject("valid_from", LocalDate.class), rs.getObject("valid_until", LocalDate.class))).list();
	}

	record EncounterService(UUID id, String name) {
	}

	/** Services attended in an encounter: those of its plan items and of the appointment it came from. */
	List<EncounterService> encounterServices(UUID encounterId) {
		return jdbc.sql("""
				SELECT s.id, s.name FROM service s WHERE s.id IN (
				    SELECT ti.service_id FROM encounter_procedure p JOIN treatment_item ti ON ti.id = p.treatment_item_id
				    WHERE p.encounter_id = :e
				    UNION SELECT a.service_id FROM clinical_encounter e JOIN appointment a ON a.id = e.appointment_id
				    WHERE e.id = :e)
				ORDER BY s.name, s.id""").param("e", encounterId)
				.query((rs, n) -> new EncounterService(rs.getObject("id", UUID.class), rs.getString("name"))).list();
	}

	/** Whether some procedure of the encounter cannot be traced to a service. */
	boolean hasProcedureWithoutService(UUID encounterId) {
		return jdbc.sql("""
				SELECT EXISTS (SELECT 1 FROM encounter_procedure p
				LEFT JOIN treatment_item ti ON ti.id = p.treatment_item_id
				WHERE p.encounter_id = :e AND ti.service_id IS NULL)""").param("e", encounterId).query(Boolean.class).single();
	}

	Set<UUID> signedTemplates(UUID patientId) {
		return Set.copyOf(jdbc.sql("""
				SELECT DISTINCT v.template_id FROM patient_document d
				JOIN document_template_version v ON v.id = d.template_version_id
				WHERE d.patient_id = :p AND d.status = 'FIRMADO'""").param("p", patientId).query(UUID.class).list());
	}

	/** Names of the requested services that exist, to reject unknown ids before resolving. */
	List<UUID> existingServices(Collection<UUID> ids) {
		return jdbc.sql("SELECT id FROM service WHERE id IN (:ids)").param("ids", ids).query(UUID.class).list();
	}

	private static final class RuleRepositoryMapper {
		static final org.springframework.jdbc.core.RowMapper<RuleRow> ROW = (rs, n) -> new RuleRow(
				rs.getObject("id", UUID.class), rs.getObject("service_id", UUID.class), rs.getString("service_name"),
				rs.getObject("template_id", UUID.class), rs.getString("code"), rs.getString("name"),
				rs.getBoolean("template_active"), rs.getString("level"), rs.getString("condition"), rs.getBoolean("active"),
				rs.getBoolean("has_current"));
	}
}
