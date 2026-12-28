package com.sonrisa.identity.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.core.type.filter.AnnotationTypeFilter;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.authorization.AuthorizationResult;
import org.springframework.security.authorization.method.PreAuthorizeAuthorizationManager;
import org.springframework.security.core.Authentication;
import org.springframework.security.util.SimpleMethodInvocation;
import org.springframework.util.ClassUtils;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.sonrisa.support.RolePermissionGrants;
import com.sonrisa.support.RoleSessions;

/**
 * What ADMIN, DENTIST and ASSISTANT may do: the grants of the real migrations against the {@code @PreAuthorize} rule of every
 * endpoint, evaluated by Spring Security itself. No database.
 */
class RolePermissionMatrixTest {

	private static final Set<String> FINANCE = Set.of("finance:read", "finance:config:manage", "finance:tariff:propose", "finance:tariff:validate",
			"finance:order:write", "finance:payment:write", "finance:payment:void", "finance:refund", "finance:expense:read",
			"finance:expense:write", "finance:expense:void", "finance:lab:read", "finance:lab:write", "finance:lab:pay", "finance:lab:void",
			"finance:report:read", "finance:report:receivables", "finance:report:export");

	private static List<Endpoint> endpoints;

	record Endpoint(String path, Class<?> controller, Method method) {

		boolean guarded() {
			return AnnotatedElementUtils.hasAnnotation(method, PreAuthorize.class) || AnnotatedElementUtils.hasAnnotation(controller, PreAuthorize.class);
		}

		boolean allows(String role) {
			Authentication user = session(role);
			AuthorizationResult result = new PreAuthorizeAuthorizationManager().authorize(() -> user,
					new SimpleMethodInvocation(Mockito.mock(controller), method, new Object[method.getParameterCount()]));
			return result != null && result.isGranted();
		}
	}

	private static Authentication session(String role) {
		var user = RoleSessions.principal(role, UUID.randomUUID());
		return UsernamePasswordAuthenticationToken.authenticated(user, null, user.getAuthorities());
	}

	@BeforeAll
	static void readEveryEndpoint() throws Exception {
		var scanner = new ClassPathScanningCandidateComponentProvider(false);
		scanner.addIncludeFilter(new AnnotationTypeFilter(RestController.class));
		endpoints = new ArrayList<>();
		for (var candidate : scanner.findCandidateComponents("com.sonrisa")) {
			Class<?> controller = ClassUtils.forName(candidate.getBeanClassName(), null);
			if (controller.getProtectionDomain().getCodeSource().getLocation().getPath().contains("test-classes")) {
				continue; // probe controllers of other tests
			}
			String base = path(AnnotatedElementUtils.findMergedAnnotation(controller, RequestMapping.class));
			for (Method method : controller.getDeclaredMethods()) {
				RequestMapping mapping = AnnotatedElementUtils.findMergedAnnotation(method, RequestMapping.class);
				if (mapping != null) {
					endpoints.add(new Endpoint(mapping.method()[0] + " " + base + path(mapping), controller, method));
				}
			}
		}
		assertThat(endpoints).hasSizeGreaterThan(200);
	}

	private static String path(RequestMapping mapping) {
		return mapping == null || mapping.path().length == 0 ? "" : mapping.path()[0];
	}

	private static List<Endpoint> where(Predicate<String> path) {
		List<Endpoint> found = endpoints.stream().filter(e -> path.test(e.path().substring(e.path().indexOf(' ') + 1))).toList();
		assertThat(found).isNotEmpty();
		return found;
	}

	private static void assertAllowed(List<Endpoint> selected, String... roles) {
		for (Endpoint endpoint : selected) {
			assertThat(Stream.of("ADMIN", "DENTIST", "ASSISTANT").filter(endpoint::allows)).as(endpoint.path())
					.containsExactlyInAnyOrder(roles);
		}
	}

	private static Set<String> plus(Set<String> some, String... more) {
		Set<String> all = new TreeSet<>(some);
		all.addAll(Arrays.asList(more));
		return all;
	}

