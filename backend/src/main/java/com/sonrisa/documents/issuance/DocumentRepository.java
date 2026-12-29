package com.sonrisa.documents.issuance;

import java.sql.Types;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** SQL access to issued documents and their signing records (V14/V15). The database enforces the invariants. */
@Repository
class DocumentRepository {

	record DocRow(UUID id, UUID patientId, UUID recordId, UUID encounterId, UUID treatmentItemId, UUID templateVersionId,
			UUID documentSetId, String status, String fieldValuesJson, UUID createdBy, OffsetDateTime createdAt, UUID issuedBy,
			OffsetDateTime issuedAt, UUID unsignedFileId, String unsignedSha, UUID finalFileId, String finalSha,
			OffsetDateTime completedAt, OffsetDateTime annulledAt, String annulReason) {

		DocRow withFieldValuesJson(String json) {
			return new DocRow(id, patientId, recordId, encounterId, treatmentItemId, templateVersionId, documentSetId, status, json,
					createdBy, createdAt, issuedBy, issuedAt, unsignedFileId, unsignedSha, finalFileId, finalSha, completedAt, annulledAt,
					annulReason);
		}
	}

	record VersionInfo(UUID id, UUID templateId, String templateCode, String templateName, boolean templateActive, int versionNo,
			String status, LocalDate validFrom, LocalDate validUntil, String contentJson, UUID originalFileId) {
	}

	record RoleDef(String role, boolean required, int position) {
	}

	record FieldDef(String key, String label, String type, boolean required, String source, String optionsJson) {
	}

	record PatientInfo(UUID id, String firstName, String lastName, String documentType, String documentNumber, LocalDate birthDate,
			String phone, String address, String sex) {
	}

	record RepresentativeInfo(UUID id, UUID patientId, String fullName, String documentType, String documentNumber,
			String relationship, boolean active, LocalDate validFrom, LocalDate validUntil) {
	}

	record UserInfo(UUID id, String username, String displayName, boolean enabled, boolean canSign) {
	}

	record ParticipantRow(UUID id, UUID documentId, String role, String fullName, String documentType, String documentNumber,
			String relationship, UUID representativeId, UUID userId, boolean required, int position, String status,
			OffsetDateTime decidedAt) {
	}

	record EvidenceRow(UUID id, UUID participantId, String method, String actingAs, String signerName, String identityVerification,
			String documentSha256, UUID strokeFileId, String strokeSha256, OffsetDateTime signedAt) {
	}

	record LinkRow(UUID id, UUID documentId, UUID participantId, String otpHash, int otpAttempts, int maxAttempts, String status,
			UUID createdBy, OffsetDateTime expiresAt) {
	}

	record EventRow(UUID id, UUID participantId, String type, UUID actorUserId, String detailJson, OffsetDateTime occurredAt) {
	}

	record DecisionRow(UUID id, UUID participantId, String key, String decision, OffsetDateTime decidedAt, UUID replacesId,
			String reason) {
	}

	record SessionRowData(UUID id, LocalDate sessionDate, String procedure, Short toothCode, String wireText, UUID professionalId,
			UUID encounterId, UUID signatureFileId, UUID correctsId, String correctionReason, OffsetDateTime createdAt) {
	}

	private static final String DOC_COLUMNS = """
			id, patient_id, record_id, encounter_id, treatment_item_id, template_version_id, document_set_id, status,
			field_values::text AS field_values, created_by, created_at, issued_by, issued_at, unsigned_pdf_file_id,
			unsigned_pdf_sha256, final_pdf_file_id, final_pdf_sha256, completed_at, annulled_at, annul_reason""";

