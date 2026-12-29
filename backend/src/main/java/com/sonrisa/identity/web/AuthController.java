package com.sonrisa.identity.web;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.context.SecurityContextHolderStrategy;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.web.authentication.logout.SecurityContextLogoutHandler;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.sonrisa.identity.application.AuthService;
import com.sonrisa.identity.application.LoginRateLimiter;
import com.sonrisa.shared.web.ApiException;
import com.sonrisa.identity.domain.SonrisaUserDetails;

@RestController
@RequestMapping("/api/auth")
class AuthController {

	private final AuthService authService;
	private final LoginRateLimiter rateLimiter;
	private final SecurityContextRepository securityContextRepository;
	private final SecurityContextHolderStrategy contextHolder = SecurityContextHolder.getContextHolderStrategy();

	AuthController(AuthService authService, LoginRateLimiter rateLimiter,
			SecurityContextRepository securityContextRepository) {
		this.authService = authService;
		this.rateLimiter = rateLimiter;
		this.securityContextRepository = securityContextRepository;
	}

	record LoginRequest(@NotBlank @Size(max = 60) String username, @NotBlank @Size(max = 200) String password) {

		@Override
		public String toString() {
			return "LoginRequest[username=" + username + ", password=<redacted>]";
		}
	}

	record ChangePasswordRequest(@NotBlank @Size(max = 200) String currentPassword,
			@NotBlank @Size(max = 200) String newPassword) {

		@Override
		public String toString() {
			return "ChangePasswordRequest[<redacted>]";
		}
	}

	@PostMapping("/login")
	AuthenticatedUser login(@Valid @RequestBody LoginRequest body, HttpServletRequest request,
			HttpServletResponse response) {
		if (!rateLimiter.tryAcquire(request.getRemoteAddr())) {
			throw new ApiException(HttpStatus.TOO_MANY_REQUESTS,
					"Demasiados intentos de inicio de sesión. Espere unos minutos e inténtelo de nuevo.");
		}
		SonrisaUserDetails principal = authService.login(body.username(), body.password());
		if (request.getSession(false) != null) {
			request.changeSessionId(); // prevents session fixation
		}
		establish(principal, request, response);
		return AuthenticatedUser.from(principal);
	}

	@PostMapping("/logout")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void logout(@AuthenticationPrincipal SonrisaUserDetails principal, Authentication authentication,
			HttpServletRequest request, HttpServletResponse response) {
		authService.logout(principal);
		new SecurityContextLogoutHandler().logout(request, response, authentication);
	}

	@GetMapping("/me")
	AuthenticatedUser me(@AuthenticationPrincipal SonrisaUserDetails principal) {
		return AuthenticatedUser.from(principal);
	}

	@PostMapping("/change-password")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void changePassword(@AuthenticationPrincipal SonrisaUserDetails principal,
			@Valid @RequestBody ChangePasswordRequest body, HttpServletRequest request,
			HttpServletResponse response) {
		String sessionId = request.getSession().getId();
		SonrisaUserDetails refreshed = authService.changePassword(principal, body.currentPassword(),
				body.newPassword(), sessionId);
		request.changeSessionId();
		establish(refreshed, request, response);
	}

	private void establish(SonrisaUserDetails principal, HttpServletRequest request, HttpServletResponse response) {
		Authentication authentication = UsernamePasswordAuthenticationToken.authenticated(principal, null,
				principal.getAuthorities());
		SecurityContext context = contextHolder.createEmptyContext();
		context.setAuthentication(authentication);
		contextHolder.setContext(context);
		securityContextRepository.saveContext(context, request, response);
	}
}
