package com.sonrisa.documents.templates;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

import com.sonrisa.documents.templates.TemplateService.CatalogEntry;
import com.sonrisa.documents.templates.TemplateService.FieldInput;
import com.sonrisa.documents.templates.TemplateService.NewTemplate;
import com.sonrisa.documents.templates.TemplateService.SignerInput;
import com.sonrisa.documents.templates.TemplateService.TemplateDetail;
import com.sonrisa.documents.templates.TemplateService.VersionDetail;
import com.sonrisa.identity.domain.SonrisaUserDetails;
import com.sonrisa.storage.application.VerifiedDownload;
import com.sonrisa.storage.domain.StoredFile;

/** Template library API (RF-051..060). Authorization is enforced here and again in the service. */
@RestController
@RequestMapping("/api/document-templates")
class TemplateController {

	private static final String READ_OR_ISSUE = "hasAnyAuthority('template:manage','document:issue')";
	private static final String MANAGE = "hasAuthority('template:manage')";
	private static final String APPROVE = "hasAuthority('template:approve')";

	private final TemplateService service;

	TemplateController(TemplateService service) {
		this.service = service;
	}

	record FieldsRequest(List<FieldInput> fields) {
	}

	record SignersRequest(List<SignerInput> signers) {
	}

	record ReturnRequest(String reason) {
	}

	record ApproveRequest(boolean signersConfirmed, java.time.LocalDate validFrom, java.time.LocalDate validUntil) {
	}

	@GetMapping
	@PreAuthorize(READ_OR_ISSUE)
	List<CatalogEntry> catalog(@AuthenticationPrincipal SonrisaUserDetails actor) {
		return service.catalog(actor);
	}

	@PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
	@PreAuthorize(MANAGE)
	@ResponseStatus(HttpStatus.CREATED)
	VersionDetail create(@AuthenticationPrincipal SonrisaUserDetails actor, @RequestParam String code,
			@RequestParam String name, @RequestParam String docClass, @RequestParam("file") MultipartFile file)
			throws IOException {
		return service.upload(actor, null, new NewTemplate(code, name, docClass), file.getOriginalFilename(), file.getBytes());
	}

	@GetMapping("/{id}")
	@PreAuthorize(MANAGE)
	TemplateDetail detail(@AuthenticationPrincipal SonrisaUserDetails actor, @PathVariable UUID id) {
		return service.template(actor, id);
	}