	private static final RowMapper<DocRow> DOC = (rs, n) -> new DocRow(rs.getObject("id", UUID.class),
			rs.getObject("patient_id", UUID.class), rs.getObject("record_id", UUID.class), rs.getObject("encounter_id", UUID.class),
			rs.getObject("treatment_item_id", UUID.class), rs.getObject("template_version_id", UUID.class),
			rs.getObject("document_set_id", UUID.class), rs.getString("status"), rs.getString("field_values"),
			rs.getObject("created_by", UUID.class), rs.getObject("created_at", OffsetDateTime.class),
			rs.getObject("issued_by", UUID.class), rs.getObject("issued_at", OffsetDateTime.class),
			rs.getObject("unsigned_pdf_file_id", UUID.class), rs.getString("unsigned_pdf_sha256"),
			rs.getObject("final_pdf_file_id", UUID.class), rs.getString("final_pdf_sha256"),
			rs.getObject("completed_at", OffsetDateTime.class), rs.getObject("annulled_at", OffsetDateTime.class),
			rs.getString("annul_reason"));

	private static final RowMapper<ParticipantRow> PARTICIPANT = (rs, n) -> new ParticipantRow(rs.getObject("id", UUID.class),
			rs.getObject("document_id", UUID.class), rs.getString("role"), rs.getString("full_name"), rs.getString("document_type"),
			rs.getString("document_number"), rs.getString("relationship"), rs.getObject("representative_id", UUID.class),
			rs.getObject("user_id", UUID.class), rs.getBoolean("required"), rs.getInt("position"), rs.getString("status"),
			rs.getObject("decided_at", OffsetDateTime.class));

	private static final RowMapper<LinkRow> LINK = (rs, n) -> new LinkRow(rs.getObject("id", UUID.class),
			rs.getObject("document_id", UUID.class), rs.getObject("participant_id", UUID.class), rs.getString("otp_hash"),
			rs.getInt("otp_attempts"), rs.getInt("max_attempts"), rs.getString("status"), rs.getObject("created_by", UUID.class),
			rs.getObject("expires_at", OffsetDateTime.class));

	private final JdbcClient jdbc;

	DocumentRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	// ---- documents -------------------------------------------------------------------------------------------------

	record FileMeta(String sha256, long sizeBytes, boolean deleted) {
	}

	record VersionHashes(String originalSha256, String contentSha256) {
	}

	/** What the file registry holds about a file, read directly: verification compares it with the document's own hashes. */
	Optional<FileMeta> fileMeta(UUID fileId) {
		return jdbc.sql("SELECT sha256, size_bytes, deleted_at IS NOT NULL AS deleted FROM stored_file WHERE id = :id").param("id", fileId)
				.query((rs, n) -> new FileMeta(rs.getString("sha256"), rs.getLong("size_bytes"), rs.getBoolean("deleted"))).optional();
	}

	Optional<VersionHashes> versionHashes(UUID versionId) {
		return jdbc.sql("SELECT original_sha256, content_sha256 FROM document_template_version WHERE id = :id").param("id", versionId)
				.query((rs, n) -> new VersionHashes(rs.getString("original_sha256"), rs.getString("content_sha256"))).optional();
	}

	Optional<DocRow> find(UUID id) {
		return jdbc.sql("SELECT " + DOC_COLUMNS + " FROM patient_document WHERE id = :id").param("id", id).query(DOC).optional();
	}

	/** Serializes every change to one document: concurrent signers and issuers queue here. */
	Optional<DocRow> lock(UUID id) {
		return jdbc.sql("SELECT " + DOC_COLUMNS + " FROM patient_document WHERE id = :id FOR UPDATE").param("id", id).query(DOC)
				.optional();
	}

	List<DocRow> listByPatient(UUID patientId) {
		return jdbc.sql("SELECT " + DOC_COLUMNS + " FROM patient_document WHERE patient_id = :p ORDER BY created_at DESC, id")
				.param("p", patientId).query(DOC).list();
	}

	void insertDraft(UUID id, UUID patientId, UUID recordId, UUID encounterId, UUID treatmentItemId, UUID versionId, UUID setId,
			String fieldValuesJson, UUID createdBy) {
		jdbc.sql("""
				INSERT INTO patient_document (id, patient_id, record_id, encounter_id, treatment_item_id, template_version_id,
				                              document_set_id, created_by)
				VALUES (:id, :patient, :record, :encounter, :item, :version, :setId, :by)
				""").param("id", id).param("patient", patientId).param("record", recordId, Types.OTHER)
				.param("encounter", encounterId, Types.OTHER).param("item", treatmentItemId, Types.OTHER)
				.param("version", versionId).param("setId", setId, Types.OTHER).param("by", createdBy).update();
		updateFieldValues(id, fieldValuesJson);
	}

