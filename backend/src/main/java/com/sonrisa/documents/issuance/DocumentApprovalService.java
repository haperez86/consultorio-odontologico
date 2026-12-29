package com.sonrisa.documents.issuance;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import com.sonrisa.audit.application.AuditService;
import com.sonrisa.audit.domain.AuditEventType;
import com.sonrisa.audit.domain.AuditOutcome;
import com.sonrisa.clinic.application.ClinicService;
import com.sonrisa.documents.issuance.DocumentRepository.DocRow;
import com.sonrisa.documents.issuance.DocumentRepository.FieldDef;
import com.sonrisa.documents.issuance.DocumentRepository.ParticipantRow;
import com.sonrisa.documents.issuance.DocumentRepository.VersionInfo;
import com.sonrisa.documents.professional.ProfessionalLookup;
import com.sonrisa.documents.professional.ProfessionalProfileResolver;
import com.sonrisa.documents.professional.ProfessionalSnapshots;
import com.sonrisa.identity.domain.SonrisaUserDetails;
import com.sonrisa.shared.web.ApiException;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Formal approval of an issued document by its responsible dentist before anyone can sign it (V22).
 *
 * <p>Persistence needs no migration: every step is an append-only {@code audit_event} (V3) whose jsonb details carry the
 * document id, the checklist and the hashes. The current state is derived from the last event and, for an approval, from a
 * fingerprint recomputed live over everything the dentist reviewed; if anything changed, the approval no longer holds.
 * Documents issued before V22 have no {@code DOCUMENT_REVIEW_REQUESTED} event and are never blocked.
 *
 * <p>Nothing here sends anything to a patient: approving only authorizes the document for the signing process.
 */
@Service
public class DocumentApprovalService {

	public static final String NOT_REQUIRED = "NOT_REQUIRED";
	public static final String PENDING_REVIEW = "PENDING_REVIEW";
	public static final String REQUIRES_CORRECTION = "REQUIRES_CORRECTION";
	public static final String APPROVED = "APPROVED";
	public static final String INVALIDATED = "INVALIDATED";

	/** The explicit confirmations of the dentist, in the order shown. The system never answers them. */
	static final Map<String, String> CHECKLIST = new LinkedHashMap<>();
	static {
		CHECKLIST.put("PATIENT_IDENTITY", "La identidad del paciente es correcta.");
		CHECKLIST.put("DOCUMENT_MATCHES_PROCEDURE", "El documento corresponde al procedimiento.");
		CHECKLIST.put("PERSONAL_DATA", "Los datos personales están correctamente diligenciados.");
		CHECKLIST.put("CLINICAL_DATA", "Los datos clínicos obligatorios están completos y confirmados.");
		CHECKLIST.put("CLINICAL_SELECTIONS", "Las selecciones clínicas son correctas.");
		CHECKLIST.put("LEGAL_REPRESENTATIVE", "El representante legal está vigente cuando corresponde.");
		CHECKLIST.put("PROFESSIONAL_IDENTITY", "La identidad del profesional responsable es correcta.");
		CHECKLIST.put("PARTICIPANTS", "Los participantes están correctamente identificados.");
		CHECKLIST.put("SIGNATURE_AREAS", "Las firmas y sus áreas están correctamente configuradas.");
		CHECKLIST.put("DOCUMENT_COMPLETE", "El documento está completo y es legible.");
		CHECKLIST.put("TEMPLATE_VERSION", "La versión de la plantilla y su contenido son correctos.");
		CHECKLIST.put("PDF_REVIEWED", "Revisé el PDF íntegramente.");
	}

	private static final Set<String> REVIEWABLE = Set.of("PENDIENTE_FIRMA", "ENVIADO", "VISTO");
	private static final List<AuditEventType> TRAIL = List.of(AuditEventType.DOCUMENT_REVIEW_REQUESTED, AuditEventType.DOCUMENT_APPROVED,
			AuditEventType.DOCUMENT_CORRECTION_REQUESTED, AuditEventType.DOCUMENT_APPROVAL_INVALIDATED);

	public record ChecklistItem(String key, String label) {
	}

	public record AutomaticCheck(String code, String label, boolean passed, String detail) {
	}

