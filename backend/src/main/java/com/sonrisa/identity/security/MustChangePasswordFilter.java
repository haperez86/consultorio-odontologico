package com.sonrisa.identity.security;

import java.io.IOException;
import java.util.Set;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import tools.jackson.databind.json.JsonMapper;

import com.sonrisa.identity.domain.SonrisaUserDetails;
import com.sonrisa.shared.web.Problems;

/** While {@code mustChangePassword} is set, only identity endpoints needed to fix it are reachable. */
final class MustChangePasswordFilter extends OncePerRequestFilter {

	private static final Set<String> ALLOWED = Set.of("/api/auth/me", "/api/auth/change-password",
			"/api/auth/logout");

	private final JsonMapper mapper;

	MustChangePasswordFilter(JsonMapper mapper) {
		this.mapper = mapper;
	}

	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
			throws ServletException, IOException {
		Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
		if (authentication != null && authentication.getPrincipal() instanceof SonrisaUserDetails user
				&& user.mustChangePassword() && !ALLOWED.contains(request.getRequestURI())) {
			ProblemDetail problem = Problems.of(HttpStatus.FORBIDDEN,
					"Debe cambiar su contraseña temporal antes de continuar.");
			problem.setProperty("code", "PASSWORD_CHANGE_REQUIRED");
			ProblemResponses.write(mapper, response, HttpStatus.FORBIDDEN, problem);
			return;
		}
		chain.doFilter(request, response);
	}
}
