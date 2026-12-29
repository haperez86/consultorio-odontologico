package com.sonrisa.documents.issuance;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import com.sonrisa.audit.application.AuditService;
import com.sonrisa.documents.professional.ProfessionalSnapshots;
import com.sonrisa.audit.domain.AuditEventType;
import com.sonrisa.audit.domain.AuditOutcome;
import com.sonrisa.documents.core.DocumentContent;
import com.sonrisa.documents.core.DocumentContent.ControlTarget;
import com.sonrisa.documents.issuance.DocumentRepository.DecisionRow;
import com.sonrisa.documents.issuance.DocumentRepository.DocRow;
import com.sonrisa.documents.issuance.DocumentRepository.EvidenceRow;
import com.sonrisa.documents.issuance.DocumentRepository.FieldDef;
import com.sonrisa.documents.issuance.DocumentRepository.LinkRow;
import com.sonrisa.documents.issuance.DocumentRepository.ParticipantRow;
import com.sonrisa.documents.issuance.DocumentRepository.VersionInfo;
import com.sonrisa.documents.templates.StoredTemplateContent;
import com.sonrisa.identity.domain.SonrisaUserDetails;
import com.sonrisa.shared.web.ApiException;
import com.sonrisa.storage.application.FileService;
import com.sonrisa.storage.domain.FileCategory;
import com.sonrisa.storage.domain.StoredFile;

import tools.jackson.databind.json.JsonMapper;

/**
 * Signing of issued documents: in person, or remotely through a one-time link with an OTP (delivery is SIMULATED until
 * phase 4). Every operation locks the document row first so that two people acting at once are serialized, and the
 * database refuses whatever the rules forbid (second signature, edits after issue, links reused, evidence for another PDF).
 *
 * <p>The stroke image is a component of the evidence, not proof of validity; nothing here claims a certified digital
 * signature, and the legal review of the mechanism is a pending decision of the clinic.
 */
@Service
public class SigningService {

	private static final Logger log = LoggerFactory.getLogger(SigningService.class);

	public static final String SIGN = "document:sign";
	/** Declarations the signer makes, as codes: the wording shown to the signer is a pending clinical/legal decision. */
	static final Set<String> STATEMENTS = Set.of("EXPRESS_ACCEPTANCE", "READ_COMPLETE");
	private static final int MAX_STROKE_BYTES = 400_000;
	private static final String GONE = "El enlace no es válido o ya no está disponible.";

	public record DecisionInput(String key, String decision) {
	}

	public record SignRequest(Boolean identityChecked, Boolean readComplete, List<String> acceptedStatements, String strokePng,
			List<DecisionInput> decisions) {
	}

	public record ClientContext(String ip, String userAgent) {
	}

	public record LinkIssued(UUID linkId, UUID participantId, Instant expiresAt, String delivery, String token, String otp) {

		/** The secrets never reach a log, not even when the framework prints request and response bodies. */
		@Override
		public String toString() {
			return "LinkIssued[linkId=" + linkId + ", token=<redacted>, otp=<redacted>]";
		}
	}

	public record LinkInfo(String role, String templateName, Instant expiresAt, int attemptsLeft, List<DecisionField> decisions) {
	}

	/** An authorization question this signer must answer explicitly (AUTHORIZE / DENY) before signing. */
	public record DecisionField(String key, String label) {
	}

	public record SignResult(String documentStatus, String participantStatus) {
	}

	public record SessionInput(LocalDate sessionDate, String procedureText, Short toothCode, String wireText, UUID encounterId,
			String strokePng, UUID correctsId, String correctionReason) {
	}

	private final DocumentRepository repository;
	private final DocumentPdfService pdf;
	private final DocumentService documents;
	private final ProfessionalSnapshots snapshots;
	private final RepresentationGuard representation;
	private final DocumentApprovalService approvals;
	private final FileService files;
	private final AuditService audit;
	private final JsonMapper json;
	private final TransactionTemplate tx;
	private final TransactionTemplate independentTx;
	private final SecureRandom random = new SecureRandom();
	private final long linkTtlSeconds;
	private final int maxAttempts;
	private final SimulatedDelivery simulatedDelivery;