	@Test
	void onlyTheThreeKnownRolesReceivePermissions() {
		assertThat(RolePermissionGrants.roles()).containsExactlyInAnyOrder("ADMIN", "DENTIST", "ASSISTANT");
	}

	@Test
	void adminHoldsAdministrativePermissionsOnly() {
		assertThat(RolePermissionGrants.of("ADMIN")).containsExactlyInAnyOrderElementsOf(plus(FINANCE,
				"clinic:read", "clinic:update", "user:read", "user:manage", "role:read", "audit:read", "professional:link",
				"file:read", "file:write", "patient:read", "patient:write", "patient:deactivate", "privacy:read", "privacy:write",
				"service:read", "service:manage", "appointment:read", "appointment:write", "dashboard:read", "template:manage",
				"messaging:read", "messaging:send", "messaging:config"));
	}

	@Test
	void dentistHoldsTheClinicalPermissionsAndNoUserAdministration() {
		assertThat(RolePermissionGrants.of("DENTIST")).containsExactlyInAnyOrderElementsOf(plus(FINANCE,
				"clinic:read", "patient:read", "privacy:read", "service:read", "appointment:read", "appointment:attend", "dashboard:read",
				"clinical:read", "clinical:write", "clinical:close", "template:manage", "template:approve",
				"document:read", "document:issue", "document:sign", "document:annul"));
	}

	@Test
	void assistantHoldsReceptionPermissionsOnly() {
		assertThat(RolePermissionGrants.of("ASSISTANT")).containsExactlyInAnyOrder("clinic:read", "patient:read", "patient:write",
				"privacy:read", "privacy:write", "service:read", "appointment:read", "appointment:write", "dashboard:read",
				"finance:read", "finance:payment:write");
	}

	@Test
	void everyClinicalRecordAndDocumentEndpointIsForTheDentistAlone() {
		assertAllowed(where(p -> p.contains("/clinical-record") || p.startsWith("/api/clinical") || p.startsWith("/api/patient-documents")), "DENTIST");
	}

	@Test
	void onlyTheDentistApprovesDocumentTemplates() {
		assertAllowed(where(p -> p.startsWith("/api/document-templates") && p.matches(".*/(approve|return|activate|deactivate|reactivate)")), "DENTIST");
	}

	@Test
	void usersRolesAuditAndProfessionalLinksAreForTheAdministratorAlone() {
		assertAllowed(where(p -> p.startsWith("/api/admin/") || p.startsWith("/api/clinic/professional-links")), "ADMIN");
	}

	@Test
	void genericFilesAreForTheAdministratorAlone() {
		assertAllowed(where(p -> p.startsWith("/api/files")), "ADMIN");
	}

	@Test
	void noEndpointChangesWhatARoleMayDo() {
		assertThat(where(p -> p.contains("/roles")).stream().map(Endpoint::path))
				.containsExactlyInAnyOrder("GET /api/admin/roles", "PUT /api/admin/users/{id}/roles");
	}

	@Test
	void onlyKnownEndpointsLackAMethodRule() {
		// Public ones, the user's own session, and the reports, whose rule is enforced by ReportService.
		assertThat(endpoints.stream().filter(e -> !e.guarded()).map(Endpoint::path)).isNotEmpty().allMatch(
				p -> p.matches("\\w+ /api/(public/(branding|signing/\\w+|whatsapp/webhook)|auth/(login|logout|me|change-password|password-reset(/request|/confirm)?)|finance/reports/.+)"));
	}

	@Test
	void everyRequiredPermissionExistsAndIsHeldBySomeRole() {
		Set<String> held = new TreeSet<>();
		RolePermissionGrants.roles().forEach(r -> held.addAll(RolePermissionGrants.of(r)));
		for (Endpoint endpoint : endpoints) {
			PreAuthorize rule = AnnotatedElementUtils.findMergedAnnotation(endpoint.method(), PreAuthorize.class);
			if (rule != null) {
				Matcher code = Pattern.compile("'([\\w:]+)'").matcher(rule.value());
				while (code.find()) {
					assertThat(held).as(endpoint.path()).contains(code.group(1));
				}
			}
		}
	}
}
