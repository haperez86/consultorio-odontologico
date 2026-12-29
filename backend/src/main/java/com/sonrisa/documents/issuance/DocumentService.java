package com.sonrisa.documents.issuance;

import java.io.ByteArrayInputStream;
import java.time.LocalDate;
import java.time.Period;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiConsumer;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.sonrisa.audit.application.AuditService;
import com.sonrisa.audit.domain.AuditEventType;
import com.sonrisa.audit.domain.AuditOutcome;
import com.sonrisa.clinical.orthodontics.application.OrthodonticDocumentValues;
import com.sonrisa.documents.issuance.DocumentRepository.DocRow;
import com.sonrisa.documents.issuance.DocumentRepository.FieldDef;
import com.sonrisa.documents.issuance.DocumentRepository.PatientInfo;
import com.sonrisa.documents.professional.ProfessionalLookup;
import com.sonrisa.documents.professional.ProfessionalProfileResolver;
import com.sonrisa.documents.professional.ProfessionalSnapshots;
import com.sonrisa.documents.professional.VerifiedProfessional;
import com.sonrisa.documents.issuance.DocumentRepository.RepresentativeInfo;
import com.sonrisa.documents.issuance.DocumentRepository.RoleDef;
import com.sonrisa.documents.templates.SignatureAreaPolicy;
import com.sonrisa.documents.issuance.DocumentRepository.UserInfo;
import com.sonrisa.documents.issuance.DocumentRepository.VersionInfo;
import com.sonrisa.documents.rules.DocumentRuleService;
import com.sonrisa.identity.domain.SonrisaUserDetails;
import com.sonrisa.shared.web.ApiException;
import com.sonrisa.storage.application.FileService;
import com.sonrisa.storage.domain.FileCategory;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Issuance of documents from approved template versions (FL-12): a draft is created from the version in force with its
 * participants, its fields are filled, and issuing freezes the snapshot and renders the PDF whose SHA-256 every
 * signature will refer to. Nothing here decides who must sign: roles and obligations come from the template.
 */
@Service
public class DocumentService {

	public static final String ISSUE = "document:issue";
	public static final String READ = "document:read";
	public static final String ANNUL = "document:annul";

	static final Set<String> OPEN = Set.of("PENDIENTE_FIRMA", "ENVIADO", "VISTO", "PARCIALMENTE_FIRMADO");

	public record ParticipantInput(String role, String fullName, String documentType, String documentNumber, UUID representativeId,
			UUID userId) {
	}

	public record CreateRequest(UUID patientId, UUID templateId, UUID encounterId, UUID treatmentItemId, UUID documentSetId,
			List<UUID> serviceIds, List<ParticipantInput> participants, Map<String, Object> fieldValues) {
	}

	public record ParticipantView(UUID id, String role, String fullName, String documentType, String documentNumber,
			String relationship, boolean required, int position, String status, java.time.Instant decidedAt, UUID userId,
			RepresentationView representation) {
	}

	/**
	 * Validity of the legal representation behind a representative participant (V21). While the participant has not
	 * signed it is evaluated live on every read; once signed it is the evidence kept at signing ({@code atSigning}).
	 */
	public record RepresentationView(String state, boolean valid, java.time.LocalDate validFrom, java.time.LocalDate validUntil,
			boolean openEnded, java.time.LocalDate evaluatedOn, boolean atSigning, String message) {
	}

	public record EventView(String type, UUID participantId, java.time.Instant occurredAt) {
	}

	public record DecisionView(UUID id, UUID participantId, String key, String decision, java.time.Instant decidedAt,
			UUID replacesId, boolean inForce) {
	}

	public record SessionEntryView(UUID id, LocalDate sessionDate, String procedure, Short toothCode, String wireText,
			UUID correctsId, boolean hasSignature) {
	}

	public record DocumentView(UUID id, UUID patientId, String status, UUID templateId, String templateCode, String templateName,
			int versionNo, UUID documentSetId, UUID encounterId, UUID treatmentItemId, java.time.Instant createdAt,
			java.time.Instant issuedAt, String unsignedPdfSha256, String finalPdfSha256, java.time.Instant completedAt,
			java.time.Instant annulledAt, String annulReason, JsonNode fieldValues, List<ParticipantView> participants,
			List<EventView> events, List<DecisionView> decisions, List<SessionEntryView> sessionEntries,
			List<FieldView> fields, List<SelectionView> selections, String filledCopySha256) {
	}

	/** A clinical selection of the format as the dentist confirms it. {@code suggested} is only a hint: nothing is selected until confirmed. */
	public record SelectionView(String key, String label, boolean required, boolean multiple, List<OptionView> options,
			List<String> confirmed, String otherText, List<String> suggested, String suggestionSource) {
	}

	public record OptionView(String code, String label, boolean exclusive, boolean otherText) {
	}

	/** What the dentist confirms for one group. */
	public record SelectionInput(List<String> codes, String other) {
	}

	/** A field of the template version the document was issued from, so a form can be drawn without reading the template. */
	/** {@code printed} is false when the reviewed map of the format has no place for this field: its value never reaches the PDF. */
	public record FieldView(String key, String label, String type, boolean required, String source, JsonNode options, boolean printed) {
	}

	public record SummaryView(UUID id, String status, String templateCode, String templateName, int versionNo,
			java.time.Instant createdAt, java.time.Instant issuedAt, java.time.Instant completedAt, UUID documentSetId,
			UUID recordId, UUID encounterId, UUID treatmentItemId, String linkScope, String classification,
			String unsignedPdfSha256, String finalPdfSha256, java.time.Instant annulledAt, List<ParticipantSummary> participants) {
	}

	/** Who must sign and where each one stands; no identity numbers. */
	public record ParticipantSummary(String role, String fullName, boolean required, String status, java.time.Instant decidedAt) {
	}

	private final DocumentRepository repository;
	private final RepresentationGuard representation;
	private final DocumentPdfService pdf;
	private final FileService files;
	private final DocumentRuleService rules;
	private final AuditService audit;
	private final JsonMapper json;
	private final TransactionTemplate tx;
	private final ProfessionalProfileResolver professionals;
	private final ProfessionalSnapshots snapshots;
	private final DocumentApprovalService approvals;
	private final OrthodonticDocumentValues orthodontics;
	private final int minorAgeYears;

	DocumentService(DocumentRepository repository, DocumentPdfService pdf, FileService files, DocumentRuleService rules,
			AuditService audit, JsonMapper json, PlatformTransactionManager transactionManager,
			ProfessionalProfileResolver professionals, ProfessionalSnapshots snapshots, RepresentationGuard representation,
			DocumentApprovalService approvals, OrthodonticDocumentValues orthodontics,
			@Value("${sonrisa.documents.minor-age-years:18}") int minorAgeYears) {
		this.repository = repository;
		this.pdf = pdf;
		this.files = files;
		this.rules = rules;
		this.audit = audit;
		this.json = json;
		this.tx = new TransactionTemplate(transactionManager);
		this.professionals = professionals;
		this.snapshots = snapshots;
		this.approvals = approvals;
		this.orthodontics = orthodontics;
		this.representation = representation;
		this.minorAgeYears = minorAgeYears;
	}

