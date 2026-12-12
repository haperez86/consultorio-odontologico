package com.sonrisa.documents.rules;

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
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.sonrisa.documents.rules.DocumentRuleService.DocumentSet;
import com.sonrisa.documents.rules.DocumentRuleService.RuleInput;
import com.sonrisa.documents.rules.DocumentRuleService.RuleView;
import com.sonrisa.identity.domain.SonrisaUserDetails;

/** Service/template matrix (RF-057, RF-058) and document-set resolution. Permissions are checked again in the service. */
@RestController
@RequestMapping("/api/document-rules")
class DocumentRuleController {

	private static final String READ = "hasAnyAuthority('template:manage','document:issue')";
	private static final String MANAGE = "hasAuthority('template:manage')";
	private static final String ISSUE = "hasAuthority('document:issue')";

	private final DocumentRuleService service;

	DocumentRuleController(DocumentRuleService service) {
		this.service = service;
	}

	record LevelRequest(String level) {
	}

	@GetMapping
	@PreAuthorize(READ)
	List<RuleView> list(@AuthenticationPrincipal SonrisaUserDetails actor, @RequestParam(required = false) UUID serviceId,
			@RequestParam(defaultValue = "false") boolean onlyActive) {
		return service.list(actor, serviceId, onlyActive);
	}

	@PostMapping
	@PreAuthorize(MANAGE)
	@ResponseStatus(HttpStatus.CREATED)
	RuleView create(@AuthenticationPrincipal SonrisaUserDetails actor, @RequestBody RuleInput input) {
		return service.create(actor, input);
	}

	@PutMapping("/{id}")
	@PreAuthorize(MANAGE)
	RuleView updateLevel(@AuthenticationPrincipal SonrisaUserDetails actor, @PathVariable UUID id,
			@RequestBody LevelRequest request) {
		return service.updateLevel(actor, id, request.level());
	}

	@PostMapping("/{id}/deactivate")
	@PreAuthorize(MANAGE)
	RuleView deactivate(@AuthenticationPrincipal SonrisaUserDetails actor, @PathVariable UUID id) {
		return service.setActive(actor, id, false);
	}

	@PostMapping("/{id}/activate")
	@PreAuthorize(MANAGE)
	RuleView activate(@AuthenticationPrincipal SonrisaUserDetails actor, @PathVariable UUID id) {
		return service.setActive(actor, id, true);
	}

	/** Documents a treatment needs for a patient, from the active rules; the set is proposed, never issued here. */
	@GetMapping("/resolve")
	@PreAuthorize(ISSUE)
	DocumentSet resolve(@AuthenticationPrincipal SonrisaUserDetails actor, @RequestParam UUID patientId,
			@RequestParam List<UUID> serviceIds) {
		return service.resolve(actor, patientId, serviceIds);
	}
}
