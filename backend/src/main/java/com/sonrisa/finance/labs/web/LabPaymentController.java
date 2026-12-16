package com.sonrisa.finance.labs.web;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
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

import com.sonrisa.finance.labs.application.LabPaymentService;
import com.sonrisa.finance.labs.application.LabPaymentService.AllocationCommand;
import com.sonrisa.finance.labs.application.LabPaymentService.CreateCommand;
import com.sonrisa.finance.labs.domain.LabViews.LabPaymentView;
import com.sonrisa.identity.domain.SonrisaUserDetails;

/** Payments to laboratories (RF-114..116): never an expense, never a cost. Voiding keeps the original. */
@RestController
@RequestMapping("/api/finance/lab-payments")
class LabPaymentController {

	private final LabPaymentService payments;

	LabPaymentController(LabPaymentService payments) {
		this.payments = payments;
	}

	record AllocationRequest(UUID labOrderId, String amount) {
	}

	record CreateRequest(UUID laboratoryId, String amount, Instant paidAt, UUID methodId, String reference, String note,
			List<AllocationRequest> allocations, String idempotencyKey) {
	}

	record VoidRequest(String reason) {
	}

	@PostMapping
	@PreAuthorize("hasAuthority('finance:lab:pay')")
	ResponseEntity<LabPaymentView> create(@AuthenticationPrincipal SonrisaUserDetails actor, @RequestBody CreateRequest body) {
		List<AllocationCommand> allocations = body.allocations() == null ? null
				: body.allocations().stream().map(a -> a == null ? null : new AllocationCommand(a.labOrderId(), a.amount())).toList();
		var created = payments.create(actor, new CreateCommand(body.laboratoryId(), body.amount(), body.paidAt(), body.methodId(),
				body.reference(), body.note(), allocations, body.idempotencyKey()));
		return ResponseEntity.status(created.created() ? HttpStatus.CREATED : HttpStatus.OK).body(created.payment());
	}

	@PostMapping("/{id}/void")
	@PreAuthorize("hasAuthority('finance:lab:void')")
	LabPaymentView voidPayment(@AuthenticationPrincipal SonrisaUserDetails actor, @PathVariable UUID id, @RequestBody VoidRequest body) {
		return payments.voidPayment(actor, id, body.reason());
	}

	@GetMapping("/{id}")
	@PreAuthorize("hasAuthority('finance:lab:read')")
	LabPaymentView get(@AuthenticationPrincipal SonrisaUserDetails actor, @PathVariable UUID id) {
		return payments.get(actor, id);
	}

	@GetMapping
	@PreAuthorize("hasAuthority('finance:lab:read')")
	List<LabPaymentView> list(@AuthenticationPrincipal SonrisaUserDetails actor, @RequestParam(required = false) UUID laboratoryId,
			@RequestParam(defaultValue = "true") boolean includeVoided) {
		return payments.list(actor, laboratoryId, includeVoided);
	}
}