	// ---- creating a draft ------------------------------------------------------------------------------------------

	public DocumentView create(SonrisaUserDetails actor, CreateRequest req) {
		requirePermission(actor, ISSUE);
		if (req == null || req.patientId() == null || req.templateId() == null) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "Indique el paciente y la plantilla.");
		}
		PatientInfo patient = repository.patient(req.patientId())
				.orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "El paciente no existe."));
		UUID versionId = repository.currentVersionId(req.templateId()).orElseThrow(() -> new ApiException(
				HttpStatus.UNPROCESSABLE_ENTITY, "La plantilla no tiene una versión vigente aprobada."));
		VersionInfo version = repository.version(versionId).orElseThrow();
		requireIssuable(version);

		UUID recordId = repository.recordOf(patient.id()).orElse(null);
		if ((req.encounterId() != null || req.treatmentItemId() != null) && recordId == null) {
			throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "El paciente no tiene historia clínica.");
		}
		if (req.encounterId() != null && !repository.encounterBelongsTo(req.encounterId(), recordId)) {
			throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "La atención no pertenece al paciente.");
		}
		Set<UUID> serviceIds = new LinkedHashSet<>(req.serviceIds() == null ? List.of() : req.serviceIds());
		DocumentLinkPolicy.Rule linkRule = DocumentLinkPolicy.ruleFor(version.templateCode(), repository.templateDocClass(req.templateId()));
		if (req.treatmentItemId() != null) {
			var itemStatus = repository.itemStatus(req.treatmentItemId(), recordId);
			if (itemStatus.isEmpty()) {
				throw rejectLink(actor, patient.id(), req, version, linkRule, "ITEM_NOT_OF_PATIENT",
						"El procedimiento no pertenece al paciente.");
			}
			if (!DocumentLinkPolicy.eligible(itemStatus.get().item(), itemStatus.get().plan())) {
				throw rejectLink(actor, patient.id(), req, version, linkRule, "ITEM_NOT_ELIGIBLE",
						"El procedimiento no admite documentos nuevos: debe estar pendiente o en curso, dentro de un plan "
								+ "propuesto o en curso.");
			}
			Optional<UUID> service = repository.treatmentItemService(req.treatmentItemId(), recordId).orElseThrow();
			service.ifPresent(serviceIds::add);
		} else if (linkRule.itemRequired()) {
			throw rejectLink(actor, patient.id(), req, version, linkRule, "ITEM_REQUIRED",
					"El formato " + version.templateName() + " requiere un procedimiento del plan de tratamiento: seleccione "
							+ "uno o registre uno nuevo.");
		}
		// RF-057/058: when the services are known, the template must be part of the document set they require.
		if (!serviceIds.isEmpty()) {
			boolean inSet = rules.resolve(actor, patient.id(), serviceIds).items().stream()
					.anyMatch(i -> i.templateId().equals(req.templateId()));
			if (!inSet) {
				throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY,
						"La plantilla no forma parte del conjunto documental de los servicios indicados.");
			}
		}

		List<RoleDef> templateRoles = repository.roles(versionId);
		List<FieldDef> fields = repository.fields(versionId);
		// Issuing is blocked unless the professional's official profile can be verified (never typed by hand).
		// One responsible professional per consent: whoever issues it is whoever signs it.
		requireIssuerIsProfessionalSigner(req.participants() == null ? List.of() : req.participants().stream()
				.filter(in -> in != null && ("DENTIST".equals(in.role()) || "ORTHODONTIST".equals(in.role())))
				.map(ParticipantInput::userId).toList(), actor.id());
		VerifiedProfessional professional = needsProfessional(templateRoles, fields)
				? requireVerified(professionalUserOf(req.participants(), actor.id())) : null;
		List<ResolvedParticipant> participants = resolveParticipants(actor, patient, templateRoles, req.participants());
		requireSignerAreas(version, participants.stream().map(ResolvedParticipant::role).toList());
		Map<String, Object> values = prefill(patient, professional, fields, participants);
		mergeFieldValues(values, fields, req.fieldValues());

		UUID id = UUID.randomUUID();
		tx.executeWithoutResult(status -> {
			repository.insertDraft(id, patient.id(), recordId, req.encounterId(), req.treatmentItemId(), versionId,
					req.documentSetId(), json.writeValueAsString(values), actor.id());
			for (ResolvedParticipant p : participants) {
				repository.insertParticipant(UUID.randomUUID(), id, p.role(), p.fullName(), p.documentType(), p.documentNumber(),
						p.relationship(), p.representativeId(), p.userId(), p.required(), p.position());
				if (p.representation() != null) {
					representation.recordValidated("CREATE", patient.id(), id, p.representativeId(), p.representation(), actor.id(), actor.username());
				}
			}
			repository.insertEvent(id, null, "CREATED", actor.id(), "{}");
			audit.record(AuditEventType.DOCUMENT_CREATED, AuditOutcome.SUCCESS, actor.id(), actor.username(), null,
					Map.of("documentId", id, "templateVersionId", versionId, "participants", participants.size()));
			if (recordId != null) {
				// V23: every relation the document gets is on the trail (ids only, no clinical content).
				Map<String, Object> link = new java.util.LinkedHashMap<>();
				link.put("documentId", id);
				link.put("patientId", patient.id());
				link.put("recordId", recordId);
				link.put("treatmentItemId", req.treatmentItemId());
				link.put("encounterId", req.encounterId());
				link.put("templateCode", version.templateCode());
				link.put("linkScope", linkRule.scope().name());
				link.put("classification", DocumentLinkPolicy.classification(recordId, req.treatmentItemId()));
				audit.record(AuditEventType.DOCUMENT_LINKED, AuditOutcome.SUCCESS, actor.id(), actor.username(), null, link);
			}
		});
		return view(actor, id);
	}

	/** A refused relation is audited (who, which item, why) and reported as a 422; nothing is created. */
	private ApiException rejectLink(SonrisaUserDetails actor, UUID patientId, CreateRequest req, VersionInfo version,
			DocumentLinkPolicy.Rule rule, String reason, String message) {
		Map<String, Object> d = new java.util.LinkedHashMap<>();
		d.put("patientId", patientId);
		d.put("templateCode", version.templateCode());
		d.put("treatmentItemId", req.treatmentItemId());
		d.put("linkScope", rule.scope().name());
		d.put("reason", reason);
		tx.executeWithoutResult(s -> audit.record(AuditEventType.DOCUMENT_LINK_REJECTED, AuditOutcome.FAILURE, actor.id(), actor.username(), null, d));
		return new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, message);
	}

	private record ResolvedParticipant(String role, String fullName, String documentType, String documentNumber,
			String relationship, UUID representativeId, UUID userId, boolean required, int position,
			RepresentationGuard.Check representation) {
	}

	/**
	 * Builds the participants from what the template defines. A patient who is a minor signs through a legal
	 * representative (CA-27); apart from that, nothing is required that the template does not name.
	 */
	private List<ResolvedParticipant> resolveParticipants(SonrisaUserDetails actor, PatientInfo patient, List<RoleDef> templateRoles,
			List<ParticipantInput> input) {
		if (input == null || input.isEmpty()) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "Indique los participantes del documento.");
		}
		boolean minor = Period.between(patient.birthDate(), representation.today()).getYears() < minorAgeYears;
		Map<String, RoleDef> defined = new LinkedHashMap<>();
		templateRoles.forEach(r -> defined.put(r.role(), r));
		Map<String, Integer> counters = new LinkedHashMap<>();
		List<ResolvedParticipant> out = new ArrayList<>();
		for (ParticipantInput in : input) {
			String role = in.role();
			if (role == null || !Set.of("PATIENT", "LEGAL_REPRESENTATIVE", "DENTIST", "ORTHODONTIST", "WITNESS").contains(role)) {
				throw new ApiException(HttpStatus.BAD_REQUEST, "El rol de un participante no es válido.");
			}
			boolean extraRepresentative = "LEGAL_REPRESENTATIVE".equals(role) && minor;
			if (!defined.containsKey(role) && !extraRepresentative) {
				throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "La plantilla no define el rol " + role + ".");
			}
			boolean required = defined.containsKey(role) ? defined.get(role).required() : true;
			if (extraRepresentative) {
				required = true;
			}
			if ("PATIENT".equals(role) && minor) {
				required = false;   // the representative signs for a minor; provisional rule pending the clinic's decision
			}
			int position = counters.merge(role, 1, Integer::sum) - 1;
			out.add(switch (role) {
				case "PATIENT" -> new ResolvedParticipant(role, patient.firstName() + " " + patient.lastName(), patient.documentType(),
						patient.documentNumber(), null, null, null, required, position, null);
				case "LEGAL_REPRESENTATIVE" -> {
					// V21: registered, the patient's own and currently valid (active, within its dates); read fresh from the database.
					RepresentationGuard.Check check = representation.enforce("CREATE", patient.id(), null, in.representativeId(),
							actor.id(), actor.username());
					RepresentativeInfo rep = repository.representative(in.representativeId()).orElseThrow();
					yield new ResolvedParticipant(role, rep.fullName(), rep.documentType(), rep.documentNumber(), rep.relationship(),
							rep.id(), null, required, position, check);
				}
				case "DENTIST", "ORTHODONTIST" -> {
					UserInfo user = in.userId() == null ? null : repository.user(in.userId()).orElse(null);
					if (user == null || !user.enabled() || !user.canSign()) {
						throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY,
								"El profesional debe ser un usuario activo con permiso para firmar documentos.");
					}
					// The printed identity is the official professional profile, not the account's display name.
					yield new ResolvedParticipant(role, requireVerified(user.id()).fullName(), null, null, null, null, user.id(), required, position, null);
				}
				default -> {
					if (in.fullName() == null || in.fullName().isBlank() || in.fullName().length() > 150) {
						throw new ApiException(HttpStatus.BAD_REQUEST, "Indique el nombre del testigo.");
					}
					yield new ResolvedParticipant(role, in.fullName().strip(), blankToNull(in.documentType()),
							blankToNull(in.documentNumber()), null, null, null, required, position, null);
				}
			});
		}
		Set<String> present = new LinkedHashSet<>();
		out.forEach(p -> present.add(p.role()));
		for (RoleDef def : templateRoles) {
			if (def.required() && !present.contains(def.role())) {
				throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "Falta el participante obligatorio con rol " + def.role() + ".");
			}
		}
		if (minor && !present.contains("LEGAL_REPRESENTATIVE")) {
			throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY,
					"El paciente es menor de edad: indique su representante legal y el parentesco.");
		}
		if (out.stream().noneMatch(ResolvedParticipant::required)) {
			throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "El documento no tiene ningún firmante obligatorio definido.");
		}
		return out;
	}

	// ---- fields ----------------------------------------------------------------------------------------------------

	/** Values taken from records that already exist; clinical-record fields are never filled automatically. */
	private Map<String, Object> prefill(PatientInfo patient, VerifiedProfessional professional, List<FieldDef> fields,
			List<ResolvedParticipant> participants) {
		Map<String, Object> out = new LinkedHashMap<>();
		Set<String> keys = new LinkedHashSet<>();
		fields.stream().filter(f -> !"CLINICAL_RECORD".equals(f.source()) && !"DECISION".equals(f.type())).forEach(f -> keys.add(f.key()));
		Map<String, String> known = new LinkedHashMap<>();
		known.put("patient_name", patient.firstName() + " " + patient.lastName());
		known.put("patient_document", (patient.documentType() == null ? "" : patient.documentType() + " ") + patient.documentNumber());
		known.put("patient_birth_date", patient.birthDate().toString());
		known.put("patient_age", String.valueOf(Period.between(patient.birthDate(), representation.today()).getYears()));
		if (patient.phone() != null) {
			known.put("patient_phone", patient.phone());
		}
		known.put("document_date", representation.today().toString());
		if (patient.address() != null) {
			known.put("patient_address", patient.address());
		}
		if (patient.sex() != null) {
			known.put("patient_sex", patient.sex());
		}
		if (professional != null) {
			known.put("dentist_name", professional.fullName());
			known.put("dentist_license", professional.licenseNumber());
			if (professional.specialty() != null) {
				known.put("professional_specialty", professional.specialty());
			}
		}
		participants.stream().filter(p -> "LEGAL_REPRESENTATIVE".equals(p.role())).findFirst().ifPresent(rep -> {
			known.put("representative_name", rep.fullName());
			known.put("representative_document", rep.documentNumber());
			known.put("representative_relationship", rep.relationship());
		});
		known.forEach((k, v) -> {
			if (keys.contains(k) && v != null && !v.isBlank()) {
				out.put(k, v);
			}
		});
		return out;
	}

	private void mergeFieldValues(Map<String, Object> target, List<FieldDef> fields, Map<String, Object> input) {
		if (input == null) {
			return;
		}
		Map<String, FieldDef> byKey = new LinkedHashMap<>();
		fields.forEach(f -> byKey.put(f.key(), f));
		for (Map.Entry<String, Object> e : input.entrySet()) {
			FieldDef def = byKey.get(e.getKey());
			if (def != null && "PROFESSIONAL".equals(def.source())) {
				throw new ApiException(HttpStatus.BAD_REQUEST,
						"El campo «" + def.label() + "» sale del perfil profesional verificado y no se escribe a mano.");
			}
			if (def == null || "DECISION".equals(def.type())) {
				throw new ApiException(HttpStatus.BAD_REQUEST, "El campo «" + e.getKey() + "» no existe en la plantilla o no se diligencia aquí.");
			}
			Object value = e.getValue();
			if (value == null || (value instanceof String s && s.isBlank())) {
				target.remove(e.getKey());
				continue;
			}
			target.put(e.getKey(), validValue(def, value));
		}
	}

	private Object validValue(FieldDef def, Object value) {
		List<String> options = def.optionsJson() == null ? List.of() : stringList(json.readTree(def.optionsJson()));
		switch (def.type()) {
			case "MULTI_CHOICE" -> {
				if (!(value instanceof Collection<?> c) || c.isEmpty()) {
					throw invalid(def);
				}
				List<String> picked = new ArrayList<>();
				for (Object o : c) {
					if (!(o instanceof String s) || !options.contains(s)) {
						throw invalid(def);
					}
					picked.add(s);
				}
				return picked;
			}
			case "SINGLE_CHOICE" -> {
				if (!(value instanceof String s) || !options.contains(s)) {
					throw invalid(def);
				}
				return s;
			}
			case "YES_NO" -> {
				if (!(value instanceof String s) || !(s.equals("YES") || s.equals("NO"))) {
					throw invalid(def);
				}
				return s;
			}
			case "DATE" -> {
				try {
					return LocalDate.parse(String.valueOf(value)).toString();
				}
				catch (java.time.format.DateTimeParseException ex) {
					throw invalid(def);
				}
			}
			default -> {
				if (!(value instanceof String s) || s.length() > 2000) {
					throw invalid(def);
				}
				return s.strip();
			}
		}
	}

	private static ApiException invalid(FieldDef def) {
		return new ApiException(HttpStatus.BAD_REQUEST, "El valor del campo «" + def.label() + "» no es válido.");
	}

	private static List<String> stringList(JsonNode node) {
		List<String> out = new ArrayList<>();
		node.forEach(n -> out.add(n.asString()));
		return out;
	}

	/** Replaces the given values of a draft; a null or blank value clears the field. */
	public DocumentView updateFields(SonrisaUserDetails actor, UUID id, Map<String, Object> input) {
		requirePermission(actor, ISSUE);
		tx.executeWithoutResult(status -> {
			DocRow doc = lockDocument(id);
			if (!"BORRADOR".equals(doc.status())) {
				throw new ApiException(HttpStatus.CONFLICT, "Un documento emitido no se puede modificar.");
			}
			Map<String, Object> values = new LinkedHashMap<>();
			json.readTree(doc.fieldValuesJson()).properties().forEach(e -> values.put(e.getKey(), plain(e.getValue())));
			mergeFieldValues(values, repository.fields(doc.templateVersionId()), input);
			repository.updateFieldValues(id, json.writeValueAsString(values));
			audit.record(AuditEventType.DOCUMENT_DRAFT_CHANGED, AuditOutcome.SUCCESS, actor.id(), actor.username(), null,
					Map.of("documentId", id, "fieldsChanged", input == null ? 0 : input.size()));
		});
		return view(actor, id);
	}

	private Object plain(JsonNode node) {
		if (node.isArray()) {
			return stringList(node);
		}
		return node.asString();
	}

	// ---- issuing ---------------------------------------------------------------------------------------------------

	/** The draft as the signers will see it, without storing anything. */
	public byte[] preview(SonrisaUserDetails actor, UUID id) {
		requirePermission(actor, ISSUE);
		DocRow doc = repository.find(id).orElseThrow(DocumentService::notFound);
		VersionInfo version = repository.version(doc.templateVersionId()).orElseThrow();
		var system = DocumentPdfService.internalActor(actor.id(), actor.username());
		if (!"BORRADOR".equals(doc.status())) {
			if (doc.unsignedFileId() == null) {
				throw new ApiException(HttpStatus.CONFLICT, "El documento no tiene PDF emitido.");
			}
			return pdf.read(doc.finalFileId() != null ? doc.finalFileId() : doc.unsignedFileId(), system);
		}
		// A draft has no snapshot yet: the preview shows the current verified profile of the person previewing, if any.
		ProfessionalLookup current = professionals.lookup(actor.id());
		doc = withRecordNumber(doc, version, repository.fields(doc.templateVersionId()), false);
		if (appliesClinicalValues(version)) {
			doc = withClinicalPrint(doc, orthodontics.draftValues(doc.recordId()));
		}
		return pdf.renderPreview(doc, version, repository.participants(id), current.isVerified() ? current.professional() : null, system);
	}

	public DocumentView issue(SonrisaUserDetails actor, UUID id) {
		requirePermission(actor, ISSUE);
		tx.executeWithoutResult(status -> {
			List<Map<String, Object>> issuedRepresentations = new ArrayList<>();
			DocRow doc = lockDocument(id);
			if (!"BORRADOR".equals(doc.status())) {
				throw new ApiException(HttpStatus.CONFLICT, "El documento ya fue emitido.");
			}
			VersionInfo version = repository.version(doc.templateVersionId()).orElseThrow();
			if (!"CURRENT".equals(version.status())) {
				throw new ApiException(HttpStatus.CONFLICT,
						"La versión de la plantilla ya no está vigente; anule este borrador y cree uno nuevo.");
			}
			requireIssuable(version);
			requireSignerAreas(version, repository.participants(id).stream().map(DocumentRepository.ParticipantRow::role).toList());
			// V21: the legal representation is checked again at issue; a representation that expired or was deactivated since the draft blocks it.
			for (DocumentRepository.ParticipantRow rp : repository.participants(id)) {
				if ("LEGAL_REPRESENTATIVE".equals(rp.role())) {
					issuedRepresentations.add(representation.require("ISSUE", doc.patientId(), id, rp.representativeId(), actor.id(),
							actor.username()).evidence(rp.representativeId()));
				}
			}
			List<FieldDef> fields = repository.fields(doc.templateVersionId());
			VerifiedProfessional responsible = null;
			if (needsProfessional(repository.roles(doc.templateVersionId()), fields)) {
				requireIssuerIsProfessionalSigner(repository.participants(id).stream()
						.filter(p -> "DENTIST".equals(p.role()) || "ORTHODONTIST".equals(p.role()))
						.map(DocumentRepository.ParticipantRow::userId).toList(), actor.id());
				// Re-checked at issuing: account, role, link and profile may have changed since the draft.
				responsible = requireVerified(actor.id());
				requirePrintedProfessionalIsCurrent(json.readTree(doc.fieldValuesJson()), fields, responsible);
			}
			// The clinical record number comes from the record itself and is frozen in the document's values here, before
			// the PDF is rendered: a later change in the record can never alter an issued document.
			doc = withRecordNumber(doc, version, fields, true);
			var selectionMap = selectionMap(version);
			if (selectionMap.isPresent()) {
				List<String> unconfirmed = SelectionRules.missing(selectionMap.get(), pdf.printable(doc.fieldValuesJson()));
				if (!unconfirmed.isEmpty()) {
					throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY,
							"El odontólogo debe confirmar estas selecciones antes de emitir: " + String.join(", ", unconfirmed) + ".");
				}
			}
			// V20: a format whose map declares the five orthodontic data is issued only with all of them confirmed in the record,
			// and what is printed is the snapshot frozen here, in this same transaction, not the record.
			DocRow renderDoc = doc;
			if (appliesClinicalValues(version)) {
				var readiness = orthodontics.readiness(doc.recordId());
				if (!readiness.ready()) {
					orthodontics.auditBlocked(id, doc.recordId(), actor.id(), actor.username(), readiness.missing());
					throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, OrthodonticDocumentValues.blockedMessage(readiness.missing()));
				}
				orthodontics.freeze(id, doc.recordId(), actor.id(), actor.username());
				renderDoc = withClinicalPrint(doc, orthodontics.printedValues(id));
			}
			JsonNode values = json.readTree(doc.fieldValuesJson());
			List<String> missing = new ArrayList<>();
			for (FieldDef f : fields) {
				if (f.required() && !"DECISION".equals(f.type()) && !hasValue(values.get(f.key()))) {
					missing.add(f.label());
				}
			}
			if (!missing.isEmpty()) {
				throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "Faltan campos obligatorios: " + String.join(", ", missing) + ".");
			}
			var system = DocumentPdfService.internalActor(actor.id(), actor.username());
			byte[] bytes = pdf.renderIssued(renderDoc, version, trace(doc, version), repository.participants(id), responsible, system);
			var stored = files.store(system, "documento-" + id + ".pdf", "application/pdf", FileCategory.DOCUMENT,
					new ByteArrayInputStream(bytes), DocumentPdfService.INTERNAL);
			// what this document was made with is frozen with it (V18); structured-renderer PDFs carry no provenance
			var made = FidelityPdfService.provenance(bytes);
			repository.issue(id, actor.id(), stored.id(), stored.sha256(), made.get(FidelityPdfService.MAP_KEY),
					made.get(FidelityPdfService.BASE_KEY));
			if (made.get(FidelityPdfService.MAP_KEY) != null && made.get(FidelityPdfService.BASE_KEY) != null) {
				// V19: the filled copy is registered as an artifact of its own, in the same transaction as the issuing
				repository.insertFilledCopy(id, doc.templateVersionId(), stored.id(), stored.sha256(), made.get(FidelityPdfService.MAP_KEY),
						made.get(FidelityPdfService.BASE_KEY), actor.id());
			}
			if (responsible != null) {
				// After the issuing UPDATE and in the same transaction: if it fails, nothing is issued.
				snapshots.record(id, actor.id(), responsible);
			}
			repository.insertEvent(id, null, "ISSUED", actor.id(),
					issuedRepresentations.isEmpty() ? "{}" : json.writeValueAsString(Map.of("representations", issuedRepresentations)));
			audit.record(AuditEventType.DOCUMENT_ISSUED, AuditOutcome.SUCCESS, actor.id(), actor.username(), null,
					Map.of("documentId", id, "pdfSha256", stored.sha256()));
			// V22: from here on the document needs the responsible dentist's approval before anyone can sign it
			approvals.requestReview(doc, actor.id(), actor.username());
		});
		return view(actor, id);
	}

	/** V20 applies only to formats whose reviewed map declares the five orthodontic data; any other format is unaffected. */
	boolean appliesClinicalValues(VersionInfo version) {
		return version.originalFileId() != null && pdf.mapOf(version).filter(FidelityPdfService::declaresClinicalValues).isPresent();
	}

	/** The document as it is drawn: its values plus the clinical data to print. Never persisted and never part of the fingerprint. */
	private DocRow withClinicalPrint(DocRow doc, Map<String, String> printed) {
		Map<String, Object> values = new LinkedHashMap<>();
		json.readTree(doc.fieldValuesJson()).properties().forEach(e -> values.put(e.getKey(), plain(e.getValue())));
		values.putAll(printed);
		return doc.withFieldValuesJson(json.writeValueAsString(values));
	}

	public record ClinicalValuesView(boolean applies, boolean ready, List<OrthodonticDocumentValues.Missing> missing,
			List<OrthodonticDocumentValues.Entry> values, ClinicalSnapshotView snapshot) {
	}

	public record ClinicalSnapshotView(java.time.Instant frozenAt, String snapshotSha256, List<OrthodonticDocumentValues.Entry> entries) {
	}

	/** Orthodontic data of the document: what is missing while it is a draft, and its frozen snapshot once issued. */
	public ClinicalValuesView clinicalValues(SonrisaUserDetails actor, UUID id) {
		requireAny(actor, READ, ISSUE);
		DocRow doc = repository.find(id).orElseThrow(DocumentService::notFound);
		VersionInfo version = repository.version(doc.templateVersionId()).orElseThrow();
		if (!appliesClinicalValues(version)) {
			return new ClinicalValuesView(false, true, List.of(), List.of(), null);
		}
		var frozen = orthodontics.snapshotEntries(id);
		if (!frozen.isEmpty()) {
			return new ClinicalValuesView(true, true, List.of(), frozen, new ClinicalSnapshotView(orthodontics.frozenAt(id).orElse(null),
					orthodontics.snapshotDigest(id).orElse(null), frozen));
		}
		if (!"BORRADOR".equals(doc.status())) {
			// Issued without a snapshot (before V20): the live values of the record are not the values of this document.
			return new ClinicalValuesView(false, true, List.of(), List.of(), null);
		}
		var readiness = orthodontics.readiness(doc.recordId());
		return new ClinicalValuesView(true, readiness.ready(), readiness.missing(), readiness.values(), null);
	}

	static final String NO_RECORD_NUMBER = "El paciente no tiene número de historia clínica. Un odontólogo debe asignarlo en su "
			+ "historia clínica antes de emitir este formato.";

	/**
	 * Puts the patient's clinical record number (never a typed value) in the document's values when the format prints it.
	 * A format that requires it cannot be issued without it; one that does not print it is not affected.
	 *
	 * @param persist whether the frozen value is stored in the draft (issuing) or only used for the preview
	 */
	private DocRow withRecordNumber(DocRow doc, VersionInfo version, List<FieldDef> fields, boolean persist) {
		DocumentPdfService.RecordNumberUse use = pdf.recordNumberUse(version, fields);
		if (use == DocumentPdfService.RecordNumberUse.NONE) {
			return doc;
		}
		Optional<String> number = repository.recordNumberOf(doc.patientId());
		if (number.isEmpty()) {
			if (use == DocumentPdfService.RecordNumberUse.REQUIRED && persist) {
				throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, NO_RECORD_NUMBER);
			}
			// no number: whatever was typed by hand is not the record's number
			if (!json.readTree(doc.fieldValuesJson()).has("record_number")) {
				return doc;
			}
		}
		Map<String, Object> values = new LinkedHashMap<>();
		json.readTree(doc.fieldValuesJson()).properties().forEach(e -> values.put(e.getKey(), plain(e.getValue())));
		if (number.isPresent()) {
			values.put("record_number", number.get());
		}
		else {
			values.remove("record_number");
		}
		String updated = json.writeValueAsString(values);
		if (persist) {
			repository.updateFieldValues(doc.id(), updated);
		}
		return doc.withFieldValuesJson(updated);
	}

	static String trace(DocRow doc, VersionInfo version) {
		return "Documento " + doc.id() + " - " + version.templateCode() + " v" + version.versionNo();
	}

	private static boolean hasValue(JsonNode node) {
		return node != null && !node.isNull() && (node.isArray() ? !node.isEmpty() : !node.asString().isBlank());
	}

	// ---- ending a document -----------------------------------------------------------------------------------------

	public DocumentView annul(SonrisaUserDetails actor, UUID id, String reason) {
		requirePermission(actor, ANNUL);
		if (reason == null || reason.strip().length() < 5 || reason.length() > 500) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "Indique el motivo de la anulación (entre 5 y 500 caracteres).");
		}
		tx.executeWithoutResult(status -> {
			DocRow doc = lockDocument(id);
			if (Set.of("ANULADO", "RECHAZADO", "EXPIRADO", "SUPERADO").contains(doc.status())) {
				throw new ApiException(HttpStatus.CONFLICT, "El documento está en un estado final y no puede anularse.");
			}
			repository.revokeActiveLinksOfDocument(id);
			repository.annul(id, actor.id(), reason.strip());
			repository.insertEvent(id, null, "ANNULLED", actor.id(), "{}");
			audit.record(AuditEventType.DOCUMENT_ANNULLED, AuditOutcome.SUCCESS, actor.id(), actor.username(), null,
					Map.of("documentId", id, "previousStatus", doc.status()));
		});
		return view(actor, id);
	}

	/** Closes a document whose signature window ended without every required signature. */
	public DocumentView expire(SonrisaUserDetails actor, UUID id) {
		requirePermission(actor, ISSUE);
		tx.executeWithoutResult(status -> {
			DocRow doc = lockDocument(id);
			if (!OPEN.contains(doc.status())) {
				throw new ApiException(HttpStatus.CONFLICT, "Solo un documento pendiente de firma puede expirar.");
			}
			repository.revokeActiveLinksOfDocument(id);
			repository.setStatus(id, "EXPIRADO");
			repository.insertEvent(id, null, "EXPIRED", actor.id(), "{}");
			audit.record(AuditEventType.DOCUMENT_EXPIRED, AuditOutcome.SUCCESS, actor.id(), actor.username(), null,
					Map.of("documentId", id, "previousStatus", doc.status()));
		});
		return view(actor, id);
	}

	// ---- reading ---------------------------------------------------------------------------------------------------

	public DocumentView view(SonrisaUserDetails actor, UUID id) {
		requireAny(actor, READ, ISSUE);
		DocRow doc = repository.find(id).orElseThrow(DocumentService::notFound);
		VersionInfo version = repository.version(doc.templateVersionId()).orElseThrow();
		var decisions = repository.decisions(id);
		java.util.Set<UUID> replaced = new java.util.HashSet<>();
		decisions.forEach(d -> {
			if (d.replacesId() != null) {
				replaced.add(d.replacesId());
			}
		});
		// Formats without a reviewed map are rendered from the structured content, which prints every field.
		var printed = version.originalFileId() == null ? Optional.<java.util.Set<String>>empty()
				: pdf.mapOf(version).map(FidelityPdfService::printedDraftKeys);
		return new DocumentView(doc.id(), doc.patientId(), doc.status(), version.templateId(), version.templateCode(),
				version.templateName(), version.versionNo(), doc.documentSetId(), doc.encounterId(), doc.treatmentItemId(),
				doc.createdAt().toInstant(), instant(doc.issuedAt()), doc.unsignedSha(), doc.finalSha(), instant(doc.completedAt()),
				instant(doc.annulledAt()), doc.annulReason(), json.readTree(doc.fieldValuesJson()),
				repository.participants(id).stream().map(p -> new ParticipantView(p.id(), p.role(), p.fullName(), p.documentType(),
						p.documentNumber(), p.relationship(), p.required(), p.position(), p.status(), instant(p.decidedAt()),
						p.userId(), representationView(doc, p))).toList(),
				repository.events(id).stream().map(e -> new EventView(e.type(), e.participantId(), e.occurredAt().toInstant())).toList(),
				decisions.stream().map(d -> new DecisionView(d.id(), d.participantId(), d.key(), d.decision(), d.decidedAt().toInstant(),
						d.replacesId(), !replaced.contains(d.id()))).toList(),
				repository.sessionEntries(id).stream().map(s -> new SessionEntryView(s.id(), s.sessionDate(), s.procedure(),
						s.toothCode(), s.wireText(), s.correctsId(), s.signatureFileId() != null)).toList(),
				repository.fields(doc.templateVersionId()).stream().map(f -> new FieldView(f.key(), f.label(), f.type(), f.required(),
						f.source(), f.optionsJson() == null ? null : json.readTree(f.optionsJson()),
						printed.map(keys -> keys.contains(f.key())).orElse(true))).toList(),
				selectionViews(doc, version), repository.filledCopy(id).map(c -> c.sha256()).orElse(null));
	}

	/** Null unless the participant is a legal representative with a registered representation. */
	private RepresentationView representationView(DocRow doc, DocumentRepository.ParticipantRow p) {
		if (!"LEGAL_REPRESENTATIVE".equals(p.role()) || p.representativeId() == null) {
			return null;
		}
		if ("SIGNED".equals(p.status())) {
			// Evidence kept at signing; documents signed before V21 have none and show no validity (they are not re-judged).
			return repository.signedRepresentation(p.id()).map(raw -> {
				var n = json.readTree(raw);
				var from = java.time.LocalDate.parse(n.get("validFrom").asText());
				var until = n.hasNonNull("validUntil") ? java.time.LocalDate.parse(n.get("validUntil").asText()) : null;
				var check = RepresentationGuard.evaluate(n.get("active").asBoolean(), from, until,
						java.time.LocalDate.parse(n.get("evaluatedOn").asText()));
				return toView(check, true);
			}).orElse(null);
		}
		return repository.representative(p.representativeId())
				.map(r -> toView(RepresentationGuard.evaluate(r.active(), r.validFrom(), r.validUntil(), representation.today()), false))
				.orElse(null);
	}

	private static RepresentationView toView(RepresentationGuard.Check c, boolean atSigning) {
		return new RepresentationView(c.state().name(), c.valid(), c.validFrom(), c.validUntil(), c.openEnded(), c.evaluatedOn(),
				atSigning, c.message());
	}

	private Optional<com.sonrisa.documents.overlay.FieldMapConfig> selectionMap(VersionInfo version) {
		return version.originalFileId() == null ? Optional.empty() : pdf.mapOf(version).filter(c -> !c.selections().isEmpty());
	}

	private List<SelectionView> selectionViews(DocRow doc, VersionInfo version) {
		var map = selectionMap(version);
		if (map.isEmpty()) {
			return List.of();
		}
		Map<String, String> values = pdf.printable(doc.fieldValuesJson());
		Map<String, java.util.Set<String>> confirmed = SelectionRules.confirmed(map.get(), values);
		String arch = "BORRADOR".equals(doc.status()) ? archOfTreatedTooth(doc) : null;
		List<SelectionView> out = new ArrayList<>();
		for (var g : map.get().selections()) {
			List<String> suggested = arch != null && "ARCH_OF_TOOTH".equals(g.suggest()) && g.options().stream().anyMatch(o -> o.code().equals(arch))
					? List.of(arch) : List.of();
			out.add(new SelectionView(g.key(), g.label(), g.required(), g.multiple(),
					g.options().stream().map(o -> new OptionView(o.code(), o.label(), o.exclusive(), o.otherText())).toList(),
					List.copyOf(confirmed.get(g.key())), values.get(SelectionRules.otherValueKey(g)), suggested,
					suggested.isEmpty() ? null : "Diente del plan de tratamiento de la historia clínica"));
		}
		return out;
	}

	/** SUPERIOR or INFERIOR from the FDI code of the tooth of the linked treatment item, or null; only ever a suggestion. */
	private String archOfTreatedTooth(DocRow doc) {
		if (doc.recordId() == null || doc.treatmentItemId() == null) {
			return null;
		}
		return repository.itemContext(doc.treatmentItemId(), doc.recordId()).map(ctx -> ctx.toothCode()).map(code -> {
			int quadrant = code / 10;
			return quadrant == 1 || quadrant == 2 || quadrant == 5 || quadrant == 6 ? "SUPERIOR"
					: quadrant == 3 || quadrant == 4 || quadrant == 7 || quadrant == 8 ? "INFERIOR" : null;
		}).orElse(null);
	}

	/**
	 * The dentist confirms the clinical selections of the format. Only what is sent is stored; an empty list of codes clears
	 * the group. The server never selects anything by itself.
	 */
	public DocumentView updateSelections(SonrisaUserDetails actor, UUID id, Map<String, SelectionInput> input) {
		requirePermission(actor, ISSUE);
		tx.executeWithoutResult(status -> {
			DocRow doc = lockDocument(id);
			if (!"BORRADOR".equals(doc.status())) {
				throw new ApiException(HttpStatus.CONFLICT, "Un documento emitido no se puede modificar.");
			}
			VersionInfo version = repository.version(doc.templateVersionId()).orElseThrow();
			var map = selectionMap(version).orElseThrow(() -> new ApiException(HttpStatus.BAD_REQUEST, "Este formato no tiene selecciones clínicas."));
			Map<String, Object> values = new LinkedHashMap<>();
			json.readTree(doc.fieldValuesJson()).properties().forEach(e -> values.put(e.getKey(), plain(e.getValue())));
			for (Map.Entry<String, SelectionInput> e : (input == null ? Map.<String, SelectionInput>of() : input).entrySet()) {
				var group = map.selection(e.getKey())
						.orElseThrow(() -> new ApiException(HttpStatus.BAD_REQUEST, "La selección «" + e.getKey() + "» no existe en este formato."));
				List<String> codes = e.getValue() == null || e.getValue().codes() == null ? List.of() : e.getValue().codes();
				String other = e.getValue() == null ? null : e.getValue().other();
				SelectionRules.validate(group, codes, other);
				if (codes.isEmpty()) {
					values.remove(SelectionRules.valueKey(group));
				}
				else {
					values.put(SelectionRules.valueKey(group), new ArrayList<>(new java.util.LinkedHashSet<>(codes)));
				}
				if (other == null || other.isBlank()) {
					values.remove(SelectionRules.otherValueKey(group));
				}
				else {
					values.put(SelectionRules.otherValueKey(group), other.strip());
				}
			}
			repository.updateFieldValues(id, json.writeValueAsString(values));
			audit.record(AuditEventType.DOCUMENT_DRAFT_CHANGED, AuditOutcome.SUCCESS, actor.id(), actor.username(), null,
					Map.of("documentId", id, "selectionsChanged", input == null ? 0 : input.size()));
		});
		return view(actor, id);
	}

	public List<SummaryView> listForPatient(SonrisaUserDetails actor, UUID patientId) {
		return listForPatient(actor, patientId, null);
	}

	/**
	 * The documents of a patient, optionally only those of one treatment item (V23). The same official document shows up in the
	 * history and in the plan: both read this list, so there is one file and one SHA-256 whichever screen asks.
	 */
	public List<SummaryView> listForPatient(SonrisaUserDetails actor, UUID patientId, UUID treatmentItemId) {
		requireAny(actor, READ, ISSUE);
		if (treatmentItemId != null) {
			UUID recordId = repository.recordOf(patientId).orElse(null);
			if (recordId == null || repository.itemStatus(treatmentItemId, recordId).isEmpty()) {
				throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "El procedimiento no pertenece al paciente.");
			}
		}
		return repository.listByPatient(patientId).stream()
				.filter(d -> treatmentItemId == null || treatmentItemId.equals(d.treatmentItemId()))
				.map(d -> {
					VersionInfo v = repository.version(d.templateVersionId()).orElseThrow();
					var rule = DocumentLinkPolicy.ruleFor(v.templateCode(), repository.templateDocClass(v.templateId()));
					List<ParticipantSummary> people = repository.participants(d.id()).stream()
							.map(p -> new ParticipantSummary(p.role(), p.fullName(), p.required(), p.status(), instant(p.decidedAt())))
							.toList();
					return new SummaryView(d.id(), d.status(), v.templateCode(), v.templateName(), v.versionNo(),
							d.createdAt().toInstant(), instant(d.issuedAt()), instant(d.completedAt()), d.documentSetId(),
							d.recordId(), d.encounterId(), d.treatmentItemId(), rule.scope().name(),
							DocumentLinkPolicy.classification(d.recordId(), d.treatmentItemId()), d.unsignedSha(),
							d.finalSha(), instant(d.annulledAt()), people);
				}).toList();
	}

	// ---- helpers ---------------------------------------------------------------------------------------------------

	DocRow lockDocument(UUID id) {
		return repository.lock(id).orElseThrow(DocumentService::notFound);
	}

	/** A clinical value proposed from the record; the dentist must confirm or complete it, it is never written by itself. */
	public record ClinicalSuggestion(String key, String label, String value, String origin, boolean needsConfirmation) {
	}

	/**
	 * Clinical values of the template that the record can already provide (treatment item, tooth, active diagnoses, plan).
	 * Only keys the template really has are offered; classifications that cannot be derived (for example pulpal or
	 * periapical diagnosis) are left for the dentist.
	 */
	public List<ClinicalSuggestion> clinicalSuggestions(SonrisaUserDetails actor, UUID id) {
		requirePermission(actor, READ);
		DocRow doc = repository.find(id).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "El documento no existe."));
		if (doc.recordId() == null || doc.treatmentItemId() == null) {
			return List.of();
		}
		var item = repository.itemContext(doc.treatmentItemId(), doc.recordId());
		if (item.isEmpty()) {
			return List.of();
		}
		var ctx = item.get();
		Map<String, FieldDef> byKey = new LinkedHashMap<>();
		repository.fields(doc.templateVersionId()).forEach(f -> byKey.put(f.key(), f));
		String tooth = ctx.toothCode() == null ? null : ctx.toothCode() + (ctx.surface() == null ? "" : " (" + ctx.surface() + ")");
		String diagnoses = String.join("; ", repository.activeDiagnoses(doc.recordId(), ctx.toothCode()));
		String plan = ctx.objective() == null || ctx.objective().isBlank() ? ctx.planTitle() : ctx.planTitle() + ": " + ctx.objective();
		List<ClinicalSuggestion> out = new ArrayList<>();
		BiConsumer<String, String> add = (key, value) -> {
			FieldDef def = byKey.get(key);
			if (def != null && "CLINICAL_RECORD".equals(def.source()) && value != null && !value.isBlank()) {
				out.add(new ClinicalSuggestion(key, def.label(), value, "Plan de tratamiento y diagnósticos vigentes de la historia clínica", true));
			}
		};
		add.accept("tooth", tooth);
		add.accept("teeth_to_treat", tooth);
		add.accept("involved_teeth", tooth);
		add.accept("clinical_diagnosis", diagnoses);
		add.accept("main_diagnosis", diagnoses);
		add.accept("treatment_plan", plan);
		return out;
	}

	/** A template needs the professional's identity when a dentist signs it or any field comes from the professional profile. */
	private static boolean needsProfessional(List<RoleDef> roles, List<FieldDef> fields) {
		return roles.stream().anyMatch(r -> "DENTIST".equals(r.role()) || "ORTHODONTIST".equals(r.role()))
				|| fields.stream().anyMatch(f -> "PROFESSIONAL".equals(f.source()));
	}

	private static UUID professionalUserOf(List<ParticipantInput> inputs, UUID fallback) {
		if (inputs != null) {
			for (ParticipantInput in : inputs) {
				if (in != null && in.userId() != null && ("DENTIST".equals(in.role()) || "ORTHODONTIST".equals(in.role()))) {
					return in.userId();
				}
			}
		}
		return fallback;
	}

	/**
	 * The professional data printed in the draft must be the data of the professional who issues it now: the snapshot and
	 * the PDF must tell the same story. If the profile changed (or the draft belongs to someone else) a new draft is needed.
	 */
	private static void requirePrintedProfessionalIsCurrent(JsonNode values, List<FieldDef> fields, VerifiedProfessional responsible) {
		Map<String, String> expected = new LinkedHashMap<>();
		expected.put("dentist_name", responsible.fullName());
		expected.put("dentist_license", responsible.licenseNumber());
		if (responsible.specialty() != null) {
			expected.put("professional_specialty", responsible.specialty());
		}
		for (FieldDef f : fields) {
			String want = expected.get(f.key());
			if (want != null && "PROFESSIONAL".equals(f.source()) && !want.equals(values.path(f.key()).asString(""))) {
				throw new ApiException(HttpStatus.CONFLICT,
						"Los datos del profesional cambiaron desde que se creó el borrador. Anule este borrador y cree uno nuevo.");
			}
		}
	}

	/** Every professional participant must be the account that issues the document. */
	private static void requireIssuerIsProfessionalSigner(List<UUID> professionalUsers, UUID issuer) {
		for (UUID user : professionalUsers) {
			if (user != null && !user.equals(issuer)) {
				throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY,
						"El odontólogo que emite el consentimiento debe ser el mismo profesional que lo firma.");
			}
		}
	}

	/** The verified profile of a user, or a 422 that tells what is missing; nothing is inferred or typed in. */
	private VerifiedProfessional requireVerified(UUID userId) {
		ProfessionalLookup lookup = professionals.lookup(userId);
		if (!lookup.isVerified()) {
			throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, lookup.userMessage());
		}
		return lookup.professional();
	}

	/** Status of the caller's own professional profile, so the screen can warn before a document is started. */
	public ProfessionalLookup professionalStatus(SonrisaUserDetails actor) {
		requirePermission(actor, ISSUE);
		return professionals.lookup(actor.id());
	}

	/** Every participant needs a signature area of their own in the format: a signature is never drawn in someone else's space. */
	private void requireSignerAreas(VersionInfo version, List<String> participantRoles) {
		List<String> missing = SignatureAreaPolicy.withoutArea(participantRoles, pdf.rolesWithArea(version));
		if (!missing.isEmpty()) {
			throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, SignatureAreaPolicy.message(missing));
		}
	}

	private void requireIssuable(VersionInfo version) {
		LocalDate today = representation.today();
		if (!version.templateActive()) {
			throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "La plantilla está desactivada.");
		}
		if ((version.validFrom() != null && today.isBefore(version.validFrom()))
				|| (version.validUntil() != null && today.isAfter(version.validUntil()))) {
			throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "La versión de la plantilla está fuera de su vigencia.");
		}
	}

	static ApiException notFound() {
		return new ApiException(HttpStatus.NOT_FOUND, "El documento no existe.");
	}

	static java.time.Instant instant(java.time.OffsetDateTime at) {
		return at == null ? null : at.toInstant();
	}

	private static String blankToNull(String s) {
		return s == null || s.isBlank() ? null : s.strip();
	}

	static boolean has(SonrisaUserDetails actor, String permission) {
		return actor != null && actor.permissions().contains(permission);
	}

	static void requirePermission(SonrisaUserDetails actor, String permission) {
		if (!has(actor, permission)) {
			throw new AccessDeniedException("Missing permission " + permission);
		}
	}

	static void requireAny(SonrisaUserDetails actor, String... permissions) {
		for (String p : permissions) {
			if (has(actor, p)) {
				return;
			}
		}
		throw new AccessDeniedException("Missing permission");
	}
}
