package com.sonrisa.finance.payments.web;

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

import com.sonrisa.finance.payments.application.PaymentMethodService;
import com.sonrisa.finance.payments.domain.PaymentViews.MethodView;
import com.sonrisa.identity.domain.SonrisaUserDetails;

/** Administrable payment methods (P-25). Read with {@code finance:read}; written with {@code finance:config:manage}. */
@RestController
@RequestMapping("/api/finance/payment-methods")
class PaymentMethodController {

	private final PaymentMethodService methods;

	PaymentMethodController(PaymentMethodService methods) {
		this.methods = methods;
	}

	record CreateRequest(String code, String label, Boolean requiresReference) {
	}

	record UpdateRequest(String label, Boolean requiresReference, Boolean active) {
	}

	@GetMapping
	@PreAuthorize("hasAuthority('finance:read')")
	List<MethodView> list() {
		return methods.list();
	}

	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	@PreAuthorize("hasAuthority('finance:config:manage')")
	MethodView create(@AuthenticationPrincipal SonrisaUserDetails actor, @RequestBody CreateRequest body) {
		return methods.create(actor, body.code(), body.label(), body.requiresReference());
	}

	@PutMapping("/{id}")
	@PreAuthorize("hasAuthority('finance:config:manage')")
	MethodView update(@AuthenticationPrincipal SonrisaUserDetails actor, @PathVariable UUID id, @RequestBody UpdateRequest body) {
		return methods.update(actor, id, body.label(), body.requiresReference(), body.active());
	}
}
