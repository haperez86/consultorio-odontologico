package com.sonrisa.identity.security;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.savedrequest.NullRequestCache;
import org.springframework.security.web.csrf.CsrfFilter;
import org.springframework.security.web.csrf.CsrfTokenRequestAttributeHandler;
import org.springframework.session.web.http.CookieSerializer;
import org.springframework.session.web.http.DefaultCookieSerializer;

import tools.jackson.databind.json.JsonMapper;

import com.sonrisa.shared.config.SonrisaProperties;
import com.sonrisa.shared.web.Problems;

/**
 * Session authentication + CSRF for a same-origin SPA. Everything not declared here is denied.
 * Fine-grained permissions are enforced with {@code @PreAuthorize} on controllers.
 */
@Configuration
@EnableWebSecurity
@EnableMethodSecurity
class SecurityConfig {

	@Bean
	SecurityContextRepository securityContextRepository() {
		return new HttpSessionSecurityContextRepository();
	}

	@Bean
	CookieSerializer cookieSerializer(SonrisaProperties properties) {
		DefaultCookieSerializer serializer = new DefaultCookieSerializer();
		serializer.setCookieName("SESSION");
		serializer.setUseHttpOnlyCookie(true);
		serializer.setSameSite("Lax");
		serializer.setUseSecureCookie(properties.security().secureCookie());
		return serializer;
	}

	@Bean
	SecurityFilterChain securityFilterChain(HttpSecurity http, SecurityContextRepository contextRepository,
			SonrisaProperties properties, JsonMapper mapper) throws Exception {
		CookieCsrfTokenRepository csrfRepository = CookieCsrfTokenRepository.withHttpOnlyFalse();
		csrfRepository.setCookieCustomizer(cookie -> cookie
				.secure(properties.security().secureCookie())
				.sameSite("Lax"));

		http
				.csrf(csrf -> csrf
						.csrfTokenRepository(csrfRepository)
						// Remote signing carries no cookie: the one-time token and OTP in the body are the only credential.
						.ignoringRequestMatchers("/api/public/signing/**", "/api/public/whatsapp/webhook")
						// The token only travels in the cookie and the header, so no BREACH masking is needed.
						.csrfTokenRequestHandler(new CsrfTokenRequestAttributeHandler()))
				.securityContext(context -> context.securityContextRepository(contextRepository))
				// A stateless-style API must not save rejected requests in the session: that creates a session per anonymous 401.
				.requestCache(cache -> cache.requestCache(new NullRequestCache()))
				.httpBasic(AbstractHttpConfigurer::disable)
				.formLogin(AbstractHttpConfigurer::disable)
				.logout(AbstractHttpConfigurer::disable)
				.exceptionHandling(handling -> handling
						.authenticationEntryPoint((request, response, ex) -> ProblemResponses.write(mapper, response,
								HttpStatus.UNAUTHORIZED, Problems.unauthorized()))
						.accessDeniedHandler((request, response, ex) -> ProblemResponses.write(mapper, response,
								HttpStatus.FORBIDDEN, Problems.of(HttpStatus.FORBIDDEN))))
				.authorizeHttpRequests(auth -> auth
						.requestMatchers(HttpMethod.GET, "/api/public/branding").permitAll()
						.requestMatchers(HttpMethod.POST, "/api/public/signing/open", "/api/public/signing/document",
								"/api/public/signing/sign", "/api/public/signing/reject").permitAll()
						// Meta's webhooks: no session; the verify token (GET) and the HMAC signature (POST) are checked in the controller.
						.requestMatchers(HttpMethod.GET, "/api/public/whatsapp/webhook").permitAll()
						.requestMatchers(HttpMethod.POST, "/api/public/whatsapp/webhook").permitAll()
						.requestMatchers(HttpMethod.POST, "/api/auth/login").permitAll()
						// Forgotten password: no session; rate limited, single-use token, same answer for any e-mail.
						.requestMatchers(HttpMethod.GET, "/api/auth/password-reset").permitAll()
						.requestMatchers(HttpMethod.POST, "/api/auth/password-reset/request",
								"/api/auth/password-reset/confirm").permitAll()
						.requestMatchers(HttpMethod.GET, "/actuator/health").permitAll()
						.requestMatchers(HttpMethod.POST, "/api/auth/logout", "/api/auth/change-password")
						.authenticated()
						.requestMatchers(HttpMethod.GET, "/api/auth/me").authenticated()
						// Permissions for these areas are checked per method with @PreAuthorize.
						.requestMatchers("/api/admin/**", "/api/clinic", "/api/clinic/**", "/api/messaging/**").authenticated()
						.requestMatchers("/api/patients", "/api/patients/**", "/api/services", "/api/services/**",
								"/api/appointments", "/api/appointments/**", "/api/dashboard", "/api/clinical/**").authenticated()
						// Phase 3 documents and templates: every method carries its own @PreAuthorize permission.
						.requestMatchers("/api/document-templates", "/api/document-templates/**", "/api/document-rules",
								"/api/document-rules/**", "/api/patient-documents", "/api/patient-documents/**").authenticated()
						// Finance (F1+): every method carries its own @PreAuthorize permission (finance:*).
						.requestMatchers("/api/finance/**").authenticated()
						// Private files: download only through the backend; permission checked per method.
						.requestMatchers(HttpMethod.GET, "/api/files/**").authenticated()
						.anyRequest().denyAll())
				.addFilterAfter(new CsrfTokenCookieFilter(), CsrfFilter.class)
				.addFilterAfter(new MustChangePasswordFilter(mapper), AnonymousAuthenticationFilter.class);
		return http.build();
	}
}
