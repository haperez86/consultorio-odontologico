package com.sonrisa.finance.labs.web;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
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

import com.sonrisa.finance.labs.application.LabOrderService;
import com.sonrisa.finance.labs.application.LabOrderService.CostCommand;
import com.sonrisa.finance.labs.application.LabOrderService.CreateCommand;
import com.sonrisa.finance.labs.application.LabOrderService.DatesCommand;
import com.sonrisa.finance.labs.domain.LabViews.LabOrderView;
import com.sonrisa.identity.domain.SonrisaUserDetails;

/** Lab jobs: explicit separate dates and versioned costs (RF-112..116). Costs are never exposed outside these endpoints (CA-44). */
@RestController
@RequestMapping("/api/finance/lab-orders")
class LabOrderController {

	private final LabOrderService orders;

	LabOrderController(LabOrderService orders) {
		this.orders = orders;
	}

	record CreateRequest(UUID workOrderId, UUID workOrderItemId, UUID laboratoryId, LocalDate requestedOn, String agreedCost, String note) {
	}

	record DatesRequest(LocalDate requestedOn, LocalDate receivedOn, LocalDate deliveredOn, String reason) {
	}

	record CostRequest(String amount, String kind, String reason) {
	}

	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	@PreAuthorize("hasAuthority('finance:lab:write')")
	LabOrderView create(@AuthenticationPrincipal SonrisaUserDetails actor, @RequestBody CreateRequest body) {
		return orders.create(actor, new CreateCommand(body.workOrderId(), body.workOrderItemId(), body.laboratoryId(), body.requestedOn(),
				body.agreedCost(), body.note()));
	}

	@PutMapping("/{id}/dates")
	@PreAuthorize("hasAuthority('finance:lab:write')")
	LabOrderView dates(@AuthenticationPrincipal SonrisaUserDetails actor, @PathVariable UUID id, @RequestBody DatesRequest body) {
		return orders.changeDates(actor, id, new DatesCommand(body.requestedOn(), body.receivedOn(), body.deliveredOn(), body.reason()));
	}

	@PostMapping("/{id}/costs")
	@ResponseStatus(HttpStatus.CREATED)
	@PreAuthorize("hasAuthority('finance:lab:write')")
	LabOrderView cost(@AuthenticationPrincipal SonrisaUserDetails actor, @PathVariable UUID id, @RequestBody CostRequest body) {
		return orders.recordCost(actor, id, new CostCommand(body.amount(), body.kind(), body.reason()));
	}

	@GetMapping
	@PreAuthorize("hasAuthority('finance:lab:read')")
	List<LabOrderView> list(@AuthenticationPrincipal SonrisaUserDetails actor, @RequestParam(required = false) UUID laboratoryId,
			@RequestParam(required = false) UUID workOrderId,
			@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
			@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
		return orders.list(actor, laboratoryId, workOrderId, from, to);
	}

	@GetMapping("/{id}")
	@PreAuthorize("hasAuthority('finance:lab:read')")
	LabOrderView get(@AuthenticationPrincipal SonrisaUserDetails actor, @PathVariable UUID id) {
		return orders.get(actor, id);
	}
}