	void updateFieldValues(UUID id, String json) {
		jdbc.sql("UPDATE patient_document SET field_values = CAST(:v AS jsonb), version = version + 1 WHERE id = :id")
				.param("v", json).param("id", id).update();
	}

	void issue(UUID id, UUID by, UUID pdfFileId, String pdfSha, String fieldmapSha, String basePdfSha) {
		jdbc.sql("""
				UPDATE patient_document SET status = 'PENDIENTE_FIRMA', issued_by = :by, issued_at = now(),
				       unsigned_pdf_file_id = :f, unsigned_pdf_sha256 = :h, fieldmap_sha256 = :m, base_pdf_sha256 = :b,
				       version = version + 1 WHERE id = :id
				""").param("by", by).param("f", pdfFileId).param("h", pdfSha).param("m", fieldmapSha).param("b", basePdfSha)
				.param("id", id).update();
	}

	/** The registered filled copy of a document (V19); absent for documents issued before V19 and for structured formats. */
	record FilledCopy(UUID documentId, UUID templateVersionId, UUID fileId, String sha256, String fieldmapSha256, String basePdfSha256) {
	}

	void insertFilledCopy(UUID documentId, UUID versionId, UUID fileId, String sha, String fieldmapSha, String basePdfSha, UUID by) {
		jdbc.sql("""
				INSERT INTO document_filled_copy (document_id, template_version_id, file_id, sha256, fieldmap_sha256, base_pdf_sha256, created_by)
				VALUES (:d, :v, :f, :h, :m, :b, :u)
				""").param("d", documentId).param("v", versionId).param("f", fileId).param("h", sha).param("m", fieldmapSha).param("b", basePdfSha)
				.param("u", by).update();
	}

	Optional<FilledCopy> filledCopy(UUID documentId) {
		return jdbc.sql("SELECT document_id, template_version_id, file_id, sha256, fieldmap_sha256, base_pdf_sha256 FROM document_filled_copy WHERE document_id = :d")
				.param("d", documentId).query((rs, n) -> new FilledCopy(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getObject(3, UUID.class),
						rs.getString(4), rs.getString(5), rs.getString(6))).optional();
	}

	/** What the document was issued with (V18); both null for documents issued before it and for structured formats. */
	record FrozenAssets(String fieldmapSha256, String basePdfSha256) {
	}

	FrozenAssets frozenAssets(UUID id) {
		return jdbc.sql("SELECT fieldmap_sha256, base_pdf_sha256 FROM patient_document WHERE id = :id").param("id", id)
				.query((rs, n) -> new FrozenAssets(rs.getString(1), rs.getString(2))).optional().orElse(new FrozenAssets(null, null));
	}

	void setStatus(UUID id, String status) {
		jdbc.sql("UPDATE patient_document SET status = :s, version = version + 1 WHERE id = :id").param("s", status).param("id", id)
				.update();
	}

	void complete(UUID id, UUID finalFileId, String finalSha) {
		jdbc.sql("""
				UPDATE patient_document SET status = 'FIRMADO', final_pdf_file_id = :f, final_pdf_sha256 = :h,
				       completed_at = now(), version = version + 1 WHERE id = :id
				""").param("f", finalFileId).param("h", finalSha).param("id", id).update();
	}

	void annul(UUID id, UUID by, String reason) {
		jdbc.sql("""
				UPDATE patient_document SET status = 'ANULADO', annulled_by = :by, annulled_at = now(), annul_reason = :r,
				       version = version + 1 WHERE id = :id
				""").param("by", by).param("r", reason).param("id", id).update();
	}

	// ---- template info ---------------------------------------------------------------------------------------------

