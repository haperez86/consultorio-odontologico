package com.sonrisa.documents.issuance;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import java.nio.charset.StandardCharsets;

import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;
import org.springframework.web.bind.annotation.RestController;

import com.sonrisa.documents.issuance.DocumentService.CreateRequest;
import com.sonrisa.documents.issuance.DocumentService.DocumentView;
import com.sonrisa.documents.issuance.DocumentService.SummaryView;
import com.sonrisa.documents.issuance.SigningService.ClientContext;
import com.sonrisa.documents.issuance.SigningService.LinkIssued;
import com.sonrisa.documents.issuance.SigningService.SessionInput;
import com.sonrisa.documents.issuance.SigningService.SignRequest;
import com.sonrisa.documents.issuance.SigningService.SignResult;
import com.sonrisa.identity.domain.SonrisaUserDetails;
import com.sonrisa.storage.application.VerifiedDownload;
import com.sonrisa.shared.web.ApiException;

import jakarta.servlet.http.HttpServletRequest;

/**
 * Issued documents and their signing (FL-12..16). Every method is protected by its permission here and checked again in the
 * services. Documents are only reachable through this API: no file is ever served from a public URL.
 */
@RestController
@RequestMapping("/api/patient-documents")
class PatientDocumentController {

	private static final String READ = "hasAnyAuthority('document:read','document:issue')";
	private static final String ISSUE = "hasAuthority('document:issue')";
	private static final String SIGN = "hasAuthority('document:sign')";
	private static final String ANNUL = "hasAuthority('document:annul')";

	private final DocumentService documents;
	private final SigningService signing;
	private final DocumentDeliveryService delivery;
	private final DocumentApprovalService approvals;

	PatientDocumentController(DocumentService documents, SigningService signing, DocumentDeliveryService delivery,
			DocumentApprovalService approvals) {
		this.approvals = approvals;
		this.documents = documents;
		this.signing = signing;
		this.delivery = delivery;
	}

	record FieldsRequest(Map<String, Object> values) {
	}

	record ReasonRequest(String reason) {
	}

	@PostMapping
	@PreAuthorize(ISSUE)
	@ResponseStatus(HttpStatus.CREATED)
	DocumentView create(@AuthenticationPrincipal SonrisaUserDetails actor, @RequestBody CreateRequest request) {
		return documents.create(actor, request);
	}

	@GetMapping
	@PreAuthorize(READ)
	List<SummaryView> byPatient(@AuthenticationPrincipal SonrisaUserDetails actor, @RequestParam UUID patientId,
			@RequestParam(required = false) UUID treatmentItemId) {
		return documents.listForPatient(actor, patientId, treatmentItemId);
	}

	record ProfessionalStatusView(String status, boolean verified, String message) {
	}

	/** Whether the caller's professional profile is verified; the screen warns before a document is started. */
	@GetMapping("/professional-status")
	@PreAuthorize(ISSUE)
	ProfessionalStatusView professionalStatus(@AuthenticationPrincipal SonrisaUserDetails actor) {
		var lookup = documents.professionalStatus(actor);
		return new ProfessionalStatusView(lookup.status().name(), lookup.isVerified(), lookup.userMessage());
	}

	@GetMapping("/{id}/clinical-suggestions")
	@PreAuthorize(READ)
	List<DocumentService.ClinicalSuggestion> clinicalSuggestions(@AuthenticationPrincipal SonrisaUserDetails actor, @PathVariable UUID id) {
		return documents.clinicalSuggestions(actor, id);
	}

	@GetMapping("/{id}")
	@PreAuthorize(READ)
	DocumentView get(@AuthenticationPrincipal SonrisaUserDetails actor, @PathVariable UUID id) {
		return documents.view(actor, id);
	}

	@PutMapping("/{id}/fields")
	@PreAuthorize(ISSUE)
	DocumentView fields(@AuthenticationPrincipal SonrisaUserDetails actor, @PathVariable UUID id, @RequestBody FieldsRequest request) {
		return documents.updateFields(actor, id, request.values());
	}

	record SelectionsRequest(java.util.Map<String, DocumentService.SelectionInput> selections) {
	}

	/** The dentist confirms the clinical selections (arch, treatment, extractions...) of the format; nothing is selected by default. */
	@PutMapping("/{id}/selections")
	@PreAuthorize(ISSUE)
	DocumentView selections(@AuthenticationPrincipal SonrisaUserDetails actor, @PathVariable UUID id, @RequestBody SelectionsRequest request) {
		return documents.updateSelections(actor, id, request.selections());
	}

