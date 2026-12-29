package com.sonrisa.identity.web;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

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

import com.sonrisa.identity.application.UserAdminService;
import com.sonrisa.identity.application.UserAdminService.CreatedUser;
import com.sonrisa.identity.application.UserAdminService.TemporaryPassword;
import com.sonrisa.identity.application.UserSummary;
import com.sonrisa.identity.domain.RoleDefinition;
import com.sonrisa.identity.domain.SonrisaUserDetails;

@RestController
@RequestMapping("/api/admin")
class AdminUserController {

	private final UserAdminService service;

	AdminUserController(UserAdminService service) {
		this.service = service;
	}

	record CreateUserRequest(@NotBlank @Size(max = 60) String username, @Size(max = 100) String email, @NotBlank @Size(max = 150) String displayName,
			@NotEmpty Set<@NotBlank String> roles) {
	}

	record UpdateRolesRequest(@NotEmpty Set<@NotBlank String> roles) {
	}

	@GetMapping("/users")
	@PreAuthorize("hasAuthority('user:read')")
	List<UserSummary> list() {
		return service.list();
	}

	@PostMapping("/users")
	@ResponseStatus(HttpStatus.CREATED)
	@PreAuthorize("hasAuthority('user:manage')")
	CreatedUser create(@AuthenticationPrincipal SonrisaUserDetails actor, @Valid @RequestBody CreateUserRequest body) {
		return service.create(actor, body.username(), body.email(), body.displayName(), body.roles());
	}

	record ChangeUsernameRequest(@NotBlank @Size(max = 60) String username) {
	}

	@PutMapping("/users/{id}/username")
	@PreAuthorize("hasAuthority('user:manage')")
	UserSummary changeUsername(@AuthenticationPrincipal SonrisaUserDetails actor, @PathVariable UUID id,
			@Valid @RequestBody ChangeUsernameRequest body) {
		return service.changeUsername(actor, id, body.username());
	}

	@PutMapping("/users/{id}/roles")
	@PreAuthorize("hasAuthority('user:manage')")
	UserSummary replaceRoles(@AuthenticationPrincipal SonrisaUserDetails actor, @PathVariable UUID id,
			@Valid @RequestBody UpdateRolesRequest body) {
		return service.replaceRoles(actor, id, body.roles());
	}

	@PostMapping("/users/{id}/deactivate")
	@PreAuthorize("hasAuthority('user:manage')")
	UserSummary deactivate(@AuthenticationPrincipal SonrisaUserDetails actor, @PathVariable UUID id) {
		return service.deactivate(actor, id);
	}

	@PostMapping("/users/{id}/activate")
	@PreAuthorize("hasAuthority('user:manage')")
	UserSummary activate(@AuthenticationPrincipal SonrisaUserDetails actor, @PathVariable UUID id) {
		return service.activate(actor, id);
	}

	@PostMapping("/users/{id}/reset-password")
	@PreAuthorize("hasAuthority('user:manage')")
	TemporaryPassword resetPassword(@AuthenticationPrincipal SonrisaUserDetails actor, @PathVariable UUID id) {
		return service.resetPassword(actor, id);
	}

	@GetMapping("/roles")
	@PreAuthorize("hasAuthority('role:read')")
	List<RoleDefinition> roles() {
		return service.roles();
	}
}