	Optional<VersionInfo> version(UUID versionId) {
		return jdbc.sql("""
				SELECT v.id, v.template_id, t.code, t.name, t.active, v.version_no, v.status, v.valid_from, v.valid_until,
				       v.content::text AS content, v.original_file_id
				  FROM document_template_version v JOIN document_template t ON t.id = v.template_id WHERE v.id = :id
				""").param("id", versionId).query((rs, n) -> new VersionInfo(rs.getObject("id", UUID.class),
				rs.getObject("template_id", UUID.class), rs.getString("code"), rs.getString("name"), rs.getBoolean("active"),
				rs.getInt("version_no"), rs.getString("status"), rs.getObject("valid_from", LocalDate.class),
				rs.getObject("valid_until", LocalDate.class), rs.getString("content"),
				rs.getObject("original_file_id", UUID.class))).optional();
	}

	Optional<UUID> currentVersionId(UUID templateId) {
		return jdbc.sql("SELECT id FROM document_template_version WHERE template_id = :t AND status = 'CURRENT'")
				.param("t", templateId).query(UUID.class).optional();
	}

	List<RoleDef> roles(UUID versionId) {
		return jdbc.sql("SELECT role, required, position FROM document_template_role WHERE version_id = :v ORDER BY position")
				.param("v", versionId).query((rs, n) -> new RoleDef(rs.getString("role"), rs.getBoolean("required"),
						rs.getInt("position"))).list();
	}

	List<FieldDef> fields(UUID versionId) {
		return jdbc.sql("""
				SELECT field_key, label, field_type, required, source, options::text AS options
				  FROM document_template_field WHERE version_id = :v ORDER BY position, field_key
				""").param("v", versionId).query((rs, n) -> new FieldDef(rs.getString("field_key"), rs.getString("label"),
				rs.getString("field_type"), rs.getBoolean("required"), rs.getString("source"), rs.getString("options"))).list();
	}

	// ---- people ----------------------------------------------------------------------------------------------------

	Optional<PatientInfo> patient(UUID id) {
		return jdbc.sql("""
				SELECT id, first_name, last_name, document_type, document_number, birth_date, phone, address, sex FROM patient WHERE id = :id
				""").param("id", id).query((rs, n) -> new PatientInfo(rs.getObject("id", UUID.class), rs.getString("first_name"),
				rs.getString("last_name"), rs.getString("document_type"), rs.getString("document_number"),
				rs.getObject("birth_date", LocalDate.class), rs.getString("phone"), rs.getString("address"), rs.getString("sex"))).optional();
	}

	Optional<RepresentativeInfo> representative(UUID id) {
		return jdbc.sql("""
				SELECT id, patient_id, full_name, document_type, document_number, relationship, active, valid_from, valid_until
				  FROM patient_representative WHERE id = :id
				""").param("id", id).query((rs, n) -> new RepresentativeInfo(rs.getObject("id", UUID.class),
				rs.getObject("patient_id", UUID.class), rs.getString("full_name"), rs.getString("document_type"),
				rs.getString("document_number"), rs.getString("relationship"), rs.getBoolean("active"),
				rs.getObject("valid_from", LocalDate.class), rs.getObject("valid_until", LocalDate.class))).optional();
	}

	Optional<UserInfo> user(UUID id) {
		return jdbc.sql("""
				SELECT u.id, u.username, u.display_name, u.enabled,
				       EXISTS (SELECT 1 FROM app_user_role ur JOIN app_role_permission rp ON rp.role_code = ur.role_code
				                WHERE ur.user_id = u.id AND rp.permission_code = 'document:sign') AS can_sign
				  FROM app_user u WHERE u.id = :id
				""").param("id", id).query((rs, n) -> new UserInfo(rs.getObject("id", UUID.class), rs.getString("username"),
				rs.getString("display_name"), rs.getBoolean("enabled"), rs.getBoolean("can_sign"))).optional();
	}

	Optional<UUID> recordOf(UUID patientId) {
		return jdbc.sql("SELECT id FROM clinical_record WHERE patient_id = :p").param("p", patientId).query(UUID.class).optional();
	}