	@PostMapping(value = "/{id}/versions", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
	@PreAuthorize(MANAGE)
	@ResponseStatus(HttpStatus.CREATED)
	VersionDetail newVersion(@AuthenticationPrincipal SonrisaUserDetails actor, @PathVariable UUID id,
			@RequestParam("file") MultipartFile file) throws IOException {
		return service.upload(actor, id, null, file.getOriginalFilename(), file.getBytes());
	}

	@GetMapping("/{id}/versions/{versionId}")
	@PreAuthorize(READ_OR_ISSUE)
	VersionDetail version(@AuthenticationPrincipal SonrisaUserDetails actor, @PathVariable UUID id,
			@PathVariable UUID versionId) {
		return service.version(actor, id, versionId);
	}

	@GetMapping("/{id}/versions/{versionId}/import-review")
	@PreAuthorize(MANAGE)
	TemplateService.ImportReviewView importReview(@AuthenticationPrincipal SonrisaUserDetails actor, @PathVariable UUID id,
			@PathVariable UUID versionId) {
		return service.importReview(actor, id, versionId);
	}

	@PutMapping("/{id}/versions/{versionId}/fields")
	@PreAuthorize(MANAGE)
	VersionDetail fields(@AuthenticationPrincipal SonrisaUserDetails actor, @PathVariable UUID id,
			@PathVariable UUID versionId, @RequestBody FieldsRequest request) {
		return service.replaceFields(actor, id, versionId, request.fields());
	}

	@PutMapping("/{id}/versions/{versionId}/signers")
	@PreAuthorize(MANAGE)
	VersionDetail signers(@AuthenticationPrincipal SonrisaUserDetails actor, @PathVariable UUID id,
			@PathVariable UUID versionId, @RequestBody SignersRequest request) {
		return service.replaceSigners(actor, id, versionId, request.signers());
	}

	@PostMapping("/{id}/versions/{versionId}/submit")
	@PreAuthorize(MANAGE)
	VersionDetail submit(@AuthenticationPrincipal SonrisaUserDetails actor, @PathVariable UUID id,
			@PathVariable UUID versionId) {
		return service.submit(actor, id, versionId);
	}

	@PostMapping("/{id}/versions/{versionId}/return")
	@PreAuthorize(APPROVE)
	VersionDetail returnToDraft(@AuthenticationPrincipal SonrisaUserDetails actor, @PathVariable UUID id,
			@PathVariable UUID versionId, @RequestBody ReturnRequest request) {
		return service.returnToDraft(actor, id, versionId, request == null ? null : request.reason());
	}

	@PostMapping("/{id}/versions/{versionId}/approve")
	@PreAuthorize(APPROVE)
	VersionDetail approve(@AuthenticationPrincipal SonrisaUserDetails actor, @PathVariable UUID id,
			@PathVariable UUID versionId, @RequestBody ApproveRequest request) {
		return service.approve(actor, id, versionId, request != null && request.signersConfirmed(),
				request == null ? null : request.validFrom(), request == null ? null : request.validUntil());
	}

	/** V18: attaches the reviewed field map to a version that was never approved; builds and stores its base PDF. */
	@PutMapping("/{id}/versions/{versionId}/fieldmap")
	@PreAuthorize(MANAGE)
	VersionDetail attachFieldMap(@AuthenticationPrincipal SonrisaUserDetails actor, @PathVariable UUID id,
			@PathVariable UUID versionId, @RequestBody tools.jackson.databind.JsonNode map) {
		return service.attachFieldMap(actor, id, versionId, map);
	}

	@GetMapping("/{id}/versions/{versionId}/fidelity/verify")
	@PreAuthorize(MANAGE)
	com.sonrisa.documents.fidelity.TemplateFidelityService.Verification verifyAssets(
			@AuthenticationPrincipal SonrisaUserDetails actor, @PathVariable UUID id, @PathVariable UUID versionId) {
		return service.verifyAssets(actor, id, versionId);
	}

	@GetMapping(value = "/{id}/versions/{versionId}/fieldmap", produces = MediaType.APPLICATION_JSON_VALUE)
	@PreAuthorize(MANAGE)
	ResponseEntity<String> storedMap(@AuthenticationPrincipal SonrisaUserDetails actor, @PathVariable UUID id,
			@PathVariable UUID versionId) {
		return ResponseEntity.ok().cacheControl(CacheControl.noStore()).header("X-Content-Type-Options", "nosniff")
				.body(service.storedMap(actor, id, versionId));
	}

	/** The base PDF stored with the version; its hash is verified before the first byte is sent. */
	@GetMapping("/{id}/versions/{versionId}/base-pdf")
	@PreAuthorize(MANAGE)
	ResponseEntity<StreamingResponseBody> storedBasePdf(@AuthenticationPrincipal SonrisaUserDetails actor,
			@PathVariable UUID id, @PathVariable UUID versionId) {
		VerifiedDownload download = service.storedBasePdf(actor, id, versionId);
		StoredFile file = download.metadata();
		ContentDisposition disposition = ContentDisposition.attachment().filename(file.originalName(), StandardCharsets.UTF_8).build();
		StreamingResponseBody body = out -> {
			try (download) {
				download.writeTo(out);
			}
		};
		return ResponseEntity.ok().contentType(MediaType.APPLICATION_PDF).contentLength(file.sizeBytes())
				.header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
				.header("X-Content-Type-Options", "nosniff").cacheControl(CacheControl.noStore()).body(body);
	}

	@PostMapping("/{id}/versions/{versionId}/deactivate")
	@PreAuthorize(APPROVE)
	VersionDetail deactivate(@AuthenticationPrincipal SonrisaUserDetails actor, @PathVariable UUID id,
			@PathVariable UUID versionId) {
		return service.deactivate(actor, id, versionId);
	}

	@PostMapping("/{id}/versions/{versionId}/reactivate")
	@PreAuthorize(APPROVE)
	VersionDetail reactivate(@AuthenticationPrincipal SonrisaUserDetails actor, @PathVariable UUID id,
			@PathVariable UUID versionId) {
		return service.reactivate(actor, id, versionId);
	}

	@PostMapping("/{id}/activate")
	@PreAuthorize(APPROVE)
	TemplateDetail activate(@AuthenticationPrincipal SonrisaUserDetails actor, @PathVariable UUID id) {
		return service.setTemplateActive(actor, id, true);
	}

	@PostMapping("/{id}/deactivate")
	@PreAuthorize(APPROVE)
	TemplateDetail deactivateTemplate(@AuthenticationPrincipal SonrisaUserDetails actor, @PathVariable UUID id) {
		return service.setTemplateActive(actor, id, false);
	}

	/** The untouched original DOCX; the hash is verified before the first byte is sent. */
	@GetMapping("/{id}/versions/{versionId}/original")
	@PreAuthorize(MANAGE)
	ResponseEntity<StreamingResponseBody> original(@AuthenticationPrincipal SonrisaUserDetails actor,
			@PathVariable UUID id, @PathVariable UUID versionId) {
		VerifiedDownload download = service.original(actor, id, versionId);
		StoredFile file = download.metadata();
		ContentDisposition disposition = ContentDisposition.attachment()
				.filename(file.originalName(), StandardCharsets.UTF_8).build();
		StreamingResponseBody body = out -> {
			try (download) {
				download.writeTo(out);
			}
		};
		return ResponseEntity.ok().contentType(MediaType.parseMediaType(file.contentType()))
				.contentLength(file.sizeBytes())
				.header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
				.header("X-Content-Type-Options", "nosniff").cacheControl(CacheControl.noStore()).body(body);
	}
}
