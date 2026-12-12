package com.sonrisa.clinical.visual.web;

import java.util.List;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.sonrisa.clinical.visual.application.DiagnosisService;
import com.sonrisa.clinical.visual.domain.DiagnosisEntry;
import com.sonrisa.identity.domain.SonrisaUserDetails;
import com.sonrisa.shared.web.ApiException;
import com.sonrisa.shared.web.PlainText;

/** Diagnoses of a clinical record (RF-026): written only by the professional. */
@RestController
@RequestMapping("/api/patients/{patientId}/clinical-record/diagnoses")
class DiagnosisController {

	private final DiagnosisService service;

	DiagnosisController(DiagnosisService service) {
		this.service = service;
	}

	record CreateRequest(
			@NotNull(message = "La atención es obligatoria.") UUID encounterId,
			@NotBlank(message = "La descripción es obligatoria.") @PlainText(allowLineBreaks = true)
			@Size(max = 2000, message = "La descripción admite hasta 2000 caracteres.") String description,
			@Min(value = 11, message = "La pieza no es válida (numeración FDI).")
			@Max(value = 85, message = "La pieza no es válida (numeración FDI).") Integer toothCode) {
	}

	record ReviseRequest(
			@NotNull(message = "La atención es obligatoria.") UUID encounterId,
			@PlainText(allowLineBreaks = true)
			@Pattern(regexp = Texts.NOT_BLANK_MULTILINE, message = "La descripción no puede estar vacía.")
			@Size(max = 2000, message = "La descripción admite hasta 2000 caracteres.") String description,
			@Pattern(regexp = "^(ACTIVE|RESOLVED)$", message = "El estado debe ser ACTIVE o RESOLVED.") String status) {
	}

	@GetMapping
	@PreAuthorize("hasAuthority('clinical:read')")
	List<DiagnosisEntry> list(@PathVariable UUID patientId, @RequestParam(defaultValue = "ACTIVE") String status) {
		return switch (status.toUpperCase(java.util.Locale.ROOT)) {
			case "ACTIVE" -> service.list(patientId, "ACTIVE");
			case "RESOLVED" -> service.list(patientId, "RESOLVED");
			case "ALL" -> service.list(patientId, null);
			default -> throw new ApiException(HttpStatus.BAD_REQUEST, "El estado debe ser ACTIVE, RESOLVED o ALL.");
		};
	}

	@GetMapping("/{id}/history")
	@PreAuthorize("hasAuthority('clinical:read')")
	List<DiagnosisEntry> history(@PathVariable UUID patientId, @PathVariable UUID id) {
		return service.history(patientId, id);
	}

	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	@PreAuthorize("hasAuthority('clinical:write')")
	DiagnosisEntry create(@AuthenticationPrincipal SonrisaUserDetails actor, @PathVariable UUID patientId,
			@Valid @RequestBody CreateRequest body) {
		return service.create(actor, patientId, body.encounterId(), body.description().strip(), body.toothCode());
	}

	@PostMapping("/{id}/revise")
	@ResponseStatus(HttpStatus.CREATED)
	@PreAuthorize("hasAuthority('clinical:write')")
	DiagnosisEntry revise(@AuthenticationPrincipal SonrisaUserDetails actor, @PathVariable UUID patientId,
			@PathVariable UUID id, @Valid @RequestBody ReviseRequest body) {
		String description = Texts.blankToNull(body.description());
		if (description == null && body.status() == null) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "Indica la nueva descripción o el nuevo estado.");
		}
		return service.revise(actor, patientId, id, body.encounterId(), description, body.status());
	}
}
