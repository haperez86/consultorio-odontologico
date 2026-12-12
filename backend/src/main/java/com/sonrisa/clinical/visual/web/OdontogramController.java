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

import com.sonrisa.clinical.visual.application.OdontogramService;
import com.sonrisa.clinical.visual.application.OdontogramService.FindingCommand;
import com.sonrisa.clinical.visual.domain.Dentition;
import com.sonrisa.clinical.visual.domain.Odontogram;
import com.sonrisa.clinical.visual.domain.ToothFindingEntry;
import com.sonrisa.identity.domain.SonrisaUserDetails;
import com.sonrisa.shared.web.ApiException;
import com.sonrisa.shared.web.PlainText;

/** Odontogram of a patient's clinical record (RF-024, RF-025). */
@RestController
@RequestMapping("/api/patients/{patientId}/clinical-record/odontogram")
class OdontogramController {

	private final OdontogramService service;

	OdontogramController(OdontogramService service) {
		this.service = service;
	}

	record FindingRequest(
			@NotNull(message = "La atención es obligatoria.") UUID encounterId,
			@NotNull(message = "La pieza es obligatoria.")
			@Min(value = 11, message = "La pieza no es válida (numeración FDI).")
			@Max(value = 85, message = "La pieza no es válida (numeración FDI).") Integer toothCode,
			@Pattern(regexp = "^[MDVLO]$", message = "La superficie debe ser M, D, V, L u O.") String surface,
			@NotBlank(message = "La condición es obligatoria.")
			@Size(max = 30, message = "La condición no es válida.") String conditionCode,
			@PlainText(allowLineBreaks = true)
			@Size(max = 500, message = "Las notas admiten hasta 500 caracteres.") String notes) {
	}

	@GetMapping
	@PreAuthorize("hasAuthority('clinical:read')")
	Odontogram odontogram(@AuthenticationPrincipal SonrisaUserDetails actor, @PathVariable UUID patientId,
			@RequestParam(required = false) String dentition) {
		Dentition parsed = Dentition.parse(dentition);
		if (parsed == null) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "La dentición debe ser ADULT o TEMPORARY.");
		}
		return service.odontogram(actor, patientId, parsed);
	}

	@GetMapping("/teeth/{code}/history")
	@PreAuthorize("hasAuthority('clinical:read')")
	List<ToothFindingEntry> history(@AuthenticationPrincipal SonrisaUserDetails actor, @PathVariable UUID patientId,
			@PathVariable int code) {
		return service.history(actor, patientId, code);
	}

	@PostMapping("/findings")
	@ResponseStatus(HttpStatus.CREATED)
	@PreAuthorize("hasAuthority('clinical:write')")
	ToothFindingEntry register(@AuthenticationPrincipal SonrisaUserDetails actor, @PathVariable UUID patientId,
			@Valid @RequestBody FindingRequest body) {
		return service.register(actor, patientId, new FindingCommand(body.encounterId(), body.toothCode(),
				body.surface(), body.conditionCode().strip(), Texts.blankToNull(body.notes())));
	}
}