	/** One recorded step of the approval trail. */
	public record TrailEntry(long id, String type, String outcome, Instant occurredAt, UUID actorUserId, String actorName,
			String reason, Map<String, Boolean> checklist, Map<String, Object> evidence) {
	}

	public record ApprovalView(String state, boolean required, String message, boolean canDecide, List<String> blockers,
			List<ChecklistItem> checklist, List<AutomaticCheck> automaticChecks, TrailEntry current, boolean integrityOk,
			List<String> changed, String clinicTimeZone, boolean signingEnabled) {
	}

	public record ApproveRequest(Map<String, Boolean> checklist) {
	}

	private record Trail(long id, AuditEventType type, String outcome, Instant at, UUID actor, String actorEmail, JsonNode details) {
	}

	/** Components of the fingerprint: when the approval no longer holds, the ones that differ are reported. */
	private record Fingerprint(String sha256, Map<String, String> parts) {
	}

	private final DocumentRepository repository;
	private final DocumentPdfService pdf;
	private final AuditService audit;
	private final JsonMapper json;
	private final JdbcClient jdbc;
	private final ProfessionalSnapshots snapshots;
	private final ProfessionalProfileResolver professionals;
	private final RepresentationGuard representation;
	private final ClinicService clinic;
	private final com.sonrisa.clinical.orthodontics.application.OrthodonticDocumentValues orthodontics;
	private final Clock clock;
	private final TransactionTemplate tx;
	private final TransactionTemplate independentTx;

	DocumentApprovalService(DocumentRepository repository, DocumentPdfService pdf, AuditService audit, JsonMapper json, JdbcClient jdbc,
			ProfessionalSnapshots snapshots, ProfessionalProfileResolver professionals, RepresentationGuard representation,
			ClinicService clinic, Clock clock, PlatformTransactionManager transactionManager,
			com.sonrisa.clinical.orthodontics.application.OrthodonticDocumentValues orthodontics) {
		this.repository = repository;
		this.pdf = pdf;
		this.audit = audit;
		this.json = json;
		this.jdbc = jdbc;
		this.snapshots = snapshots;
		this.professionals = professionals;
		this.representation = representation;
		this.clinic = clinic;
		this.orthodontics = orthodontics;
		this.clock = clock;
		this.tx = new TransactionTemplate(transactionManager);
		this.independentTx = new TransactionTemplate(transactionManager);
		this.independentTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
	}

	// ---- issuing: from here on the document needs an approval -----------------------------------------------------------

	/** Called by the issuing, in its transaction: marks the document as subject to approval (documents without this mark are historical). */
	void requestReview(DocRow doc, UUID actorId, String actorEmail) {
		audit.record(AuditEventType.DOCUMENT_REVIEW_REQUESTED, AuditOutcome.SUCCESS, actorId, actorEmail, null,
				Map.of("documentId", doc.id(), "patientId", doc.patientId()));
	}

	// ---- reading -------------------------------------------------------------------------------------------------------