	/** The permanent number of the patient's clinical record; empty when there is no record or it has no number yet. */
	Optional<String> recordNumberOf(UUID patientId) {
		return jdbc.sql("SELECT record_number FROM clinical_record WHERE patient_id = :p AND record_number IS NOT NULL")
				.param("p", patientId).query(String.class).optional();
	}

	boolean encounterBelongsTo(UUID encounterId, UUID recordId) {
		return jdbc.sql("SELECT EXISTS (SELECT 1 FROM clinical_encounter WHERE id = :e AND record_id = :r)")
				.param("e", encounterId).param("r", recordId).query(Boolean.class).single();
	}

	/** Service of a treatment item of the given record, empty when the item is not there; the service may be null. */
	Optional<Optional<UUID>> treatmentItemService(UUID itemId, UUID recordId) {
		return jdbc.sql("SELECT service_id FROM treatment_item WHERE id = :i AND record_id = :r").param("i", itemId)
				.param("r", recordId).query((rs, n) -> Optional.ofNullable(rs.getObject("service_id", UUID.class))).optional();
	}

	/** Status of a treatment item and of its plan, empty when the item is not part of the given record (V23). */
	record ItemStatus(String item, String plan) {
	}

	Optional<ItemStatus> itemStatus(UUID itemId, UUID recordId) {
		return jdbc.sql("""
				SELECT ti.status AS item_status, tp.status AS plan_status
				  FROM treatment_item ti JOIN treatment_plan tp ON tp.id = ti.plan_id AND tp.record_id = ti.record_id
				 WHERE ti.id = :i AND ti.record_id = :r
				""").param("i", itemId).param("r", recordId)
				.query((rs, n) -> new ItemStatus(rs.getString("item_status"), rs.getString("plan_status"))).optional();
	}

	String templateDocClass(UUID templateId) {
		return jdbc.sql("SELECT doc_class FROM document_template WHERE id = :t").param("t", templateId).query(String.class).optional()
				.orElse(null);
	}

	// ---- clinical data that can be suggested (never written automatically) -----------------------------------------

	record ItemContext(String description, Short toothCode, String surface, String planTitle, String objective) {
	}

	Optional<ItemContext> itemContext(UUID itemId, UUID recordId) {
		return jdbc.sql("""
				SELECT ti.description, ti.tooth_code, ti.surface, tp.title, tp.objective
				  FROM treatment_item ti JOIN treatment_plan tp ON tp.id = ti.plan_id AND tp.record_id = ti.record_id
				 WHERE ti.id = :i AND ti.record_id = :r
				""").param("i", itemId).param("r", recordId).query((rs, n) -> new ItemContext(rs.getString("description"),
				rs.getObject("tooth_code") == null ? null : Short.valueOf(rs.getShort("tooth_code")), rs.getString("surface"), rs.getString("title"), rs.getString("objective"))).optional();
	}

	/** Current (not superseded) active diagnoses of the record, for one tooth plus the general ones when a tooth is given. */
	List<String> activeDiagnoses(UUID recordId, Short toothCode) {
		String sql = """
				SELECT d.description FROM clinical_diagnosis d
				 WHERE d.record_id = :r AND d.status = 'ACTIVE'
				   AND NOT EXISTS (SELECT 1 FROM clinical_diagnosis x WHERE x.supersedes_id = d.id)
				""" + (toothCode == null ? "" : " AND (d.tooth_code = :t OR d.tooth_code IS NULL)") + " ORDER BY d.created_at";
		var spec = jdbc.sql(sql).param("r", recordId);
		if (toothCode != null) {
			spec = spec.param("t", toothCode);
		}
		return spec.query(String.class).list();
	}

	// ---- participants ----------------------------------------------------------------------------------------------