	/** Orthodontic data of the document (V20): what is missing, or the snapshot frozen when it was issued. */
	@GetMapping("/{id}/clinical-values")
	@PreAuthorize(READ)
	DocumentService.ClinicalValuesView clinicalValues(@AuthenticationPrincipal SonrisaUserDetails actor, @PathVariable UUID id) {
		return documents.clinicalValues(actor, id);
	}

	@GetMapping("/{id}/preview")
	@PreAuthorize(ISSUE)
	ResponseEntity<byte[]> preview(@AuthenticationPrincipal SonrisaUserDetails actor, @PathVariable UUID id) {
		return pdf(documents.preview(actor, id));
	}

	@PostMapping("/{id}/issue")
	@PreAuthorize(ISSUE)
	DocumentView issue(@AuthenticationPrincipal SonrisaUserDetails actor, @PathVariable UUID id) {
		return documents.issue(actor, id);
	}

	@PostMapping("/{id}/expire")
	@PreAuthorize(ISSUE)
	DocumentView expire(@AuthenticationPrincipal SonrisaUserDetails actor, @PathVariable UUID id) {
		return documents.expire(actor, id);
	}

	@PostMapping("/{id}/annul")
	@PreAuthorize(ANNUL)
	DocumentView annul(@AuthenticationPrincipal SonrisaUserDetails actor, @PathVariable UUID id, @RequestBody ReasonRequest request) {
		return documents.annul(actor, id, request == null ? null : request.reason());
	}

	@PostMapping("/{id}/complete")
	@PreAuthorize(SIGN)
	DocumentView complete(@AuthenticationPrincipal SonrisaUserDetails actor, @PathVariable UUID id) {
		return signing.complete(actor, id);
	}

	@PostMapping("/{id}/participants/{participantId}/sign")
	@PreAuthorize(SIGN)
	SignResult sign(@AuthenticationPrincipal SonrisaUserDetails actor, @PathVariable UUID id, @PathVariable UUID participantId,
			@RequestBody SignRequest request, @RequestHeader(value = "User-Agent", required = false) String userAgent,
			HttpServletRequest http) {
		return signing.signInPerson(actor, id, participantId, request, new ClientContext(http.getRemoteAddr(), userAgent));
	}

	@PostMapping("/{id}/participants/{participantId}/reject")
	@PreAuthorize(SIGN)
	SignResult reject(@AuthenticationPrincipal SonrisaUserDetails actor, @PathVariable UUID id, @PathVariable UUID participantId,
			@RequestBody(required = false) ReasonRequest request) {
		return signing.rejectInPerson(actor, id, participantId, request == null ? null : request.reason());
	}

	/** Creates the one-time remote link. Delivery is SIMULATED until phase 4: the secrets are returned only when the echo is on. */
	@PostMapping("/{id}/participants/{participantId}/signing-link")
	@PreAuthorize(SIGN)
	@ResponseStatus(HttpStatus.CREATED)
	LinkIssued createLink(@AuthenticationPrincipal SonrisaUserDetails actor, @PathVariable UUID id, @PathVariable UUID participantId) {
		return signing.createLink(actor, id, participantId);
	}

	@DeleteMapping("/{id}/participants/{participantId}/signing-link")
	@PreAuthorize(SIGN)
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void revokeLink(@AuthenticationPrincipal SonrisaUserDetails actor, @PathVariable UUID id, @PathVariable UUID participantId) {
		signing.revokeLink(actor, id, participantId);
	}

	@PostMapping("/{id}/decisions/{key}/revoke")
	@PreAuthorize(SIGN)
	DocumentView revokeDecision(@AuthenticationPrincipal SonrisaUserDetails actor, @PathVariable UUID id, @PathVariable String key,
			@RequestBody ReasonRequest request) {
		return signing.revokeDecision(actor, id, key, request == null ? null : request.reason());
	}

	@PostMapping("/{id}/session-controls")
	@PreAuthorize(SIGN)
	@ResponseStatus(HttpStatus.CREATED)
	DocumentView sessionControl(@AuthenticationPrincipal SonrisaUserDetails actor, @PathVariable UUID id, @RequestBody SessionInput request) {
		return signing.recordSession(actor, id, request);
	}

