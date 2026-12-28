package com.sonrisa.finance.orders.web;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.sonrisa.finance.orders.application.OrderService;
import com.sonrisa.finance.orders.application.OrderService.Created;
import com.sonrisa.finance.orders.application.OrderService.CreateCommand;
import com.sonrisa.finance.orders.application.OrderService.ItemCommand;
import com.sonrisa.finance.orders.application.OrderService.TransitionCommand;
import com.sonrisa.finance.orders.domain.OrderViews.OrderView;
import com.sonrisa.identity.domain.SonrisaUserDetails;

/** Work orders (RF-090..RF-098). Money is a decimal string; errors are Spanish problem details with a {@code code}. */
@RestController
@RequestMapping("/api/finance/orders")
class OrderController {

	private final OrderService orders;

	OrderController(OrderService orders) {
		this.orders = orders;
	}

	record ItemRequest(UUID serviceId, String description, Integer quantity, String unitAmount, String reason) {
	}

	record CreateRequest(UUID patientId, UUID treatmentItemId, String description, String source, String externalRef,
			LocalDate expectedDeliveryOn, List<ItemRequest> items, String idempotencyKey) {
	}

	record TransitionRequest(String toStatus, String reason, Instant occurredAt, String receivedByName, String deliveredByName,
			Boolean confirmDeliveryWithBalance, LocalDate expectedDeliveryOn) {
	}

	record AdjustmentRequest(String kind, String amount, String reason) {
	}

	record CancelRequest(String reason, String paymentsDisposition) {
	}

	@PostMapping
	@PreAuthorize("hasAuthority('finance:order:write')")
	ResponseEntity<OrderView> create(@AuthenticationPrincipal SonrisaUserDetails actor, @RequestBody CreateRequest body) {
		List<ItemCommand> items = body.items() == null ? null : body.items().stream()
				.map(i -> new ItemCommand(i.serviceId(), i.description(), i.quantity(), i.unitAmount(), i.reason())).toList();
		Created result = orders.create(actor, new CreateCommand(body.patientId(), body.treatmentItemId(), body.description(),
				body.source(), body.externalRef(), body.expectedDeliveryOn(), items, body.idempotencyKey()));
		return ResponseEntity.status(result.created() ? HttpStatus.CREATED : HttpStatus.OK).body(result.order());
	}

	@GetMapping
	@PreAuthorize("hasAuthority('finance:read')")
	List<OrderView> list(@AuthenticationPrincipal SonrisaUserDetails actor, @RequestParam(required = false) UUID patientId,
			@RequestParam(required = false) String status) {
		// Every order of the clinic adds up to the clinic-wide balance: without a patient it needs the receivables permission.
		if (patientId == null && !actor.permissions().contains("finance:report:receivables")) {
			throw new AccessDeniedException("Listing the orders of the whole clinic needs the receivables permission");
		}
		return orders.list(patientId, status);
	}

	@GetMapping("/{id}")
	@PreAuthorize("hasAuthority('finance:read')")
	OrderView get(@PathVariable UUID id) {
		return orders.get(id);
	}

	@PostMapping("/{id}/transition")
	@PreAuthorize("hasAuthority('finance:order:write')")
	OrderView transition(@AuthenticationPrincipal SonrisaUserDetails actor, @PathVariable UUID id, @RequestBody TransitionRequest body) {
		return orders.transition(actor, id, new TransitionCommand(body.toStatus(), body.reason(), body.occurredAt(),
				body.receivedByName(), body.deliveredByName(), Boolean.TRUE.equals(body.confirmDeliveryWithBalance()),
				body.expectedDeliveryOn()));
	}

	@PostMapping("/{id}/adjustments")
	@PreAuthorize("hasAuthority('finance:order:write')")
	OrderView adjust(@AuthenticationPrincipal SonrisaUserDetails actor, @PathVariable UUID id, @RequestBody AdjustmentRequest body) {
		return orders.adjust(actor, id, body.kind(), body.amount(), body.reason());
	}

	@PostMapping("/{id}/cancel")
	@PreAuthorize("hasAuthority('finance:order:write')")
	OrderView cancel(@AuthenticationPrincipal SonrisaUserDetails actor, @PathVariable UUID id, @RequestBody CancelRequest body) {
		return orders.cancel(actor, id, body.reason(), body.paymentsDisposition());
	}
}