	void insertParticipant(UUID id, UUID documentId, String role, String fullName, String documentType, String documentNumber,
			String relationship, UUID representativeId, UUID userId, boolean required, int position) {
		jdbc.sql("""
				INSERT INTO document_participant (id, document_id, role, full_name, document_type, document_number, relationship,
				                                  representative_id, user_id, required, position)
				VALUES (:id, :doc, :role, :name, :dt, :dn, :rel, :rep, :user, :req, :pos)
				""").param("id", id).param("doc", documentId).param("role", role).param("name", fullName)
				.param("dt", documentType, Types.VARCHAR).param("dn", documentNumber, Types.VARCHAR)
				.param("rel", relationship, Types.VARCHAR).param("rep", representativeId, Types.OTHER)
				.param("user", userId, Types.OTHER).param("req", required).param("pos", position).update();
	}

	List<ParticipantRow> participants(UUID documentId) {
		return jdbc.sql("SELECT * FROM document_participant WHERE document_id = :d ORDER BY role, position")
				.param("d", documentId).query(PARTICIPANT).list();
	}

	Optional<ParticipantRow> participant(UUID id) {
		return jdbc.sql("SELECT * FROM document_participant WHERE id = :id").param("id", id).query(PARTICIPANT).optional();
	}

	void decideParticipant(UUID id, String status) {
		jdbc.sql("UPDATE document_participant SET status = :s, decided_at = now() WHERE id = :id").param("s", status)
				.param("id", id).update();
	}

	// ---- evidence, events, decisions -------------------------------------------------------------------------------

	void insertEvidence(UUID id, UUID documentId, UUID participantId, String method, String actingAs, String signerName,
			String signerDocType, String signerDocNumber, String verification, String verificationDetailJson,
			String acceptedStatementsJson, String documentSha, UUID strokeFileId, String strokeSha, UUID recordedBy,
			String clientContextJson) {
		jdbc.sql("""
				INSERT INTO signature_evidence (id, document_id, participant_id, method, acting_as, signer_name, signer_document_type,
				    signer_document_number, identity_verification, verification_detail, read_complete, accepted_statements,
				    document_sha256, stroke_file_id, stroke_sha256, recorded_by, client_context)
				VALUES (:id, :doc, :p, :method, :acting, :name, :dt, :dn, :ver, CAST(:vd AS jsonb), true,
				        CAST(:acc AS jsonb), :sha, :sf, :ss, :by, CAST(:ctx AS jsonb))
				""").param("id", id).param("doc", documentId).param("p", participantId).param("method", method)
				.param("acting", actingAs).param("name", signerName).param("dt", signerDocType, Types.VARCHAR)
				.param("dn", signerDocNumber, Types.VARCHAR).param("ver", verification).param("vd", verificationDetailJson)
				.param("acc", acceptedStatementsJson).param("sha", documentSha).param("sf", strokeFileId, Types.OTHER)
				.param("ss", strokeSha, Types.VARCHAR).param("by", recordedBy, Types.OTHER).param("ctx", clientContextJson).update();
	}

	/** The representation evidence kept when a representative signed (V21), as JSON; empty for signatures made before V21. */
	Optional<String> signedRepresentation(UUID participantId) {
		return jdbc.sql("SELECT verification_detail -> 'representation' AS r FROM signature_evidence WHERE participant_id = :p")
				.param("p", participantId).query((rs, n) -> rs.getString("r")).optional().filter(r -> r != null);
	}

	List<EvidenceRow> evidence(UUID documentId) {
		return jdbc.sql("""
				SELECT id, participant_id, method, acting_as, signer_name, identity_verification, document_sha256,
				       stroke_file_id, stroke_sha256, signed_at FROM signature_evidence WHERE document_id = :d ORDER BY signed_at, id
				""").param("d", documentId).query((rs, n) -> new EvidenceRow(rs.getObject("id", UUID.class),
				rs.getObject("participant_id", UUID.class), rs.getString("method"), rs.getString("acting_as"),
				rs.getString("signer_name"), rs.getString("identity_verification"), rs.getString("document_sha256"),
				rs.getObject("stroke_file_id", UUID.class), rs.getString("stroke_sha256"),
				rs.getObject("signed_at", OffsetDateTime.class))).list();
	}