	public ApprovalView view(SonrisaUserDetails actor, UUID documentId) {
		DocumentService.requireAny(actor, DocumentService.READ, DocumentService.ISSUE);
		DocRow doc = repository.find(documentId).orElseThrow(DocumentService::notFound);
		List<Trail> trail = trail(documentId);
		if (trail.isEmpty()) {
			return new ApprovalView(NOT_REQUIRED, false, "Documento anterior a la aprobación previa: no la requiere.", false, List.of(),
					checklist(), List.of(), null, true, List.of(), clinic.zone().getId(), true);
		}
		Fingerprint live = fingerprint(doc);
		Trail approved = lastApproval(trail);
		String state = stateOf(trail, live);
		List<String> changed = state.equals(INVALIDATED) && approved != null ? changedParts(approved, live) : List.of();
		List<AutomaticCheck> checks = List.of();
		List<String> blockers = new ArrayList<>();
		boolean canDecide = false;
		if (DocumentService.has(actor, DocumentService.ISSUE)) {
			checks = automaticChecks(doc, actor, live);
			if (state.equals(APPROVED)) {
				// The "issued and unsigned" gate only guards the decision. Once the document is approved and signing started
				// it is history, so it is shown as met instead of a misleading failure on a signed document.
				checks = checks.stream().map(c -> "STATE".equals(c.code())
						? new AutomaticCheck(c.code(), "El documento fue aprobado antes de iniciar la firma", true,
								"La revisión se cerró con la aprobación; después solo se registran firmas.")
						: c).toList();
			}
			String why = notDecidable(doc);
			if (why != null) {
				blockers.add(why);
			}
			Optional<String> notEligible = eligibility(doc, actor);
			notEligible.ifPresent(blockers::add);
			canDecide = blockers.isEmpty();
			if (canDecide) {
				checks.stream().filter(c -> !c.passed()).forEach(c -> blockers.add(c.label() + ": " + c.detail()));
			}
		}
		else {
			blockers.add("Solo el odontólogo responsable puede aprobar este documento.");
		}
		boolean ok = state.equals(APPROVED);
		Trail latest = trail.get(trail.size() - 1);
		return new ApprovalView(state, true, message(state, changed), canDecide, blockers, checklist(), checks,
				entry(approved != null && ok ? approved : latest), !state.equals(INVALIDATED), changed, clinic.zone().getId(), ok);
	}

	public List<TrailEntry> history(SonrisaUserDetails actor, UUID documentId) {
		DocumentService.requireAny(actor, DocumentService.READ, DocumentService.ISSUE);
		repository.find(documentId).orElseThrow(DocumentService::notFound);
		List<TrailEntry> out = new ArrayList<>();
		for (Trail t : trail(documentId)) {
			out.add(entry(t));
		}
		return out;
	}

	// ---- deciding ------------------------------------------------------------------------------------------------------

