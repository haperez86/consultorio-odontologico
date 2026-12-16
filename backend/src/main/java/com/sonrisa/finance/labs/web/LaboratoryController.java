package com.sonrisa.finance.labs.web;

import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.sonrisa.finance.labs.application.LaboratoryService;
import com.sonrisa.finance.labs.domain.LabViews.CostReferenceView;
import com.sonrisa.finance.labs.domain.LabViews.LaboratoryBalanceView;
import com.sonrisa.finance.labs.domain.LabViews.LaboratoryView;
import com.sonrisa.identity.domain.SonrisaUserDetails;

/** Laboratories, their reference costs and their balance (RF-112..116). Costs are readable only with {@code finance:lab:read} (CA-44). */
@RestController
@RequestMapping("/api/finance/laboratories")
class LaboratoryController {

	private static final String READ = "hasAuthority('finance:lab:read')";
	private static final String WRITE = "hasAuthority('finance:lab:write')";

	private final LaboratoryService laboratories;

	LaboratoryController(LaboratoryService laboratories) {
		this.laboratories = laboratories;
	}

	record SaveRequest(String name, String contact, Boolean active) {
	}

	record CostReferenceRequest(UUID serviceId, String amount, String reason) {
	}

	@GetMapping
	@PreAuthorize(READ)
	List<LaboratoryView> list(@AuthenticationPrincipal SonrisaUserDetails actor) {
		return laboratories.list(actor);
	}

	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	@PreAuthorize(WRITE)
	LaboratoryView create(@AuthenticationPrincipal SonrisaUserDetails actor, @RequestBody SaveRequest body) {
		return laboratories.create(actor, body.name(), body.contact());
	}

	@PutMapping("/{id}")
	@PreAuthorize(WRITE)
	LaboratoryView update(@AuthenticationPrincipal SonrisaUserDetails actor, @PathVariable UUID id, @RequestBody SaveRequest body) {
		return laboratories.update(actor, id, body.name(), body.contact(), body.active());
	}

	@GetMapping("/{id}/balance")
	@PreAuthorize(READ)
	LaboratoryBalanceView balance(@AuthenticationPrincipal SonrisaUserDetails actor, @PathVariable UUID id) {
		return laboratories.balance(actor, id);
	}

	@GetMapping("/{id}/cost-references")
	@PreAuthorize(READ)
	List<CostReferenceView> costReferences(@AuthenticationPrincipal SonrisaUserDetails actor, @PathVariable UUID id) {
		return laboratories.costReferences(actor, id);
	}

	@PostMapping("/{id}/cost-references")
	@ResponseStatus(HttpStatus.CREATED)
	@PreAuthorize(WRITE)
	CostReferenceView recordCostReference(@AuthenticationPrincipal SonrisaUserDetails actor, @PathVariable UUID id,
			@RequestBody CostReferenceRequest body) {
		return laboratories.recordCostReference(actor, id, body.serviceId(), body.amount(), body.reason());
	}
}
