package com.sonrisa.clinical.orthodontics.web;

import java.util.List;
import java.util.UUID;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.sonrisa.clinical.orthodontics.application.OrthodonticValueService;
import com.sonrisa.clinical.orthodontics.application.OrthodonticValueService.SaveCommand;
import com.sonrisa.clinical.orthodontics.domain.OrthodonticViews.FieldState;
import com.sonrisa.clinical.orthodontics.domain.OrthodonticViews.State;
import com.sonrisa.clinical.orthodontics.domain.OrthodonticViews.Version;
import com.sonrisa.identity.domain.SonrisaUserDetails;

/**
 * Orthodontic clinical values of a patient's record. There is deliberately no endpoint that confirms several values at once:
 * every confirmation is an act of the dentist on one value. Authorization is checked here and again by the service, which
 * resolves everything through the patient's own record (another patient's data answers 404, never 403).
 */
@RestController
@RequestMapping("/api/patients/{patientId}/clinical-record/orthodontics")
class OrthodonticController {

	private final OrthodonticValueService service;

	OrthodonticController(OrthodonticValueService service) {
		this.service = service;
	}

	/** Only these fields are read from the client; who confirmed and when is always decided by the server. */
	record SaveRequest(Integer expectedVersionNo, String valueKind, String valueText, List<Integer> teeth, String scopeCode,
			String justification, String printedJustification, String action, UUID sourceRefId) {
	}

	record ConfirmRequest(Integer versionNo) {
	}

	@GetMapping
	@PreAuthorize("hasAuthority('clinical:read')")
	State state(@AuthenticationPrincipal SonrisaUserDetails actor, @PathVariable UUID patientId) {
		return service.state(actor, patientId);
	}

	@PutMapping("/{fieldKey}")
	@PreAuthorize("hasAuthority('clinical:write')")
	FieldState save(@AuthenticationPrincipal SonrisaUserDetails actor, @PathVariable UUID patientId, @PathVariable String fieldKey,
			@RequestBody SaveRequest body) {
		return service.save(actor, patientId, fieldKey, new SaveCommand(body.expectedVersionNo(), body.valueKind(), body.valueText(),
				body.teeth(), body.scopeCode(), body.justification(), body.printedJustification(), body.action(), body.sourceRefId()));
	}

	@PostMapping("/{fieldKey}/confirm")
	@PreAuthorize("hasAuthority('clinical:write')")
	FieldState confirm(@AuthenticationPrincipal SonrisaUserDetails actor, @PathVariable UUID patientId, @PathVariable String fieldKey,
			@RequestBody ConfirmRequest body) {
		return service.confirm(actor, patientId, fieldKey, body.versionNo());
	}

	@GetMapping("/{fieldKey}/history")
	@PreAuthorize("hasAuthority('clinical:read')")
	List<Version> history(@PathVariable UUID patientId, @PathVariable String fieldKey) {
		return service.history(patientId, fieldKey);
	}
}