	public ApprovalView approve(SonrisaUserDetails actor, UUID documentId, ApproveRequest request) {
		DocumentService.requirePermission(actor, DocumentService.ISSUE);
		Map<String, Boolean> answers = request == null || request.checklist() == null ? Map.of() : request.checklist();
		List<String> missing = new ArrayList<>();
		for (Map.Entry<String, String> item : CHECKLIST.entrySet()) {
			if (!Boolean.TRUE.equals(answers.get(item.getKey()))) {
				missing.add(item.getValue());
			}
		}
		if (!missing.isEmpty()) {
			throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY,
					"Debe confirmar expresamente toda la lista de verificación. Falta: " + String.join(" ", missing));
		}
		tx.executeWithoutResult(status -> {
			DocRow doc = repository.lock(documentId).orElseThrow(DocumentService::notFound);
			requireSubject(doc);
			String why = notDecidable(doc);
			if (why != null) {
				throw new ApiException(HttpStatus.CONFLICT, why);
			}
			eligibility(doc, actor).ifPresent(m -> {
				throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, m);
			});
			Fingerprint live = fingerprint(doc);
			List<AutomaticCheck> failed = automaticChecks(doc, actor, live).stream().filter(c -> !c.passed()).toList();
			if (!failed.isEmpty()) {
				throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "No se puede aprobar: " + failed.get(0).label() + ". " + failed.get(0).detail());
			}
			VersionInfo version = repository.version(doc.templateVersionId()).orElseThrow();
			var frozen = repository.frozenAssets(documentId);
			ProfessionalLookup who = professionals.lookup(actor.id());
			ZonedDateTime now = ZonedDateTime.now(clock.withZone(clinic.zone()));
			Map<String, Object> details = new LinkedHashMap<>();
			details.put("documentId", documentId);
			details.put("patientId", doc.patientId());
			details.put("recordId", doc.recordId());
			details.put("treatmentItemId", doc.treatmentItemId());
			details.put("professionalUserId", actor.id());
			details.put("professionalId", who.professional().professionalId());
			details.put("approvedAt", now.toOffsetDateTime().toString());
			details.put("clinicTimeZone", clinic.zone().getId());
			details.put("result", "APPROVED");
			details.put("templateVersionId", doc.templateVersionId());
			details.put("templateCode", version.templateCode());
			details.put("templateVersionNo", version.versionNo());
			details.put("filledPdfSha256", doc.unsignedSha());
			details.put("fieldmapSha256", frozen.fieldmapSha256());
			details.put("basePdfSha256", frozen.basePdfSha256());
			details.put("fingerprint", live.sha256());
			details.put("fingerprintParts", live.parts());
			details.put("checklist", new LinkedHashMap<>(answers));
			audit.record(AuditEventType.DOCUMENT_APPROVED, AuditOutcome.SUCCESS, actor.id(), actor.username(), null, details);
		});
		return view(actor, documentId);
	}

	public ApprovalView requestCorrection(SonrisaUserDetails actor, UUID documentId, String reason) {
		DocumentService.requirePermission(actor, DocumentService.ISSUE);
		if (reason == null || reason.strip().length() < 5 || reason.strip().length() > 500) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "Indique el motivo de la devolución (entre 5 y 500 caracteres).");
		}
		tx.executeWithoutResult(status -> {
			DocRow doc = repository.lock(documentId).orElseThrow(DocumentService::notFound);
			requireSubject(doc);
			String why = notDecidable(doc);
			if (why != null) {
				throw new ApiException(HttpStatus.CONFLICT, why);
			}
			eligibility(doc, actor).ifPresent(m -> {
				throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, m);
			});
			String current = stateOf(trail(documentId), fingerprint(doc));
			if (!current.equals(PENDING_REVIEW) && !current.equals(INVALIDATED)) {
				throw new ApiException(HttpStatus.CONFLICT, current.equals(APPROVED)
						? "Un documento ya aprobado no se devuelve para modificar su contenido: si necesita corrección, anúlelo y emita uno nuevo."
						: "El documento ya fue devuelto para corrección; anúlelo y emita uno nuevo.");
			}
			Map<String, Object> details = new LinkedHashMap<>();
			details.put("documentId", documentId);
			details.put("patientId", doc.patientId());
			details.put("result", "CORRECTION_REQUESTED");
			details.put("reason", reason.strip());
			details.put("professionalUserId", actor.id());
			details.put("approvedAt", ZonedDateTime.now(clock.withZone(clinic.zone())).toOffsetDateTime().toString());
			details.put("clinicTimeZone", clinic.zone().getId());
			details.put("templateVersionId", doc.templateVersionId());
			details.put("filledPdfSha256", doc.unsignedSha());
			details.put("fingerprint", fingerprint(doc).sha256());
			audit.record(AuditEventType.DOCUMENT_CORRECTION_REQUESTED, AuditOutcome.SUCCESS, actor.id(), actor.username(), null, details);
		});
		return view(actor, documentId);
	}

	// ---- the gate of every signing route -------------------------------------------------------------------------------

	/**
	 * Called with the document locked, before any signature or signing link. A document without the review mark is historical
	 * and passes. Otherwise the last step must be an approval whose fingerprint still matches the document as it is now, and
	 * the issued PDF must still be the reviewed bytes. A mismatch is recorded (in its own transaction, so it survives the
	 * rollback of the refused request) and signing is refused until a new review.
	 */
	void requireApprovedForSigning(DocRow doc, UUID actorId, String actorEmail) {
		List<Trail> trail = trail(doc.id());
		if (trail.isEmpty()) {
			return;
		}
		Trail last = trail.get(trail.size() - 1);
		Fingerprint live = fingerprint(doc);
		String state = stateOf(trail, live);
		if (state.equals(APPROVED)) {
			// The reviewed bytes themselves: the stored file is read back (size and hash are verified by the storage) and hashed.
			boolean intact;
			try {
				intact = sha256(pdf.read(doc.unsignedFileId(), DocumentPdfService.internalActor(actorId, actorEmail))).equals(doc.unsignedSha());
			}
			catch (RuntimeException ex) {
				intact = false;
			}
			if (intact) {
				return;
			}
			Trail approvedTrail = last;
			independentTx.executeWithoutResult(s -> audit.record(AuditEventType.DOCUMENT_APPROVAL_INVALIDATED, AuditOutcome.FAILURE, actorId,
					actorEmail, null, Map.of("documentId", doc.id(), "approvalEventId", approvedTrail.id(), "expectedFingerprint",
							approvedTrail.details().path("fingerprint").asString(""), "actualFingerprint", live.sha256(), "changed", List.of("pdfBytes"))));
			throw new ApiException(HttpStatus.CONFLICT, message(INVALIDATED, List.of("pdfBytes")));
		}
		if (state.equals(INVALIDATED) && last.type() == AuditEventType.DOCUMENT_APPROVED) {
			Trail approved = last;
			List<String> changed = changedParts(approved, live);
			independentTx.executeWithoutResult(s -> audit.record(AuditEventType.DOCUMENT_APPROVAL_INVALIDATED, AuditOutcome.FAILURE, actorId,
					actorEmail, null, Map.of("documentId", doc.id(), "approvalEventId", approved.id(), "expectedFingerprint",
							approved.details().path("fingerprint").asString(""), "actualFingerprint", live.sha256(), "changed", changed)));
		}
		else if (!state.equals(INVALIDATED)) {
			independentTx.executeWithoutResult(s -> audit.record(AuditEventType.DOCUMENT_SIGNING_BLOCKED, AuditOutcome.FAILURE, actorId,
					actorEmail, null, Map.of("documentId", doc.id(), "state", state)));
		}
		throw new ApiException(HttpStatus.CONFLICT, message(state, List.of()));
	}

	// ---- internals -----------------------------------------------------------------------------------------------------

	private void requireSubject(DocRow doc) {
		if (trail(doc.id()).isEmpty()) {
			throw new ApiException(HttpStatus.CONFLICT, "Este documento es anterior a la aprobación previa y no la requiere.");
		}
	}

	/** Null when the document can still be decided on: issued, not closed, nobody has signed yet. */
	private String notDecidable(DocRow doc) {
		if (!REVIEWABLE.contains(doc.status())) {
			return "El documento no está pendiente de firma; ya no admite revisión.";
		}
		if (repository.participants(doc.id()).stream().anyMatch(p -> !"PENDING".equals(p.status()))) {
			return "Ya hay una decisión de firma registrada; el documento ya no admite una nueva revisión.";
		}
		return null;
	}

	/** Why this user cannot decide on this document, or empty when they are its responsible dentist. */
	private Optional<String> eligibility(DocRow doc, SonrisaUserDetails actor) {
		try {
			boolean hasSnapshot = jdbc.sql("SELECT EXISTS (SELECT 1 FROM document_professional_snapshot WHERE document_id = :d)")
					.param("d", doc.id()).query(Boolean.class).single();
			if (hasSnapshot) {
				snapshots.requireValidForSigning(doc.id(), actor.id(), doc.issuedAt());
			}
			else {
				// No snapshot (format without a professional signer): the approver is who issued it or its dentist participant.
				boolean theirs = actor.id().equals(doc.issuedBy()) || repository.participants(doc.id()).stream()
						.anyMatch(p -> actor.id().equals(p.userId()) && ("DENTIST".equals(p.role()) || "ORTHODONTIST".equals(p.role())));
				if (!theirs) {
					return Optional.of("Solo el odontólogo responsable de este documento puede revisarlo y aprobarlo.");
				}
				ProfessionalLookup lookup = professionals.lookup(actor.id());
				if (!lookup.isVerified()) {
					return Optional.of(lookup.userMessage());
				}
			}
			return Optional.empty();
		}
		catch (ApiException ex) {
			return Optional.of(ex.getMessage());
		}
	}

	private List<AutomaticCheck> automaticChecks(DocRow doc, SonrisaUserDetails actor, Fingerprint live) {
		List<AutomaticCheck> out = new ArrayList<>();
		VersionInfo version = repository.version(doc.templateVersionId()).orElseThrow();
		out.add(new AutomaticCheck("STATE", "El documento está emitido y sin firmas", notDecidable(doc) == null,
				notDecidable(doc) == null ? "Listo para revisión." : notDecidable(doc)));
		// The PDF: its stored bytes are read back and hashed; the registry hash, the document's hash and the bytes must agree.
		String pdfProblem = null;
		byte[] bytes = null;
		try {
			bytes = pdf.read(doc.unsignedFileId(), DocumentPdfService.internalActor(actor.id(), actor.username()));
			if (!sha256(bytes).equals(doc.unsignedSha())) {
				pdfProblem = "El PDF almacenado no coincide con el hash registrado al emitir.";
			}
		}
		catch (RuntimeException ex) {
			pdfProblem = "No fue posible leer y verificar el PDF diligenciado.";
		}
		out.add(new AutomaticCheck("PDF_HASH", "El PDF diligenciado es verificable (SHA-256)", pdfProblem == null,
				pdfProblem == null ? doc.unsignedSha() : pdfProblem));
		var frozen = repository.frozenAssets(doc.id());
		boolean fidelity = frozen.fieldmapSha256() != null && frozen.basePdfSha256() != null;
		String assetsProblem = null;
		if (fidelity && bytes != null) {
			var made = FidelityPdfService.provenance(bytes);
			if (!frozen.fieldmapSha256().equals(made.get(FidelityPdfService.MAP_KEY))
					|| !frozen.basePdfSha256().equals(made.get(FidelityPdfService.BASE_KEY))) {
				assetsProblem = "El mapa o el PDF base con que se emitió no coinciden con los congelados del documento.";
			}
			var copy = repository.filledCopy(doc.id());
			if (copy.isPresent() && !copy.get().sha256().equals(doc.unsignedSha())) {
				assetsProblem = "La copia diligenciada registrada no es el PDF emitido.";
			}
		}
		out.add(new AutomaticCheck("ASSETS", "Mapa y PDF base congelados coinciden", assetsProblem == null,
				assetsProblem != null ? assetsProblem : fidelity ? "Mapa " + frozen.fieldmapSha256() + " · PDF base " + frozen.basePdfSha256()
						: "No aplica: formato sin mapa de campos."));
		boolean templateOk = repository.versionHashes(doc.templateVersionId()).map(h -> h.contentSha256() != null).orElse(false);
		out.add(new AutomaticCheck("TEMPLATE", "La versión de plantilla del documento existe y tiene su contenido registrado", templateOk,
				"Plantilla " + version.templateCode() + " v" + version.versionNo()));
		// Required fields and selections confirmed by the dentist (V19/D2); the V20 clinical fields are not part of this version.
		JsonNode values = json.readTree(doc.fieldValuesJson());
		List<String> missing = new ArrayList<>();
		for (FieldDef f : repository.fields(doc.templateVersionId())) {
			JsonNode v = values.get(f.key());
			boolean has = v != null && !v.isNull() && (v.isArray() ? !v.isEmpty() : !v.asString().isBlank());
			if (f.required() && !"DECISION".equals(f.type()) && !has) {
				missing.add(f.label());
			}
		}
		out.add(new AutomaticCheck("REQUIRED_FIELDS", "Los campos obligatorios están diligenciados", missing.isEmpty(),
				missing.isEmpty() ? "Completos." : "Faltan: " + String.join(", ", missing) + "."));
		List<String> unconfirmed = version.originalFileId() == null ? List.of()
				: pdf.mapOf(version).filter(c -> !c.selections().isEmpty()).map(c -> SelectionRules.missing(c, pdf.printable(doc.fieldValuesJson())))
						.orElse(List.of());
		out.add(new AutomaticCheck("SELECTIONS", "Las selecciones clínicas obligatorias están confirmadas", unconfirmed.isEmpty(),
				unconfirmed.isEmpty() ? "Confirmadas." : "Sin confirmar: " + String.join(", ", unconfirmed) + "."));
		List<ParticipantRow> participants = repository.participants(doc.id());
		boolean hasPatientSide = participants.stream().anyMatch(p -> "PATIENT".equals(p.role()) || "LEGAL_REPRESENTATIVE".equals(p.role()));
		out.add(new AutomaticCheck("PARTICIPANTS", "Hay participantes que firman y están identificados", hasPatientSide
				&& participants.stream().allMatch(p -> p.fullName() != null && !p.fullName().isBlank()),
				participants.size() + " participante(s)."));
		String repProblem = null;
		for (ParticipantRow p : participants) {
			if ("LEGAL_REPRESENTATIVE".equals(p.role()) && p.representativeId() != null) {
				try {
					var check = representation.check(p.representativeId(), doc.patientId());
					if (!check.valid()) {
						repProblem = check.message();
					}
				}
				catch (ApiException ex) {
					repProblem = ex.getMessage();
				}
			}
		}
		out.add(new AutomaticCheck("REPRESENTATION", "La representación legal está vigente", repProblem == null,
				repProblem == null ? "Vigente o no aplica." : repProblem));
		return out;
	}

	private Fingerprint fingerprint(DocRow doc) {
		Map<String, String> parts = new LinkedHashMap<>();
		parts.put("pdf", doc.unsignedSha() == null ? "" : doc.unsignedSha());
		var frozen = repository.frozenAssets(doc.id());
		parts.put("fieldmap", String.valueOf(frozen.fieldmapSha256()));
		parts.put("basePdf", String.valueOf(frozen.basePdfSha256()));
		var hashes = repository.versionHashes(doc.templateVersionId());
		parts.put("template", doc.templateVersionId() + ":" + hashes.map(h -> h.originalSha256() + "/" + h.contentSha256()).orElse("?"));
		parts.put("values", sha256(doc.fieldValuesJson().getBytes(StandardCharsets.UTF_8)));
		parts.put("patientAndProcedure", sha256((doc.patientId() + "|" + doc.recordId() + "|" + doc.treatmentItemId() + "|" + doc.encounterId())
				.getBytes(StandardCharsets.UTF_8)));
		StringBuilder people = new StringBuilder();
		StringBuilder reps = new StringBuilder();
		for (ParticipantRow p : repository.participants(doc.id())) {
			people.append(p.role()).append('|').append(p.fullName()).append('|').append(p.documentType()).append('|').append(p.documentNumber())
					.append('|').append(p.representativeId()).append('|').append(p.userId()).append('|').append(p.required()).append('|')
					.append(p.position()).append(';');
			if (p.representativeId() != null) {
				repository.representative(p.representativeId()).ifPresent(r -> reps.append(r.id()).append('|').append(r.fullName()).append('|')
						.append(r.documentType()).append('|').append(r.documentNumber()).append('|').append(r.relationship()).append(';'));
				// The validity window (active / from / until) is deliberately not part of the fingerprint: V21 judges it on its own at
				// approval, at issue, when a link is made and at every signature, so a lapsed representation is refused with its own message.
			}
		}
		parts.put("participants", sha256(people.toString().getBytes(StandardCharsets.UTF_8)));
		parts.put("legalRepresentatives", sha256(reps.toString().getBytes(StandardCharsets.UTF_8)));
		parts.put("professional", jdbc.sql("SELECT snapshot_sha256 FROM document_professional_snapshot WHERE document_id = :d")
				.param("d", doc.id()).query(String.class).optional().orElse("none"));
		// V20 (additive): only a document with a clinical snapshot has this part. Every other document keeps exactly the parts, the
		// order and therefore the hash it had before V20, so no earlier approval changes state.
		orthodontics.snapshotDigest(doc.id()).ifPresent(digest -> parts.put("clinicalValues", digest));
		return new Fingerprint(sha256(json.writeValueAsString(parts).getBytes(StandardCharsets.UTF_8)), parts);
	}

	private List<String> changedParts(Trail approved, Fingerprint live) {
		List<String> changed = new ArrayList<>();
		JsonNode before = approved.details().path("fingerprintParts");
		live.parts().forEach((k, v) -> {
			if (!before.path(k).asString("").equals(v)) {
				changed.add(k);
			}
		});
		return changed;
	}

	private String stateOf(List<Trail> trail, Fingerprint live) {
		Trail last = trail.get(trail.size() - 1);
		return switch (last.type()) {
			case DOCUMENT_REVIEW_REQUESTED -> PENDING_REVIEW;
			case DOCUMENT_CORRECTION_REQUESTED -> REQUIRES_CORRECTION;
			case DOCUMENT_APPROVAL_INVALIDATED -> INVALIDATED;
			default -> last.details().path("fingerprint").asString("").equals(live.sha256()) ? APPROVED : INVALIDATED;
		};
	}

	private Trail lastApproval(List<Trail> trail) {
		for (int i = trail.size() - 1; i >= 0; i--) {
			if (trail.get(i).type() == AuditEventType.DOCUMENT_APPROVED) {
				return trail.get(i);
			}
			if (trail.get(i).type() == AuditEventType.DOCUMENT_CORRECTION_REQUESTED) {
				return null;
			}
		}
		return null;
	}

	private static String message(String state, List<String> changed) {
		return switch (state) {
			case PENDING_REVIEW -> "El documento está pendiente de revisión: el odontólogo responsable debe aprobarlo antes de la firma.";
			case REQUIRES_CORRECTION -> "El odontólogo devolvió el documento para corrección: no puede firmarse hasta una nueva aprobación.";
			case APPROVED -> "Aprobado para firma por el odontólogo responsable.";
			case INVALIDATED -> "La aprobación ya no vale: el documento cambió desde que se aprobó"
					+ (changed.isEmpty() ? "" : " (" + String.join(", ", changed) + ")") + ". Requiere una nueva revisión.";
			default -> "No requiere aprobación previa.";
		};
	}

	private static List<ChecklistItem> checklist() {
		return CHECKLIST.entrySet().stream().map(e -> new ChecklistItem(e.getKey(), e.getValue())).toList();
	}

	private TrailEntry entry(Trail t) {
		JsonNode d = t.details();
		Map<String, Boolean> checklist = new LinkedHashMap<>();
		d.path("checklist").properties().forEach(e -> checklist.put(e.getKey(), e.getValue().asBoolean()));
		Map<String, Object> evidence = new LinkedHashMap<>();
		for (String k : List.of("documentId", "patientId", "recordId", "treatmentItemId", "professionalId",
				"approvedAt", "clinicTimeZone", "templateVersionId", "templateCode", "templateVersionNo", "filledPdfSha256", "fieldmapSha256",
				"basePdfSha256", "fingerprint", "expectedFingerprint", "actualFingerprint")) {
			if (d.hasNonNull(k)) {
				evidence.put(k, d.get(k).isNumber() ? d.get(k).numberValue() : d.get(k).asString());
			}
		}
		String license = professionalField(d, "license_number");
		if (license != null) {
			evidence.put("licenseNumber", license);
		}
		if (d.has("changed")) {
			evidence.put("changed", d.get("changed").valueStream().map(JsonNode::asString).toList());
		}
		return new TrailEntry(t.id(), t.type().name(), t.outcome(), t.at(), t.actor(), professionalField(d, "full_name"),
				d.hasNonNull("reason") ? d.get("reason").asString() : null, checklist, evidence);
	}

	/** Name or license of the approving professional, read from the clinic register when shown (names are not kept in the audit trail). */
	private String professionalField(JsonNode d, String column) {
		if (!d.hasNonNull("professionalId")) {
			return null;
		}
		try {
			return jdbc.sql("SELECT " + column + " FROM clinic_professional WHERE id = CAST(:i AS uuid)").param("i", d.get("professionalId").asString())
					.query(String.class).optional().orElse(null);
		}
		catch (RuntimeException ex) {
			return null;
		}
	}

	/** The approval trail of one document, oldest first. Rows are never updated or deleted (audit_event is append-only). */
	private List<Trail> trail(UUID documentId) {
		return jdbc.sql("""
				SELECT id, occurred_at, event_type, outcome, actor_user_id, actor_email, details::text AS details
				  FROM audit_event
				 WHERE event_type IN (:types) AND details->>'documentId' = :doc
				 ORDER BY id
				""").param("types", TRAIL.stream().map(Enum::name).toList()).param("doc", documentId.toString())
				.query((rs, n) -> new Trail(rs.getLong("id"), AuditEventType.valueOf(rs.getString("event_type")), rs.getString("outcome"),
						rs.getTimestamp("occurred_at").toInstant(), rs.getObject("actor_user_id", UUID.class), rs.getString("actor_email"),
						json.readTree(rs.getString("details"))))
				.list();
	}

	private static String sha256(byte[] bytes) {
		try {
			return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
		}
		catch (NoSuchAlgorithmException ex) {
			throw new IllegalStateException("SHA-256 is not available", ex);
		}
	}
}
