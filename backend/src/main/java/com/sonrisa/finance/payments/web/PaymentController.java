package com.sonrisa.finance.payments.web;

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
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.sonrisa.finance.payments.application.PaymentService;
import com.sonrisa.finance.payments.application.PaymentService.AllocationCommand;
import com.sonrisa.finance.payments.application.PaymentService.CreateCommand;
import com.sonrisa.finance.payments.application.PaymentService.Created;
import com.sonrisa.finance.payments.application.PaymentService.PayerCommand;
import com.sonrisa.finance.payments.application.PaymentService.RefundCommand;
import com.sonrisa.finance.payments.domain.PaymentViews.AccountView;
import com.sonrisa.finance.payments.domain.PaymentViews.BalanceDifference;
import com.sonrisa.finance.payments.domain.PaymentViews.PaymentView;
import com.sonrisa.finance.payments.domain.PaymentViews.ReceiptView;
import com.sonrisa.identity.domain.SonrisaUserDetails;

/** Payments, allocations, reversals, releases, refunds, receipts, patient account and verification (F2). Money is a decimal string. */
@RestController
@RequestMapping("/api/finance")
class PaymentController {

	private final PaymentService payments;

	PaymentController(PaymentService payments) {
		this.payments = payments;
	}

	record PayerRequest(String type, String name, String document, String relationship) {
	}

	record AllocationRequest(UUID orderId, String amount) {
	}

	record CreateRequest(UUID patientId, String amount, Instant paidAt, UUID methodId, String reference, PayerRequest payer,
			List<AllocationRequest> allocations, String note, String idempotencyKey, Boolean confirmPossibleDuplicate) {
	}

	record AllocateRequest(List<AllocationRequest> allocations) {
	}

	record ReasonRequest(String reason) {
	}

	record RefundRequest(UUID paymentId, String amount, UUID methodId, String reference, String reason) {
	}

	private static List<AllocationCommand> commands(List<AllocationRequest> allocations) {
		return allocations == null ? null : allocations.stream().map(a -> a == null ? null : new AllocationCommand(a.orderId(), a.amount())).toList();
	}

	@PostMapping("/payments")
	@PreAuthorize("hasAuthority('finance:payment:write')")
	ResponseEntity<PaymentView> create(@AuthenticationPrincipal SonrisaUserDetails actor, @RequestBody CreateRequest body) {
		PayerCommand payer = body.payer() == null ? null
				: new PayerCommand(body.payer().type(), body.payer().name(), body.payer().document(), body.payer().relationship());
		Created result = payments.create(actor, new CreateCommand(body.patientId(), body.amount(), body.paidAt(), body.methodId(),
				body.reference(), payer, commands(body.allocations()), body.note(), body.idempotencyKey(),
				Boolean.TRUE.equals(body.confirmPossibleDuplicate())));
		return ResponseEntity.status(result.created() ? HttpStatus.CREATED : HttpStatus.OK).body(result.payment());
	}

	@GetMapping("/payments/{id}")
	@PreAuthorize("hasAuthority('finance:read')")
	PaymentView get(@PathVariable UUID id) {
		return payments.get(id);
	}

	@GetMapping("/payments/{id}/receipt")
	@PreAuthorize("hasAuthority('finance:read')")
	ReceiptView receipt(@PathVariable UUID id) {
		return payments.receipt(id);
	}

	@PostMapping("/payments/{id}/allocations")
	@PreAuthorize("hasAuthority('finance:payment:write')")
	PaymentView allocate(@AuthenticationPrincipal SonrisaUserDetails actor, @PathVariable UUID id, @RequestBody AllocateRequest body) {
		return payments.allocate(actor, id, commands(body.allocations()));
	}

	@PostMapping("/payments/{id}/reverse")
	@PreAuthorize("hasAuthority('finance:payment:void')")
	PaymentView reverse(@AuthenticationPrincipal SonrisaUserDetails actor, @PathVariable UUID id, @RequestBody ReasonRequest body) {
		return payments.reverse(actor, id, body.reason());
	}

	@PostMapping("/payments/{id}/allocations/{allocationId}/release")
	@PreAuthorize("hasAuthority('finance:payment:void')")
	PaymentView release(@AuthenticationPrincipal SonrisaUserDetails actor, @PathVariable UUID id, @PathVariable UUID allocationId,
			@RequestBody ReasonRequest body) {
		return payments.release(actor, id, allocationId, body.reason());
	}

	@PostMapping("/refunds")
	@ResponseStatus(HttpStatus.CREATED)
	@PreAuthorize("hasAuthority('finance:refund')")
	PaymentView refund(@AuthenticationPrincipal SonrisaUserDetails actor, @RequestBody RefundRequest body) {
		return payments.refund(actor, new RefundCommand(body.paymentId(), body.amount(), body.methodId(), body.reference(), body.reason()));
	}

	@GetMapping("/patients/{patientId}/account")
	@PreAuthorize("hasAuthority('finance:read')")
	AccountView account(@PathVariable UUID patientId) {
		return payments.account(patientId);
	}

	@GetMapping("/verify-balances")
	@PreAuthorize("hasAuthority('finance:payment:void')")
	List<BalanceDifference> verifyBalances(@AuthenticationPrincipal SonrisaUserDetails actor,
			@RequestParam(required = false) UUID patientId) {
		return payments.verifyBalances(actor, patientId);
	}
}
