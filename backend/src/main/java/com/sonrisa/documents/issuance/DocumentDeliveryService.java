package com.sonrisa.documents.issuance;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.sonrisa.audit.application.AuditService;
import com.sonrisa.audit.domain.AuditEventType;
import com.sonrisa.audit.domain.AuditOutcome;
import com.sonrisa.documents.issuance.DocumentRepository.DocRow;
import com.sonrisa.documents.issuance.DocumentRepository.EvidenceRow;
import com.sonrisa.documents.issuance.DocumentRepository.FileMeta;
import com.sonrisa.documents.issuance.DocumentRepository.ParticipantRow;
import com.sonrisa.documents.issuance.DocumentRepository.VersionHashes;
import com.sonrisa.identity.domain.SonrisaUserDetails;
import com.sonrisa.shared.web.ApiException;
import com.sonrisa.storage.application.FileService;
import com.sonrisa.storage.application.VerifiedDownload;
import tools.jackson.databind.json.JsonMapper;

/**
 * Delivery and verification of the PDFs of a document. Both PDFs (the one issued for signing and the final signed one) are
 * private files: they only leave through here, after the permission check, with their hash verified before the first byte
 * is sent. A document that is already signed is never regenerated: what is delivered is what was stored when it was signed,
 * whatever the template says today.
 */
@Service
public class DocumentDeliveryService {

	public static final String ISSUED = "issued";
	public static final String FILLED = "filled";
	public static final String FINAL = "final";
	/** The untouched DOCX of the exact template version the document was issued from. */
	public static final String ORIGINAL = "original";

	public record Delivery(VerifiedDownload stream, String kind, UUID documentId) {
	}

	/** One PDF checked against the document row, the file registry and the bytes on disk. */
	public record FileCheck(String kind, String documentSha256, String registrySha256, String actualStatus, boolean valid) {
	}

	public record EvidenceCheck(UUID participantId, String role, String method, Instant signedAt, String documentSha256,
			boolean pointsAtIssuedPdf) {
	}

	public record Verification(UUID documentId, String status, UUID templateVersionId, int versionNo, String templateOriginalSha256,
			String templateContentSha256, FileCheck issuedPdf, FileCheck finalPdf, List<EvidenceCheck> evidence, boolean valid,
			List<String> problems, Instant checkedAt, FileCheck originalDocx, int signatureImagesChecked, FileCheck filledCopy) {
	}

	private final DocumentRepository repository;
	private final FileService files;
	private final AuditService audit;
	private final JsonMapper json;
	private final DocumentPdfService pdfs;
	private final TransactionTemplate tx;

	DocumentDeliveryService(DocumentRepository repository, FileService files, AuditService audit,
			JsonMapper json, DocumentPdfService pdfs, PlatformTransactionManager transactionManager) {
		this.pdfs = pdfs;
		this.repository = repository;
		this.files = files;
		this.audit = audit;
		this.json = json;
		this.tx = new TransactionTemplate(transactionManager);
	}

	/**
	 * Opens a PDF for download. The signed PDF needs {@code document:read}; the one issued for signing is also readable by
	 * those who sign. The download is recorded once the whole file went out and its hash was confirmed (see {@link #downloaded}).
	 */
	public Delivery open(SonrisaUserDetails actor, UUID documentId, String kind) {
		if (ORIGINAL.equals(kind)) {
			return openOriginal(actor, documentId);
		}
		if (FILLED.equals(kind)) {
			return openFilledCopy(actor, documentId);
		}
		boolean wantsFinal = !ISSUED.equals(kind);
		if (wantsFinal) {
			DocumentService.requirePermission(actor, DocumentService.READ);
		}
		else if (!DocumentService.has(actor, DocumentService.READ) && !DocumentService.has(actor, SigningService.SIGN)) {
			throw new AccessDeniedException("Missing permission " + DocumentService.READ);
		}
		DocRow doc = repository.find(documentId).orElseThrow(DocumentService::notFound);
		UUID fileId = wantsFinal ? doc.finalFileId() : doc.unsignedFileId();
		if (fileId == null) {
			throw new ApiException(HttpStatus.CONFLICT, wantsFinal ? "El documento aún no tiene PDF firmado." : "El documento aún no fue emitido.");
		}
		VerifiedDownload stream = files.open(DocumentPdfService.internalActor(actor.id(), actor.username()), fileId, DocumentPdfService.INTERNAL);
		return new Delivery(stream, wantsFinal ? FINAL : ISSUED, documentId);
	}