	/** {@code disposition=inline} shows the PDF on screen and is audited as a view; the default {@code attachment} is a download. The signed PDF ({@code file=final}, default), the one issued for signing ({@code file=issued}) or the registered filled copy ({@code file=filled}, V19); hash verified before sending. */
	@GetMapping("/{id}/pdf")
	@PreAuthorize("hasAnyAuthority('document:read','document:sign')")
	ResponseEntity<StreamingResponseBody> download(@AuthenticationPrincipal SonrisaUserDetails actor, @PathVariable UUID id,
			@RequestParam(name = "file", defaultValue = "final") String file,
			@RequestParam(name = "disposition", defaultValue = "attachment") String disposition) {
		if (!"inline".equals(disposition) && !"attachment".equals(disposition)) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "El parámetro disposition debe ser inline o attachment.");
		}
		DocumentDeliveryService.Delivery opened = delivery.open(actor, id, file);
		boolean original = DocumentDeliveryService.ORIGINAL.equals(opened.kind());
		String suffix = original ? "-formato-original.docx" : DocumentDeliveryService.FILLED.equals(opened.kind()) ? "-copia-diligenciada.pdf"
				: (DocumentDeliveryService.ISSUED.equals(opened.kind()) ? "-emitido.pdf" : "-firmado.pdf");
		// Only PDFs can be shown on screen; the original DOCX is always a file to save.
		boolean inline = "inline".equals(disposition) && !original;
		String filename = "documento-" + id + suffix;
		ContentDisposition contentDisposition = (inline ? ContentDisposition.inline() : ContentDisposition.attachment())
				.filename(filename, StandardCharsets.UTF_8).build();
		StreamingResponseBody body = out -> {
			VerifiedDownload stream = opened.stream();
			try (stream) {
				stream.writeTo(out);
			}
			if (inline) {
				delivery.viewed(actor, opened);
			}
			else {
				delivery.downloaded(actor, opened);
			}
		};
		return ResponseEntity.ok().contentType(original ? MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.wordprocessingml.document") : MediaType.APPLICATION_PDF)
				.contentLength(opened.stream().metadata().sizeBytes())
				.header(HttpHeaders.CONTENT_DISPOSITION, contentDisposition.toString()).header("X-Content-Type-Options", "nosniff")
				.cacheControl(CacheControl.noStore()).body(body);
	}

	/** V22: formal approval of the issued document by its responsible dentist, required before any signature. */
	@GetMapping("/{id}/approval")
	@PreAuthorize(READ)
	DocumentApprovalService.ApprovalView approval(@AuthenticationPrincipal SonrisaUserDetails actor, @PathVariable UUID id) {
		return approvals.view(actor, id);
	}

	@GetMapping("/{id}/approval/history")
	@PreAuthorize(READ)
	List<DocumentApprovalService.TrailEntry> approvalHistory(@AuthenticationPrincipal SonrisaUserDetails actor, @PathVariable UUID id) {
		return approvals.history(actor, id);
	}

	@PostMapping("/{id}/approval/approve")
	@PreAuthorize(ISSUE)
	DocumentApprovalService.ApprovalView approve(@AuthenticationPrincipal SonrisaUserDetails actor, @PathVariable UUID id,
			@RequestBody DocumentApprovalService.ApproveRequest request) {
		return approvals.approve(actor, id, request);
	}

	@PostMapping("/{id}/approval/return")
	@PreAuthorize(ISSUE)
	DocumentApprovalService.ApprovalView returnForCorrection(@AuthenticationPrincipal SonrisaUserDetails actor, @PathVariable UUID id,
			@RequestBody ReasonRequest request) {
		return approvals.requestCorrection(actor, id, request == null ? null : request.reason());
	}

	/** Integrity check of the whole chain (template version, issued PDF, evidence, final PDF); it is recorded as VERIFIED. */
	@PostMapping("/{id}/verify")
	@PreAuthorize("hasAuthority('document:read')")
	DocumentDeliveryService.Verification verify(@AuthenticationPrincipal SonrisaUserDetails actor, @PathVariable UUID id) {
		return delivery.verify(actor, id);
	}

	private static ResponseEntity<byte[]> pdf(byte[] bytes) {
		return ResponseEntity.ok().contentType(MediaType.APPLICATION_PDF).cacheControl(CacheControl.noStore())
				.header("X-Content-Type-Options", "nosniff").body(bytes);
	}
}