	SigningService(DocumentRepository repository, DocumentPdfService pdf, DocumentService documents, ProfessionalSnapshots snapshots, FileService files,
			RepresentationGuard representation, DocumentApprovalService approvals, AuditService audit, JsonMapper json, PlatformTransactionManager transactionManager,
			@Value("${sonrisa.documents.signing-link-ttl-seconds:172800}") long linkTtlSeconds,
			@Value("${sonrisa.documents.signing-link-max-attempts:5}") int maxAttempts,
			SimulatedDelivery simulatedDelivery) {
		this.repository = repository;
		this.pdf = pdf;
		this.documents = documents;
		this.snapshots = snapshots;
		this.representation = representation;
		this.approvals = approvals;
		this.files = files;
		this.audit = audit;
		this.json = json;
		this.tx = new TransactionTemplate(transactionManager);
		this.independentTx = new TransactionTemplate(transactionManager);
		this.independentTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
		this.linkTtlSeconds = linkTtlSeconds;
		this.maxAttempts = maxAttempts;
		this.simulatedDelivery = simulatedDelivery;
	}

	// ---- in-person signing -----------------------------------------------------------------------------------------

	public SignResult signInPerson(SonrisaUserDetails actor, UUID documentId, UUID participantId, SignRequest req, ClientContext ctx) {
		DocumentService.requirePermission(actor, SIGN);
		if (req == null) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "La solicitud no es válida.");
		}
		return tx.execute(status -> {
			DocRow doc = documents.lockDocument(documentId);
			ParticipantRow p = openParticipant(doc, participantId);
			approvals.requireApprovedForSigning(doc, actor.id(), actor.username()); // V22: no signature without the dentist's approval
			String verification;
			Map<String, Object> detail = new LinkedHashMap<>();
			if (isProfessional(p)) {
				if (!actor.id().equals(p.userId())) {
					throw new AccessDeniedException("The professional signs with their own session");
				}
				// Re-validated at signing: still the responsible professional, still enabled, DENTIST, linked and active.
				snapshots.requireValidForSigning(doc.id(), actor.id(), doc.issuedAt());
				verification = "AUTHENTICATED_USER";
			}
			else {
				if (!Boolean.TRUE.equals(req.identityChecked())) {
					throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "Confirme que verificó la identidad de quien firma.");
				}
				verification = "STAFF_ID_CHECK";
				detail.put("checkedBy", actor.id());
			}
			return record(doc, p, "IN_PERSON", verification, detail, req, actor.id(),
					DocumentPdfService.internalActor(actor.id(), actor.username()), ctx, actor.username());
		});
	}

	public SignResult rejectInPerson(SonrisaUserDetails actor, UUID documentId, UUID participantId, String reason) {
		DocumentService.requirePermission(actor, SIGN);
		return tx.execute(status -> {
			DocRow doc = documents.lockDocument(documentId);
			ParticipantRow p = openParticipant(doc, participantId);
			if (isProfessional(p) && !actor.id().equals(p.userId())) {
				throw new AccessDeniedException("The professional decides with their own session");
			}
			return reject(doc, p, reason, actor.id(), actor.username());
		});
	}

	// ---- remote links ----------------------------------------------------------------------------------------------

	/**
	 * Creates the one-time link. There is no real delivery channel yet, so outside the test simulation it is refused before
	 * anything changes: a link nobody can receive must not mark the document as sent nor revoke the one in force.
	 */
	public LinkIssued createLink(SonrisaUserDetails actor, UUID documentId, UUID participantId) {
		DocumentService.requirePermission(actor, SIGN);
		if (!simulatedDelivery.enabled()) {
			throw new ApiException(HttpStatus.CONFLICT,
					"La firma remota no está disponible: todavía no hay un canal para entregar el enlace a quien firma. Use la firma presencial.");
		}
		return tx.execute(status -> {
			DocRow doc = documents.lockDocument(documentId);
			ParticipantRow p = openParticipant(doc, participantId);
			approvals.requireApprovedForSigning(doc, actor.id(), actor.username()); // V22: no link without the dentist's approval
			if (isProfessional(p)) {
				throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "Los profesionales firman con su sesión, no con un enlace.");
			}
			if ("LEGAL_REPRESENTATIVE".equals(p.role()) && p.representativeId() != null) {
				representation.require("LINK", doc.patientId(), documentId, p.representativeId(), actor.id(), actor.username());
			}
			repository.revokeActiveLinks(p.id());
			String token = randomToken();
			String otp = String.format("%06d", random.nextInt(1_000_000));
			Instant expires = Instant.now().plusSeconds(linkTtlSeconds);
			UUID linkId = UUID.randomUUID();
			repository.insertLink(linkId, documentId, p.id(), sha256(token), otpHash(token, otp), maxAttempts, actor.id(),
					OffsetDateTime.ofInstant(expires, ZoneOffset.UTC));
			if ("PENDIENTE_FIRMA".equals(doc.status())) {
				repository.setStatus(documentId, "ENVIADO");
			}
			repository.insertEvent(documentId, p.id(), "SENT", actor.id(), "{\"delivery\":\"SIMULATED\"}");
			audit.record(AuditEventType.SIGNING_LINK_CREATED, AuditOutcome.SUCCESS, actor.id(), actor.username(), null,
					Map.of("documentId", documentId, "participantId", p.id(), "linkId", linkId, "delivery", "SIMULATED"));
			return new LinkIssued(linkId, p.id(), expires, "SIMULATED", token, otp);
		});
	}

	public void revokeLink(SonrisaUserDetails actor, UUID documentId, UUID participantId) {
		DocumentService.requirePermission(actor, SIGN);
		tx.executeWithoutResult(status -> {
			DocRow doc = documents.lockDocument(documentId);
			ParticipantRow p = repository.participant(participantId).filter(x -> x.documentId().equals(doc.id()))
					.orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "El participante no existe."));
			int revoked = repository.revokeActiveLinks(p.id());
			if (revoked > 0) {
				repository.insertEvent(documentId, p.id(), "LINK_REJECTED", actor.id(), "{\"reason\":\"REVOKED_BY_STAFF\"}");
				audit.record(AuditEventType.SIGNING_LINK_REVOKED, AuditOutcome.SUCCESS, actor.id(), actor.username(), null,
						Map.of("documentId", documentId, "participantId", p.id()));
			}
		});
	}

	// ---- public (token + OTP) --------------------------------------------------------------------------------------

	/** First step: shows who the link is for, without revealing any content. */
	public LinkInfo openLink(String token) {
		LinkRow link = activeLink(token);
		ParticipantRow p = repository.participant(link.participantId()).orElseThrow();
		DocRow doc = repository.find(link.documentId()).orElseThrow();
		VersionInfo version = repository.version(doc.templateVersionId()).orElseThrow();
		return new LinkInfo(p.role(), version.templateName(), link.expiresAt().toInstant(), link.maxAttempts() - link.otpAttempts(),
				decisionQuestions(doc, p));
	}

	/** The issued PDF the signer must read; viewing it is recorded and moves the document to VISTO. */
	public byte[] viewDocument(String token, String otp, ClientContext ctx) {
		LinkRow link = authenticated(token, otp);
		return tx.execute(status -> {
			DocRow doc = documents.lockDocument(link.documentId());
			if (!DocumentService.OPEN.contains(doc.status())) {
				throw gone();
			}
			if ("PENDIENTE_FIRMA".equals(doc.status()) || "ENVIADO".equals(doc.status())) {
				repository.setStatus(doc.id(), "VISTO");
			}
			repository.insertEvent(doc.id(), link.participantId(), "VIEWED", null, contextJson(ctx));
			return pdf.read(doc.unsignedFileId(), DocumentPdfService.internalActor(link.createdBy(), null));
		});
	}

	public SignResult signRemote(String token, String otp, SignRequest req, ClientContext ctx) {
		if (req == null) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "La solicitud no es válida.");
		}
		LinkRow link = authenticated(token, otp);
		return tx.execute(status -> {
			DocRow doc = documents.lockDocument(link.documentId());
			LinkRow fresh = repository.link(link.id()).orElseThrow();
			if (!"ACTIVE".equals(fresh.status()) || !DocumentService.OPEN.contains(doc.status())) {
				throw gone();
			}
			ParticipantRow p = repository.participant(link.participantId()).orElseThrow();
			if (!"PENDING".equals(p.status())) {
				throw gone();
			}
			approvals.requireApprovedForSigning(doc, link.createdBy(), null); // V22: also for links issued before a change
			if (repository.setLinkStatus(link.id(), "USED") != 1) {
				throw gone();
			}
			Map<String, Object> detail = new LinkedHashMap<>();
			detail.put("linkId", link.id());
			detail.put("delivery", "SIMULATED");
			return record(doc, p, "REMOTE", "OTP_REGISTERED_CONTACT", detail, req, null,
					DocumentPdfService.internalActor(link.createdBy(), null), ctx, null);
		});
	}

	public SignResult rejectRemote(String token, String otp, String reason) {
		LinkRow link = authenticated(token, otp);
		return tx.execute(status -> {
			DocRow doc = documents.lockDocument(link.documentId());
			LinkRow fresh = repository.link(link.id()).orElseThrow();
			if (!"ACTIVE".equals(fresh.status()) || !DocumentService.OPEN.contains(doc.status())) {
				throw gone();
			}
			ParticipantRow p = repository.participant(link.participantId()).orElseThrow();
			if (!"PENDING".equals(p.status())) {
				throw gone();
			}
			repository.setLinkStatus(link.id(), "USED");
			return reject(doc, p, reason, null, null);
		});
	}

	/** The link exists, is active and unexpired and its document is still open; otherwise a uniform 404/410. */
	private LinkRow activeLink(String token) {
		if (token == null || token.length() < 20 || token.length() > 200) {
			throw new ApiException(HttpStatus.NOT_FOUND, GONE);
		}
		LinkRow link = repository.linkByTokenHash(sha256(token)).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, GONE));
		if (!"ACTIVE".equals(link.status())) {
			throw gone();
		}
		if (!Instant.now().isBefore(link.expiresAt().toInstant())) {
			expireLink(link);
			throw gone();
		}
		DocRow doc = repository.find(link.documentId()).orElseThrow();
		if (!DocumentService.OPEN.contains(doc.status())) {
			independentTx.executeWithoutResult(s -> repository.setLinkStatus(link.id(), "REVOKED"));
			throw gone();
		}
		return link;
	}

	/** Verifies the OTP; a wrong code is counted in its own transaction so it survives the failed request. */
	private LinkRow authenticated(String token, String otp) {
		LinkRow link = activeLink(token);
		boolean ok = otp != null && otp.length() <= 12 && link.otpHash() != null
				&& MessageDigest.isEqual(otpHash(token, otp).getBytes(StandardCharsets.US_ASCII), link.otpHash().getBytes(StandardCharsets.US_ASCII));
		if (ok) {
			return link;
		}
		Integer attempts = independentTx.execute(s -> {
			var counted = repository.countFailedAttempt(link.id());
			if (counted.isEmpty()) {
				return null;
			}
			int n = counted.get();
			boolean locked = n >= link.maxAttempts();
			if (locked) {
				repository.setLinkStatus(link.id(), "REVOKED");
			}
			repository.insertEvent(link.documentId(), link.participantId(), "LINK_REJECTED", null,
					"{\"reason\":\"" + (locked ? "ATTEMPTS_EXHAUSTED" : "WRONG_CODE") + "\"}");
			audit.record(AuditEventType.SIGNING_LINK_FAILED, AuditOutcome.FAILURE, null, null, null,
					Map.of("documentId", link.documentId(), "participantId", link.participantId(), "attempts", n, "locked", locked));
			return n;
		});
		if (attempts == null || attempts >= link.maxAttempts()) {
			throw gone();
		}
		throw new ApiException(HttpStatus.FORBIDDEN, "El código no es correcto. Intentos restantes: " + (link.maxAttempts() - attempts) + ".");
	}

	private void expireLink(LinkRow link) {
		try {
			independentTx.executeWithoutResult(s -> {
				repository.setLinkStatus(link.id(), "EXPIRED");
				repository.insertEvent(link.documentId(), link.participantId(), "EXPIRED", null, "{\"scope\":\"LINK\"}");
			});
		}
		catch (RuntimeException ex) {
			log.debug("Link {} could not be marked expired yet", link.id());
		}
	}

	private static ApiException gone() {
		return new ApiException(HttpStatus.GONE, GONE);
	}

	// ---- recording a signature or a rejection ----------------------------------------------------------------------

	private SignResult record(DocRow doc, ParticipantRow p, String method, String verification, Map<String, Object> verificationDetail,
			SignRequest req, UUID recordedBy, SonrisaUserDetails fileActor, ClientContext ctx, String actorEmail) {
		pdf.assertSignable(doc, repository.version(doc.templateVersionId()).orElseThrow(), fileActor);
		if ("LEGAL_REPRESENTATIVE".equals(p.role()) && p.representativeId() != null) {
			// V21: validity is read again at the moment of signing (never from the draft, the link or the client); the evidence is kept.
			verificationDetail.put("representation", representation
					.require("SIGN", doc.patientId(), doc.id(), p.representativeId(), recordedBy, actorEmail).evidence(p.representativeId()));
		}
		if (!Boolean.TRUE.equals(req.readComplete())) {
			throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "Debe confirmar la lectura completa del documento.");
		}
		Set<String> accepted = new TreeSet<>(req.acceptedStatements() == null ? List.of() : req.acceptedStatements());
		if (!accepted.equals(STATEMENTS)) {
			throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "Debe aceptar expresamente las declaraciones de la firma.");
		}
		List<DecisionInput> decisions = decisionsFor(doc, p, req.decisions());

		UUID strokeFile = null;
		String strokeSha = null;
		byte[] stroke = decodeStroke(req.strokePng());
		// Only the professional, who signs with their own session, may leave no drawing: everyone else signs by drawing.
		if (!isProfessional(p) && (stroke == null || isBlankImage(stroke))) {
			throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "Dibuje la firma antes de registrarla.");
		}
		if (stroke != null) {
			StoredFile stored = files.store(fileActor, "firma-" + p.id() + ".png", "image/png", FileCategory.DOCUMENT,
					new ByteArrayInputStream(stroke), DocumentPdfService.INTERNAL);
			strokeFile = stored.id();
			strokeSha = stored.sha256();
		}
		String acting = switch (p.role()) {
			case "PATIENT" -> "SELF";
			case "LEGAL_REPRESENTATIVE" -> "REPRESENTATIVE";
			case "WITNESS" -> "WITNESS";
			default -> "PROFESSIONAL";
		};
		repository.insertEvidence(UUID.randomUUID(), doc.id(), p.id(), method, acting, p.fullName(), p.documentType(), p.documentNumber(),
				verification, json.writeValueAsString(verificationDetail), json.writeValueAsString(List.copyOf(accepted)),
				doc.unsignedSha(), strokeFile, strokeSha, recordedBy, contextJson(ctx));
		repository.decideParticipant(p.id(), "SIGNED");
		repository.revokeActiveLinks(p.id());
		for (DecisionInput d : decisions) {
			repository.insertDecision(UUID.randomUUID(), doc.patientId(), doc.id(), p.id(), d.key(), d.decision(), null, null);
		}
		repository.insertEvent(doc.id(), p.id(), "SIGNED", recordedBy, "{\"method\":\"" + method + "\"}");
		audit.record(AuditEventType.DOCUMENT_SIGNED, AuditOutcome.SUCCESS, recordedBy, actorEmail, null,
				Map.of("documentId", doc.id(), "participantId", p.id(), "role", p.role(), "method", method));
		String status = advance(doc, fileActor, recordedBy, actorEmail);
		return new SignResult(status, "SIGNED");
	}

	private SignResult reject(DocRow doc, ParticipantRow p, String reason, UUID actorId, String actorEmail) {
		if (reason != null && reason.length() > 300) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "El motivo es demasiado largo.");
		}
		repository.decideParticipant(p.id(), "REJECTED");
		repository.revokeActiveLinks(p.id());
		Map<String, Object> detail = new LinkedHashMap<>();
		detail.put("hasReason", reason != null && !reason.isBlank());
		repository.insertEvent(doc.id(), p.id(), "REJECTED", actorId, json.writeValueAsString(detail));
		audit.record(AuditEventType.DOCUMENT_REJECTED, AuditOutcome.SUCCESS, actorId, actorEmail, null,
				Map.of("documentId", doc.id(), "participantId", p.id(), "role", p.role(), "required", p.required()));
		String status;
		if (p.required()) {
			repository.revokeActiveLinksOfDocument(doc.id());
			repository.setStatus(doc.id(), "RECHAZADO");
			status = "RECHAZADO";
		}
		else {
			UUID owner = actorId != null ? actorId : repository.find(doc.id()).orElseThrow().issuedBy();
			status = advance(doc, DocumentPdfService.internalActor(owner, actorEmail), actorId, actorEmail);
		}
		return new SignResult(status, "REJECTED");
	}

	/** Moves the document forward after a decision: partially signed, or FIRMADO once nothing more is expected. */
	private String advance(DocRow doc, SonrisaUserDetails fileActor, UUID actorId, String actorEmail) {
		List<ParticipantRow> all = repository.participants(doc.id());
		boolean requiredDone = all.stream().filter(ParticipantRow::required).allMatch(x -> "SIGNED".equals(x.status()));
		boolean optionalPending = all.stream().anyMatch(x -> !x.required() && "PENDING".equals(x.status()));
		if (requiredDone && !optionalPending) {
			finalizeDocument(doc, all, fileActor, actorId, actorEmail);
			return "FIRMADO";
		}
		if (!"PARCIALMENTE_FIRMADO".equals(currentStatus(doc.id())) && all.stream().anyMatch(x -> "SIGNED".equals(x.status()))) {
			repository.setStatus(doc.id(), "PARCIALMENTE_FIRMADO");
		}
		return currentStatus(doc.id());
	}

	/** Closes a document whose required signatures are in, leaving optional participants unsigned. */
	public DocumentService.DocumentView complete(SonrisaUserDetails actor, UUID documentId) {
		DocumentService.requirePermission(actor, SIGN);
		tx.executeWithoutResult(status -> {
			DocRow doc = documents.lockDocument(documentId);
			if (!"PARCIALMENTE_FIRMADO".equals(doc.status())) {
				throw new ApiException(HttpStatus.CONFLICT, "Solo un documento parcialmente firmado puede cerrarse.");
			}
			List<ParticipantRow> all = repository.participants(documentId);
			if (!all.stream().filter(ParticipantRow::required).allMatch(x -> "SIGNED".equals(x.status()))) {
				throw new ApiException(HttpStatus.CONFLICT, "Aún faltan firmas obligatorias.");
			}
			repository.revokeActiveLinksOfDocument(documentId);
			finalizeDocument(doc, all, DocumentPdfService.internalActor(actor.id(), actor.username()), actor.id(), actor.username());
		});
		return documents.view(actor, documentId);
	}

	private void finalizeDocument(DocRow doc, List<ParticipantRow> participants, SonrisaUserDetails fileActor, UUID actorId,
			String actorEmail) {
		VersionInfo version = repository.version(doc.templateVersionId()).orElseThrow();
		List<EvidenceRow> evidence = repository.evidence(doc.id());
		byte[] bytes = pdf.render(doc, version, DocumentService.trace(doc, version), participants, evidence, List.of(), fileActor);
		StoredFile stored = files.store(fileActor, "documento-firmado-" + doc.id() + ".pdf", "application/pdf", FileCategory.DOCUMENT,
				new ByteArrayInputStream(bytes), DocumentPdfService.INTERNAL);
		repository.complete(doc.id(), stored.id(), stored.sha256());
		audit.record(AuditEventType.DOCUMENT_COMPLETED, AuditOutcome.SUCCESS, actorId, actorEmail, null,
				Map.of("documentId", doc.id(), "finalPdfSha256", stored.sha256()));
	}

	private String currentStatus(UUID documentId) {
		return repository.find(documentId).orElseThrow().status();
	}

	// ---- decisions -------------------------------------------------------------------------------------------------

	/** Who answers the AUTORIZO / NO AUTORIZO questions: the representative of a minor, otherwise the patient. */
	private List<DecisionInput> decisionsFor(DocRow doc, ParticipantRow signer, List<DecisionInput> input) {
		List<FieldDef> fields = repository.fields(doc.templateVersionId());
		Set<String> keys = new TreeSet<>();
		fields.stream().filter(f -> "DECISION".equals(f.type())).forEach(f -> keys.add(f.key()));
		boolean hasRepresentative = repository.participants(doc.id()).stream().anyMatch(x -> "LEGAL_REPRESENTATIVE".equals(x.role()));
		String decider = hasRepresentative ? "LEGAL_REPRESENTATIVE" : "PATIENT";
		List<DecisionInput> given = input == null ? List.of() : input;
		if (keys.isEmpty() || !decider.equals(signer.role())) {
			if (!given.isEmpty()) {
				throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "Esta firma no registra decisiones de autorización.");
			}
			return List.of();
		}
		Set<String> answered = new TreeSet<>();
		for (DecisionInput d : given) {
			if (d == null || d.key() == null || !keys.contains(d.key()) || !answered.add(d.key())
					|| d.decision() == null || !(d.decision().equals("AUTHORIZE") || d.decision().equals("DENY"))) {
				throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "Las decisiones de autorización no son válidas.");
			}
		}
		if (!answered.equals(keys)) {
			throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY,
					"Debe responder explícitamente cada autorización (AUTORIZO / NO AUTORIZO); no hay respuesta por defecto.");
		}
		return given;
	}

	private List<DecisionField> decisionQuestions(DocRow doc, ParticipantRow signer) {
		boolean hasRepresentative = repository.participants(doc.id()).stream().anyMatch(x -> "LEGAL_REPRESENTATIVE".equals(x.role()));
		if (!(hasRepresentative ? "LEGAL_REPRESENTATIVE" : "PATIENT").equals(signer.role())) {
			return List.of();
		}
		return repository.fields(doc.templateVersionId()).stream().filter(f -> "DECISION".equals(f.type()))
				.map(f -> new DecisionField(f.key(), f.label())).toList();
	}

	/** Revokes an authorization by recording a new decision that replaces the one in force; nothing is edited. */
	public DocumentService.DocumentView revokeDecision(SonrisaUserDetails actor, UUID documentId, String key, String reason) {
		DocumentService.requirePermission(actor, SIGN);
		if (reason == null || reason.strip().length() < 5 || reason.length() > 500) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "Indique el motivo de la revocación (entre 5 y 500 caracteres).");
		}
		tx.executeWithoutResult(status -> {
			DocRow doc = documents.lockDocument(documentId);
			if (!"FIRMADO".equals(doc.status())) {
				throw new ApiException(HttpStatus.CONFLICT, "Solo se revocan autorizaciones de un documento firmado.");
			}
			DecisionRow current = repository.decisionInForce(documentId, key)
					.orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "No hay una decisión registrada con esa clave."));
			if (!"AUTHORIZE".equals(current.decision())) {
				throw new ApiException(HttpStatus.CONFLICT, "Esa decisión ya no está vigente como autorización.");
			}
			repository.insertDecision(UUID.randomUUID(), doc.patientId(), documentId, current.participantId(), key, "DENY", current.id(),
					reason.strip());
			audit.record(AuditEventType.DOCUMENT_DECISION_REVOKED, AuditOutcome.SUCCESS, actor.id(), actor.username(), null,
					Map.of("documentId", documentId, "decisionKey", key));
		});
		return documents.view(actor, documentId);
	}

	// ---- session controls ------------------------------------------------------------------------------------------

	/**
	 * Adds a row to the session-control table of a signed document (RF-077..081). The target (tooth or wire) is the one the
	 * template's table declares; rows are never edited, a correction is a new row pointing at the one it corrects.
	 */
	public DocumentService.DocumentView recordSession(SonrisaUserDetails actor, UUID documentId, SessionInput in) {
		DocumentService.requirePermission(actor, SIGN);
		if (in == null || in.sessionDate() == null || in.procedureText() == null || in.procedureText().isBlank()
				|| in.procedureText().length() > 300) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "Indique la fecha y el procedimiento de la sesión.");
		}
		if (in.sessionDate().isAfter(representation.today().plusDays(1))) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "La fecha de la sesión no puede ser futura.");
		}
		tx.executeWithoutResult(status -> {
			DocRow doc = documents.lockDocument(documentId);
			if (!"FIRMADO".equals(doc.status())) {
				throw new ApiException(HttpStatus.CONFLICT, "El control por sesión se registra sobre un documento firmado.");
			}
			VersionInfo version = repository.version(doc.templateVersionId()).orElseThrow();
			ControlTarget target = controlTarget(pdf.parse(version));
			if (target == null) {
				throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "Este formato no tiene tabla de control por sesión.");
			}
			if (target == ControlTarget.TOOTH && (in.toothCode() == null || (in.wireText() != null && !in.wireText().isBlank()))) {
				throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "Este formato controla el diente tratado: indique el diente.");
			}
			if (target == ControlTarget.WIRE && (in.wireText() == null || in.wireText().isBlank() || in.toothCode() != null)) {
				throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "Este formato controla el alambre: indique el alambre.");
			}
			if (in.correctsId() != null && (in.correctionReason() == null || in.correctionReason().isBlank())) {
				throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "Una corrección necesita su motivo.");
			}
			if (in.encounterId() != null && (doc.recordId() == null || !repository.encounterBelongsTo(in.encounterId(), doc.recordId()))) {
				throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "La atención no pertenece al paciente.");
			}
			UUID signatureFile = null;
			String signatureSha = null;
			byte[] stroke = decodeStroke(in.strokePng());
			if (stroke != null) {
				StoredFile stored = files.store(DocumentPdfService.internalActor(actor.id(), actor.username()),
						"firma-sesion-" + UUID.randomUUID() + ".png", "image/png", FileCategory.DOCUMENT, new ByteArrayInputStream(stroke),
						DocumentPdfService.INTERNAL);
				signatureFile = stored.id();
				signatureSha = stored.sha256();
			}
			UUID id = UUID.randomUUID();
			repository.insertSessionEntry(id, documentId, doc.patientId(), in.sessionDate(), in.procedureText().strip(),
					in.toothCode(), in.wireText() == null || in.wireText().isBlank() ? null : in.wireText().strip(), actor.id(),
					in.encounterId(), signatureFile, signatureSha, in.correctsId(),
					in.correctionReason() == null ? null : in.correctionReason().strip());
			audit.record(AuditEventType.SESSION_CONTROL_RECORDED, AuditOutcome.SUCCESS, actor.id(), actor.username(), null,
					Map.of("documentId", documentId, "entryId", id, "correction", in.correctsId() != null));
		});
		return documents.view(actor, documentId);
	}

	private static ControlTarget controlTarget(StoredTemplateContent stored) {
		for (DocumentContent.Block b : stored.content().body()) {
			if (b instanceof DocumentContent.SessionControlBlock s) {
				return s.target();
			}
		}
		return null;
	}

	// ---- helpers ---------------------------------------------------------------------------------------------------

	private ParticipantRow openParticipant(DocRow doc, UUID participantId) {
		if (!DocumentService.OPEN.contains(doc.status())) {
			throw new ApiException(HttpStatus.CONFLICT, "El documento no está abierto para firma.");
		}
		ParticipantRow p = repository.participant(participantId).filter(x -> x.documentId().equals(doc.id()))
				.orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "El participante no existe en este documento."));
		if (!"PENDING".equals(p.status())) {
			throw new ApiException(HttpStatus.CONFLICT, "Este participante ya registró su decisión.");
		}
		return p;
	}

	private static boolean isProfessional(ParticipantRow p) {
		return "DENTIST".equals(p.role()) || "ORTHODONTIST".equals(p.role());
	}

	private static byte[] decodeStroke(String base64) {
		if (base64 == null || base64.isBlank()) {
			return null;
		}
		try {
			String clean = base64.startsWith("data:") ? base64.substring(base64.indexOf(',') + 1) : base64;
			byte[] bytes = Base64.getDecoder().decode(clean.strip());
			if (bytes.length == 0 || bytes.length > MAX_STROKE_BYTES || !isDecodablePng(bytes)) {
				throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "La imagen de la firma no es válida.");
			}
			return bytes;
		}
		catch (IllegalArgumentException ex) {
			throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "La imagen de la firma no es válida.");
		}
	}

	/** Whether every pixel looks the same once laid over white paper, so nothing would be seen printed. Expects a decodable PNG. */
	private static boolean isBlankImage(byte[] png) {
		try {
			var image = javax.imageio.ImageIO.read(new ByteArrayInputStream(png));
			int first = overWhite(image.getRGB(0, 0));
			for (int y = 0; y < image.getHeight(); y++) {
				for (int x = 0; x < image.getWidth(); x++) {
					if (overWhite(image.getRGB(x, y)) != first) {
						return false;
					}
				}
			}
			return true;
		}
		catch (java.io.IOException ex) {
			throw new java.io.UncheckedIOException(ex);
		}
	}

	private static int overWhite(int argb) {
		int alpha = argb >>> 24;
		int rgb = 0;
		for (int shift = 16; shift >= 0; shift -= 8) {
			int channel = (argb >> shift) & 0xFF;
			rgb |= ((channel * alpha + 255 * (255 - alpha)) / 255) << shift;
		}
		return rgb;
	}

	private static final byte[] PNG_MAGIC = { (byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A };
	private static final int MAX_STROKE_SIDE = 4000;

	/**
	 * A signature image is accepted only if it really is a PNG that can be decoded completely (signature bytes, CRCs, pixel data),
	 * so a corrupt image is refused here, before anything is stored or drawn, and never half-signs a document.
	 */
	static boolean isDecodablePng(byte[] bytes) {
		if (bytes.length < PNG_MAGIC.length) {
			return false;
		}
		for (int i = 0; i < PNG_MAGIC.length; i++) {
			if (bytes[i] != PNG_MAGIC[i]) {
				return false;
			}
		}
		try (var in = javax.imageio.ImageIO.createImageInputStream(new ByteArrayInputStream(bytes))) {
			var readers = javax.imageio.ImageIO.getImageReadersByFormatName("png");
			if (in == null || !readers.hasNext()) {
				return false;
			}
			var reader = readers.next();
			try {
				reader.setInput(in, true, true);
				int w = reader.getWidth(0);
				int h = reader.getHeight(0);
				if (w < 1 || h < 1 || w > MAX_STROKE_SIDE || h > MAX_STROKE_SIDE) {
					return false;
				}
				return reader.read(0) != null;
			}
			finally {
				reader.dispose();
			}
		}
		catch (java.io.IOException | RuntimeException ex) {
			return false;
		}
	}

	private String contextJson(ClientContext ctx) {
		Map<String, Object> m = new LinkedHashMap<>();
		if (ctx != null) {
			m.put("ip", ctx.ip() == null ? null : truncate(ctx.ip(), 45));
			m.put("userAgent", ctx.userAgent() == null ? null : truncate(ctx.userAgent(), 200));
		}
		return json.writeValueAsString(m);
	}

	private static String truncate(String s, int max) {
		return s.length() <= max ? s : s.substring(0, max);
	}

	private String randomToken() {
		byte[] bytes = new byte[32];
		random.nextBytes(bytes);
		return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
	}

	/** Six digits alone are found by trying them all; bound to the token (never stored) the hash reveals nothing by itself. */
	private static String otpHash(String token, String otp) {
		return sha256(token + ":" + otp);
	}

	static String sha256(String value) {
		try {
			return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
		}
		catch (NoSuchAlgorithmException ex) {
			throw new IllegalStateException("SHA-256 is not available", ex);
		}
	}
}