	/** The registered filled copy (V19): same readers as the issued PDF; its hash and its link to the document are checked before sending. */
	private Delivery openFilledCopy(SonrisaUserDetails actor, UUID documentId) {
		if (!DocumentService.has(actor, DocumentService.READ) && !DocumentService.has(actor, SigningService.SIGN)) {
			throw new AccessDeniedException("Missing permission " + DocumentService.READ);
		}
		DocRow doc = repository.find(documentId).orElseThrow(DocumentService::notFound);
		var copy = repository.filledCopy(documentId).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND,
				"Este documento no tiene una copia diligenciada registrada."));
		if (!copy.templateVersionId().equals(doc.templateVersionId()) || !copy.fileId().equals(doc.unsignedFileId())
				|| !copy.sha256().equals(doc.unsignedSha())) {
			throw new ApiException(HttpStatus.CONFLICT, "La copia diligenciada no coincide con el documento emitido. No se entrega.");
		}
		return new Delivery(files.open(DocumentPdfService.internalActor(actor.id(), actor.username()), copy.fileId(), DocumentPdfService.INTERNAL),
				FILLED, documentId);
	}

	/** The DOCX of the template version this document was issued from, checked against its recorded hash before sending. */
	private Delivery openOriginal(SonrisaUserDetails actor, UUID documentId) {
		DocumentService.requirePermission(actor, DocumentService.READ);
		DocRow doc = repository.find(documentId).orElseThrow(DocumentService::notFound);
		UUID fileId = repository.version(doc.templateVersionId()).orElseThrow().originalFileId();
		if (fileId == null) {
			throw new ApiException(HttpStatus.CONFLICT, "La plantilla de este documento no conserva un original.");
		}
		return new Delivery(files.open(DocumentPdfService.internalActor(actor.id(), actor.username()), fileId, DocumentPdfService.INTERNAL),
				ORIGINAL, documentId);
	}

	/**
	 * Records that a PDF was opened on screen (inline). It is audited but it is NOT a download: no {@code DOWNLOADED}
	 * document event is written, so the document history only counts files that were really saved or sent.
	 */
	public void viewed(SonrisaUserDetails actor, Delivery delivery) {
		tx.executeWithoutResult(status -> audit.record(AuditEventType.DOCUMENT_VIEWED, AuditOutcome.SUCCESS, actor.id(),
				actor.username(), null, Map.of("documentId", delivery.documentId(), "file", delivery.kind())));
	}

	/** Records the download after the last byte went out and the hash was confirmed. */
	public void downloaded(SonrisaUserDetails actor, Delivery delivery) {
		tx.executeWithoutResult(status -> {
			repository.insertEvent(delivery.documentId(), null, "DOWNLOADED", actor.id(), "{\"file\":\"" + delivery.kind() + "\"}");
			audit.record(AuditEventType.DOCUMENT_DOWNLOADED, AuditOutcome.SUCCESS, actor.id(), actor.username(), null,
					Map.of("documentId", delivery.documentId(), "file", delivery.kind()));
		});
	}

	/**
	 * Re-checks the whole chain of one document: the template version it was issued from, the issued PDF, the signatures'
	 * evidence and the final PDF. A broken link is reported, not thrown: the answer to "is this document intact?" can be no.
	 */
	public Verification verify(SonrisaUserDetails actor, UUID documentId) {
		DocumentService.requirePermission(actor, DocumentService.READ);
		DocRow doc = repository.find(documentId).orElseThrow(DocumentService::notFound);
		List<String> problems = new ArrayList<>();
		VersionHashes hashes = repository.versionHashes(doc.templateVersionId()).orElseThrow();
		var version = repository.version(doc.templateVersionId()).orElseThrow();

		FileCheck issued = doc.unsignedFileId() == null ? null : check(actor, ISSUED, doc.unsignedFileId(), doc.unsignedSha(), problems);
		FileCheck fin = doc.finalFileId() == null ? null : check(actor, FINAL, doc.finalFileId(), doc.finalSha(), problems);
		// The template original the document came from: registry, hash and bytes (an update of the template adds a version, it never edits this one).
		FileCheck original = version.originalFileId() == null ? null
				: check(actor, ORIGINAL, version.originalFileId(), hashes.originalSha256(), problems, "TEMPLATE_ORIGINAL_DOCX");
		// A PDF of the fidelity path records which original it was made from; it must be the one of this version.
		if (issued != null && issued.valid()) {
			String madeFrom = FidelityPdfService.provenance(pdfs.read(doc.unsignedFileId(), DocumentPdfService.internalActor(actor.id(), actor.username())))
					.get(FidelityPdfService.ORIGINAL_KEY);
			if (madeFrom != null && !madeFrom.equals(hashes.originalSha256())) {
				problems.add("ISSUED_PDF_NOT_MADE_FROM_THIS_TEMPLATE_ORIGINAL");
			}
			// V18: the map and base PDF frozen with the document are the ones recorded inside its issued PDF
			var frozen = repository.frozenAssets(documentId);
			var made = FidelityPdfService.provenance(pdfs.read(doc.unsignedFileId(), DocumentPdfService.internalActor(actor.id(), actor.username())));
			if (frozen.fieldmapSha256() != null && !frozen.fieldmapSha256().equals(made.get(FidelityPdfService.MAP_KEY))) {
				problems.add("ISSUED_PDF_NOT_MADE_WITH_FROZEN_FIELD_MAP");
			}
			if (frozen.basePdfSha256() != null && !frozen.basePdfSha256().equals(made.get(FidelityPdfService.BASE_KEY))) {
				problems.add("ISSUED_PDF_NOT_MADE_WITH_FROZEN_BASE_PDF");
			}
		}

		// V19: the registered filled copy is the issued PDF, made from this version's map and base PDF
		FileCheck filled = null;
		var copy = repository.filledCopy(documentId).orElse(null);
		if (copy != null) {
			filled = check(actor, FILLED, copy.fileId(), copy.sha256(), problems, "FILLED_COPY");
			var frozen = repository.frozenAssets(documentId);
			if (!copy.templateVersionId().equals(doc.templateVersionId())) {
				problems.add("FILLED_COPY_WRONG_TEMPLATE_VERSION");
			}
			if (!copy.fileId().equals(doc.unsignedFileId()) || !copy.sha256().equals(doc.unsignedSha())) {
				problems.add("FILLED_COPY_NOT_THE_ISSUED_PDF");
			}
			if (!copy.fieldmapSha256().equals(frozen.fieldmapSha256()) || !copy.basePdfSha256().equals(frozen.basePdfSha256())) {
				problems.add("FILLED_COPY_ASSETS_DIFFER_FROM_DOCUMENT");
			}
		}

		List<ParticipantRow> participants = repository.participants(documentId);
		List<EvidenceCheck> evidence = new ArrayList<>();
		for (EvidenceRow e : repository.evidence(documentId)) {
			boolean ok = doc.unsignedSha() != null && doc.unsignedSha().equals(e.documentSha256());
			String role = participants.stream().filter(p -> p.id().equals(e.participantId())).map(ParticipantRow::role).findFirst().orElse("?");
			evidence.add(new EvidenceCheck(e.participantId(), role, e.method(), e.signedAt().toInstant(), e.documentSha256(), ok));
			if (!ok) {
				problems.add("EVIDENCE_DOES_NOT_MATCH_ISSUED_PDF:" + e.participantId());
			}
		}
		int strokes = 0;
		for (EvidenceRow e : repository.evidence(documentId)) {
			if (e.strokeFileId() != null) {
				strokes++;
				check(actor, "stroke", e.strokeFileId(), e.strokeSha256(), problems, "SIGNATURE_IMAGE");
			}
		}
		for (ParticipantRow p : participants) {
			boolean signed = "SIGNED".equals(p.status());
			boolean hasEvidence = evidence.stream().anyMatch(e -> e.participantId().equals(p.id()));
			if (signed != hasEvidence) {
				problems.add("EVIDENCE_MISSING_OR_UNEXPECTED:" + p.id());
			}
		}
		if ("FIRMADO".equals(doc.status()) && fin == null) {
			problems.add("FINAL_PDF_MISSING");
		}
		boolean valid = problems.isEmpty();

		Verification result = new Verification(documentId, doc.status(), doc.templateVersionId(), version.versionNo(),
				hashes.originalSha256(), hashes.contentSha256(), issued, fin, List.copyOf(evidence), valid, List.copyOf(problems), Instant.now(),
				original, strokes, filled);
		tx.executeWithoutResult(status -> {
			Map<String, Object> detail = new LinkedHashMap<>();
			detail.put("valid", valid);
			detail.put("problems", problems);
			repository.insertEvent(documentId, null, "VERIFIED", actor.id(), json.writeValueAsString(detail));
			audit.record(AuditEventType.DOCUMENT_VERIFIED, valid ? AuditOutcome.SUCCESS : AuditOutcome.FAILURE, actor.id(), actor.username(), null,
					Map.of("documentId", documentId, "valid", valid, "problemCount", problems.size()));
		});
		return result;
	}

	private FileCheck check(SonrisaUserDetails actor, String kind, UUID fileId, String documentSha, List<String> problems) {
		return check(actor, kind, fileId, documentSha, problems, kind.toUpperCase() + "_PDF");
	}

	private FileCheck check(SonrisaUserDetails actor, String kind, UUID fileId, String documentSha, List<String> problems, String code) {
		FileMeta meta = repository.fileMeta(fileId).orElse(null);
		String registry = meta == null ? null : meta.sha256();
		if (meta == null || meta.deleted()) {
			problems.add(code + "_MISSING_FROM_REGISTRY");
			return new FileCheck(kind, documentSha, registry, "MISSING", false);
		}
		if (!meta.sha256().equals(documentSha)) {
			problems.add(code + "_HASH_DIFFERS_FROM_DOCUMENT");
		}
		String actual = "OK";
		try (VerifiedDownload ignored = files.open(DocumentPdfService.internalActor(actor.id(), actor.username()), fileId, DocumentPdfService.INTERNAL)) {
			// Opening verifies size and SHA-256 against the registry; nothing else to do.
		}
		catch (ApiException | java.io.IOException ex) {
			actual = "BYTES_ALTERED_OR_MISSING";
			problems.add(code + "_BYTES_ALTERED_OR_MISSING");
		}
		boolean valid = "OK".equals(actual) && meta.sha256().equals(documentSha);
		return new FileCheck(kind, documentSha, registry, actual, valid);
	}
}
