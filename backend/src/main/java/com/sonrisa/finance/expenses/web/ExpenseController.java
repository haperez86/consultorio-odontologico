package com.sonrisa.finance.expenses.web;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import org.springframework.format.annotation.DateTimeFormat;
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
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

import com.sonrisa.finance.expenses.application.ExpenseService;
import com.sonrisa.finance.expenses.application.ExpenseService.CreateCommand;
import com.sonrisa.finance.expenses.domain.ExpenseViews.ExpenseView;
import com.sonrisa.identity.domain.SonrisaUserDetails;
import com.sonrisa.storage.application.VerifiedDownload;
import com.sonrisa.storage.domain.StoredFile;

/** Operating expenses (RF-108..111). Authorization is enforced here and again in the service. */
@RestController
@RequestMapping("/api/finance/expenses")
class ExpenseController {

	private final ExpenseService expenses;

	ExpenseController(ExpenseService expenses) {
		this.expenses = expenses;
	}

	record CreateRequest(LocalDate expenseDate, String concept, UUID categoryId, String amount, UUID methodId, String responsibleName,
			String supplierName, String note, String idempotencyKey) {
	}

	record VoidRequest(String reason) {
	}

	@PostMapping
	@PreAuthorize("hasAuthority('finance:expense:write')")
	ResponseEntity<ExpenseView> create(@AuthenticationPrincipal SonrisaUserDetails actor, @RequestBody CreateRequest body) {
		var created = expenses.create(actor, new CreateCommand(body.expenseDate(), body.concept(), body.categoryId(), body.amount(),
				body.methodId(), body.responsibleName(), body.supplierName(), body.note(), body.idempotencyKey()));
		return ResponseEntity.status(created.created() ? HttpStatus.CREATED : HttpStatus.OK).body(created.expense());
	}

	@GetMapping
	@PreAuthorize("hasAuthority('finance:expense:read')")
	List<ExpenseView> list(@AuthenticationPrincipal SonrisaUserDetails actor,
			@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
			@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
			@RequestParam(required = false) UUID categoryId, @RequestParam(defaultValue = "false") boolean includeVoided) {
		return expenses.list(actor, from, to, categoryId, includeVoided);
	}

	@GetMapping("/{id}")
	@PreAuthorize("hasAuthority('finance:expense:read')")
	ExpenseView get(@AuthenticationPrincipal SonrisaUserDetails actor, @PathVariable UUID id) {
		return expenses.get(actor, id);
	}

	@PostMapping("/{id}/void")
	@PreAuthorize("hasAuthority('finance:expense:void')")
	ExpenseView voidExpense(@AuthenticationPrincipal SonrisaUserDetails actor, @PathVariable UUID id, @RequestBody VoidRequest body) {
		return expenses.voidExpense(actor, id, body.reason());
	}

	@PostMapping(value = "/{id}/attachment", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
	@PreAuthorize("hasAuthority('finance:expense:write')")
	ExpenseView attach(@AuthenticationPrincipal SonrisaUserDetails actor, @PathVariable UUID id, @RequestParam("file") MultipartFile file)
			throws IOException {
		return expenses.attach(actor, id, file.getOriginalFilename(), file.getContentType(), file.getInputStream());
	}

	/** Integrity (size and SHA-256) is verified before the response starts; the body is then streamed. */
	@GetMapping("/{id}/attachment")
	@PreAuthorize("hasAuthority('finance:expense:read')")
	ResponseEntity<StreamingResponseBody> attachment(@AuthenticationPrincipal SonrisaUserDetails actor, @PathVariable UUID id) {
		VerifiedDownload download = expenses.openAttachment(actor, id);
		StoredFile file = download.metadata();
		ContentDisposition disposition = ContentDisposition.attachment().filename(file.originalName(), StandardCharsets.UTF_8).build();
		StreamingResponseBody body = out -> {
			try (download) {
				download.writeTo(out);
			}
		};
		return ResponseEntity.ok().contentType(MediaType.parseMediaType(file.contentType())).contentLength(file.sizeBytes())
				.header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString()).header("X-Content-Type-Options", "nosniff")
				.cacheControl(CacheControl.noStore()).body(body);
	}
}