	void insertEvent(UUID documentId, UUID participantId, String type, UUID actorUserId, String detailJson) {
		jdbc.sql("""
				INSERT INTO document_event (id, document_id, participant_id, event_type, actor_user_id, detail)
				VALUES (:id, :d, :p, :t, :a, CAST(:detail AS jsonb))
				""").param("id", UUID.randomUUID()).param("d", documentId).param("p", participantId, Types.OTHER).param("t", type)
				.param("a", actorUserId, Types.OTHER).param("detail", detailJson).update();
	}

	List<EventRow> events(UUID documentId) {
		return jdbc.sql("""
				SELECT id, participant_id, event_type, actor_user_id, detail::text AS detail, occurred_at
				  FROM document_event WHERE document_id = :d ORDER BY occurred_at, id
				""").param("d", documentId).query((rs, n) -> new EventRow(rs.getObject("id", UUID.class),
				rs.getObject("participant_id", UUID.class), rs.getString("event_type"), rs.getObject("actor_user_id", UUID.class),
				rs.getString("detail"), rs.getObject("occurred_at", OffsetDateTime.class))).list();
	}

	void insertDecision(UUID id, UUID patientId, UUID documentId, UUID participantId, String key, String decision,
			UUID replacesId, String reason) {
		jdbc.sql("""
				INSERT INTO authorization_decision (id, patient_id, document_id, participant_id, decision_key, decision, replaces_id, reason)
				VALUES (:id, :pat, :doc, :p, :k, :d, :rep, :reason)
				""").param("id", id).param("pat", patientId).param("doc", documentId).param("p", participantId).param("k", key)
				.param("d", decision).param("rep", replacesId, Types.OTHER).param("reason", reason, Types.VARCHAR).update();
	}

	List<DecisionRow> decisions(UUID documentId) {
		return jdbc.sql("""
				SELECT id, participant_id, decision_key, decision, decided_at, replaces_id, reason
				  FROM authorization_decision WHERE document_id = :d ORDER BY decided_at, id
				""").param("d", documentId).query((rs, n) -> new DecisionRow(rs.getObject("id", UUID.class),
				rs.getObject("participant_id", UUID.class), rs.getString("decision_key"), rs.getString("decision"),
				rs.getObject("decided_at", OffsetDateTime.class), rs.getObject("replaces_id", UUID.class),
				rs.getString("reason"))).list();
	}

	/** The decision currently in force for a key: the one no later record replaces. */
	Optional<DecisionRow> decisionInForce(UUID documentId, String key) {
		return jdbc.sql("""
				SELECT id, participant_id, decision_key, decision, decided_at, replaces_id, reason
				  FROM authorization_decision d WHERE d.document_id = :doc AND d.decision_key = :k
				   AND NOT EXISTS (SELECT 1 FROM authorization_decision r WHERE r.replaces_id = d.id)
				""").param("doc", documentId).param("k", key).query((rs, n) -> new DecisionRow(rs.getObject("id", UUID.class),
				rs.getObject("participant_id", UUID.class), rs.getString("decision_key"), rs.getString("decision"),
				rs.getObject("decided_at", OffsetDateTime.class), rs.getObject("replaces_id", UUID.class),
				rs.getString("reason"))).optional();
	}

	// ---- session controls ------------------------------------------------------------------------------------------

	void insertSessionEntry(UUID id, UUID documentId, UUID patientId, LocalDate date, String procedure, Short tooth, String wire,
			UUID professionalId, UUID encounterId, UUID signatureFileId, String signatureSha, UUID correctsId, String reason) {
		jdbc.sql("""
				INSERT INTO session_control_entry (id, document_id, patient_id, session_date, procedure_text, tooth_code, wire_text,
				    professional_id, encounter_id, signature_file_id, signature_sha256, corrects_id, correction_reason)
				VALUES (:id, :doc, :pat, :date, :proc, :tooth, :wire, :prof, :enc, :sf, :ss, :corr, :reason)
				""").param("id", id).param("doc", documentId).param("pat", patientId).param("date", date).param("proc", procedure)
				.param("tooth", tooth, Types.SMALLINT).param("wire", wire, Types.VARCHAR).param("prof", professionalId)
				.param("enc", encounterId, Types.OTHER).param("sf", signatureFileId, Types.OTHER)
				.param("ss", signatureSha, Types.VARCHAR).param("corr", correctsId, Types.OTHER)
				.param("reason", reason, Types.VARCHAR).update();
	}

