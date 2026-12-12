package com.sonrisa.clinical.core.web;

import java.util.List;
import java.util.UUID;

import jakarta.validation.Valid;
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

import com.sonrisa.clinical.core.application.AddendumService;
import com.sonrisa.clinical.core.domain.ClinicalCommands.AddendumInput;
import com.sonrisa.clinical.core.domain.ClinicalViews.Addendum;
import com.sonrisa.identity.domain.SonrisaUserDetails;
import com.sonrisa.shared.web.PlainText;

/** Addenda to closed clinical entries (RF-029, CA-07). */
@RestController
@RequestMapping("/api/patients/{patientId}/clinical-record/addenda")
class AddendumController {

	private final AddendumService service;

	AddendumController(AddendumService service) {
		this.service = service;
	}

	record AddendumRequest(
			@NotBlank(message = "El tipo de registro es obligatorio.")
			@Pattern(regexp = "ENCOUNTER|ANAMNESIS|DIAGNOSIS|TREATMENT_PLAN", message = "El tipo de registro no es válido.") String targetType,
			@NotNull(message = "El registro a aclarar es obligatorio.") UUID targetId,
			@NotBlank(message = "El motivo es obligatorio.") @PlainText
			@Size(min = 5, max = 300, message = "El motivo debe tener entre 5 y 300 caracteres.") String reason,
			@NotBlank(message = "El contenido es obligatorio.") @PlainText(allowLineBreaks = true)
			@Size(max = 4000, message = "El contenido admite hasta 4000 caracteres.") String content) {
	}

	@GetMapping
	@PreAuthorize("hasAuthority('clinical:read')")
	List<Addendum> list(@PathVariable UUID patientId, @RequestParam(required = false) String targetType,
			@RequestParam(required = false) UUID targetId) {
		return service.list(patientId, targetType, targetId);
	}

	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	@PreAuthorize("hasAuthority('clinical:close')")
	Addendum create(@AuthenticationPrincipal SonrisaUserDetails actor, @PathVariable UUID patientId,
			@Valid @RequestBody AddendumRequest body) {
		return service.create(actor, patientId,
				new AddendumInput(body.targetType(), body.targetId(), body.reason(), body.content()));
	}
}
