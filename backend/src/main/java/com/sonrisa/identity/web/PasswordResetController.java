package com.sonrisa.identity.web;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.sonrisa.identity.application.PasswordResetRateLimiter;
import com.sonrisa.identity.application.PasswordResetService;
import com.sonrisa.shared.web.ApiException;

/** Public endpoints (no session); CSRF still applies. */
@RestController
@RequestMapping("/api/auth/password-reset")
class PasswordResetController {

	private final PasswordResetService service;
	private final PasswordResetRateLimiter rateLimiter;

	PasswordResetController(PasswordResetService service, PasswordResetRateLimiter rateLimiter) {
		this.service = service;
		this.rateLimiter = rateLimiter;
	}

	record Availability(boolean available) {
	}

	record ResetRequest(@NotBlank @Size(max = 254) String email) {
	}

	record ConfirmRequest(@NotBlank @Size(max = 100) String token, @NotBlank @Size(max = 200) String newPassword) {

		@Override
		public String toString() {
			return "ConfirmRequest[<redacted>]";
		}
	}

	@GetMapping
	Availability availability() {
		return new Availability(service.available());
	}

	@PostMapping("/request")
	@ResponseStatus(HttpStatus.ACCEPTED)
	void request(@Valid @RequestBody ResetRequest body, HttpServletRequest request) {
		limit(request);
		service.request(body.email());
	}

	@PostMapping("/confirm")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void confirm(@Valid @RequestBody ConfirmRequest body, HttpServletRequest request) {
		limit(request);
		service.confirm(body.token(), body.newPassword());
	}

	private void limit(HttpServletRequest request) {
		if (!rateLimiter.tryAcquire(request.getRemoteAddr())) {
			throw new ApiException(HttpStatus.TOO_MANY_REQUESTS,
					"Demasiados intentos. Espere unos minutos e inténtelo de nuevo.");
		}
	}
}