	List<SessionRowData> sessionEntries(UUID documentId) {
		return jdbc.sql("""
				SELECT id, session_date, procedure_text, tooth_code, wire_text, professional_id, encounter_id, signature_file_id,
				       corrects_id, correction_reason, created_at
				  FROM session_control_entry WHERE document_id = :d ORDER BY session_date, created_at, id
				""").param("d", documentId).query((rs, n) -> new SessionRowData(rs.getObject("id", UUID.class),
				rs.getObject("session_date", LocalDate.class), rs.getString("procedure_text"), rs.getObject("tooth_code") == null ? null : Short.valueOf(rs.getShort("tooth_code")),
				rs.getString("wire_text"), rs.getObject("professional_id", UUID.class), rs.getObject("encounter_id", UUID.class),
				rs.getObject("signature_file_id", UUID.class), rs.getObject("corrects_id", UUID.class),
				rs.getString("correction_reason"), rs.getObject("created_at", OffsetDateTime.class))).list();
	}

	// ---- signing links ---------------------------------------------------------------------------------------------

	void insertLink(UUID id, UUID documentId, UUID participantId, String tokenHash, String otpHash, int maxAttempts, UUID createdBy,
			OffsetDateTime expiresAt) {
		jdbc.sql("""
				INSERT INTO signing_link (id, document_id, participant_id, token_hash, otp_hash, max_attempts, created_by, expires_at)
				VALUES (:id, :doc, :p, :t, :o, :max, :by, :exp)
				""").param("id", id).param("doc", documentId).param("p", participantId).param("t", tokenHash).param("o", otpHash)
				.param("max", maxAttempts).param("by", createdBy).param("exp", expiresAt).update();
	}

	Optional<LinkRow> linkByTokenHash(String tokenHash) {
		return jdbc.sql("""
				SELECT id, document_id, participant_id, otp_hash, otp_attempts, max_attempts, status, created_by, expires_at
				  FROM signing_link WHERE token_hash = :t
				""").param("t", tokenHash).query(LINK).optional();
	}

	Optional<LinkRow> link(UUID id) {
		return jdbc.sql("""
				SELECT id, document_id, participant_id, otp_hash, otp_attempts, max_attempts, status, created_by, expires_at
				  FROM signing_link WHERE id = :id FOR UPDATE
				""").param("id", id).query(LINK).optional();
	}

	/** Atomically counts one failed OTP attempt; empty when the link is no longer active or has no attempts left. */
	Optional<Integer> countFailedAttempt(UUID linkId) {
		return jdbc.sql("""
				UPDATE signing_link SET otp_attempts = otp_attempts + 1
				 WHERE id = :id AND status = 'ACTIVE' AND otp_attempts < max_attempts RETURNING otp_attempts
				""").param("id", linkId).query(Integer.class).optional();
	}

	int setLinkStatus(UUID id, String status) {
		if ("USED".equals(status)) {
			return jdbc.sql("UPDATE signing_link SET status = 'USED', used_at = now() WHERE id = :id AND status = 'ACTIVE'")
					.param("id", id).update();
		}
		return jdbc.sql("UPDATE signing_link SET status = :s WHERE id = :id AND status = 'ACTIVE'").param("s", status)
				.param("id", id).update();
	}

	int revokeActiveLinks(UUID participantId) {
		return jdbc.sql("UPDATE signing_link SET status = 'REVOKED' WHERE participant_id = :p AND status = 'ACTIVE'")
				.param("p", participantId).update();
	}

	int revokeActiveLinksOfDocument(UUID documentId) {
		return jdbc.sql("UPDATE signing_link SET status = 'REVOKED' WHERE document_id = :d AND status = 'ACTIVE'")
				.param("d", documentId).update();
	}
}
