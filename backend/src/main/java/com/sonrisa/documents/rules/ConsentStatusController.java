package com.sonrisa.documents.rules;

import java.util.UUID;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/** Consent status shown next to an encounter; same permission as reading the encounter itself. */
@RestController
class ConsentStatusController {

	private final DocumentRuleService service;

	ConsentStatusController(DocumentRuleService service) {
		this.service = service;
	}

	@GetMapping("/api/patients/{patientId}/encounters/{encounterId}/consent-status")
	@PreAuthorize("hasAuthority('clinical:read')")
	DocumentRuleService.ConsentStatus status(@PathVariable UUID patientId, @PathVariable UUID encounterId) {
		return service.consentStatus(patientId, encounterId);
	}
}
