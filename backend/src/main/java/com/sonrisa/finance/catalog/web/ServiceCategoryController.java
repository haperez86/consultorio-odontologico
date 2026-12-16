package com.sonrisa.finance.catalog.web;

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

import com.sonrisa.finance.catalog.application.ServiceCategoryService;
import com.sonrisa.finance.catalog.application.ServiceCategoryService.CategoryView;
import com.sonrisa.identity.domain.SonrisaUserDetails;

/** Administrable service categories (RF-083). Only {@code finance:config:manage}. */
@RestController
@RequestMapping("/api/finance/service-categories")
class ServiceCategoryController {

	private final ServiceCategoryService service;

	ServiceCategoryController(ServiceCategoryService service) {
		this.service = service;
	}

	record CreateRequest(String code, String label) {
	}

	record UpdateRequest(String label, Boolean active) {
	}

	@GetMapping
	@PreAuthorize("hasAuthority('finance:config:manage')")
	List<CategoryView> list() {
		return service.list();
	}

	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	@PreAuthorize("hasAuthority('finance:config:manage')")
	CategoryView create(@AuthenticationPrincipal SonrisaUserDetails actor, @RequestBody CreateRequest body) {
		return service.create(actor, body.code(), body.label());
	}

	@PutMapping("/{id}")
	@PreAuthorize("hasAuthority('finance:config:manage')")
	CategoryView update(@AuthenticationPrincipal SonrisaUserDetails actor, @PathVariable UUID id, @RequestBody UpdateRequest body) {
		return service.update(actor, id, body.label(), body.active());
	}
}
