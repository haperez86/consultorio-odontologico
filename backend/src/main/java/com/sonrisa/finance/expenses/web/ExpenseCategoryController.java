package com.sonrisa.finance.expenses.web;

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

import com.sonrisa.finance.expenses.application.ExpenseService;
import com.sonrisa.finance.expenses.domain.ExpenseViews.CategoryView;
import com.sonrisa.identity.domain.SonrisaUserDetails;

/** Administrable expense categories (P-31). Read by whoever records or reads expenses; written with {@code finance:config:manage}. */
@RestController
@RequestMapping("/api/finance/expense-categories")
class ExpenseCategoryController {

	private final ExpenseService expenses;

	ExpenseCategoryController(ExpenseService expenses) {
		this.expenses = expenses;
	}

	record CreateRequest(String code, String label) {
	}

	record UpdateRequest(String label, Boolean active) {
	}

	@GetMapping
	@PreAuthorize("hasAnyAuthority('finance:expense:read','finance:expense:write','finance:config:manage')")
	List<CategoryView> list() {
		return expenses.categories();
	}

	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	@PreAuthorize("hasAuthority('finance:config:manage')")
	CategoryView create(@AuthenticationPrincipal SonrisaUserDetails actor, @RequestBody CreateRequest body) {
		return expenses.createCategory(actor, body.code(), body.label());
	}

	@PutMapping("/{id}")
	@PreAuthorize("hasAuthority('finance:config:manage')")
	CategoryView update(@AuthenticationPrincipal SonrisaUserDetails actor, @PathVariable UUID id, @RequestBody UpdateRequest body) {
		return expenses.updateCategory(actor, id, body.label(), body.active());
	}
}
