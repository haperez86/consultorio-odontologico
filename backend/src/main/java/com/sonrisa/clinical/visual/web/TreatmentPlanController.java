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
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.sonrisa.clinical.visual.application.TreatmentPlanService;
import com.sonrisa.clinical.visual.application.TreatmentPlanService.ItemCommand;
import com.sonrisa.clinical.visual.application.TreatmentPlanService.PlanCommand;
import com.sonrisa.clinical.visual.domain.TreatmentPlan.PlanDetail;
import com.sonrisa.clinical.visual.domain.TreatmentPlan.PlanItem;
import com.sonrisa.clinical.visual.domain.TreatmentPlan.PlanSummary;
import com.sonrisa.identity.domain.SonrisaUserDetails;
import com.sonrisa.shared.web.PlainText;

/** Treatment plans of a clinical record (RF-027). */
@RestController
@RequestMapping("/api/patients/{patientId}/clinical-record/treatment-plans")
class TreatmentPlanController {

	private final TreatmentPlanService service;

	TreatmentPlanController(TreatmentPlanService service) {
		this.service = service;
	}

	record ItemRequest(
			@NotBlank(message = "La descripción es obligatoria.") @PlainText
			@Size(max = 300, message = "La descripción admite hasta 300 caracteres.") String description,
			UUID serviceId,
			@Min(value = 11, message = "La pieza no es válida (numeración FDI).")
			@Max(value = 85, message = "La pieza no es válida (numeración FDI).") Integer toothCode,
			@Pattern(regexp = "^[MDVLO]$", message = "La superficie debe ser M, D, V, L u O.") String surface,
			@Min(value = 1, message = "Las sesiones deben estar entre 1 y 50.")
			@Max(value = 50, message = "Las sesiones deben estar entre 1 y 50.") Integer plannedSessions,
			@PlainText @Size(max = 100, message = "La zona admite hasta 100 caracteres.") String anatomicalArea) {

		ItemCommand toCommand() {
			return new ItemCommand(description.strip(), serviceId, toothCode, surface, plannedSessions,
					Texts.blankToNull(anatomicalArea));
		}
	}

	record ItemUpdateRequest(
			@NotBlank(message = "La descripción es obligatoria.") @PlainText
			@Size(max = 300, message = "La descripción admite hasta 300 caracteres.") String description,
			UUID serviceId,
			@Min(value = 11, message = "La pieza no es válida (numeración FDI).")
			@Max(value = 85, message = "La pieza no es válida (numeración FDI).") Integer toothCode,
			@Pattern(regexp = "^[MDVLO]$", message = "La superficie debe ser M, D, V, L u O.") String surface,
			@Min(value = 1, message = "Las sesiones deben estar entre 1 y 50.")
			@Max(value = 50, message = "Las sesiones deben estar entre 1 y 50.") Integer plannedSessions,
			@NotNull(message = "La versión es obligatoria.") Integer version,
			@PlainText @Size(max = 100, message = "La zona admite hasta 100 caracteres.") String anatomicalArea) {
	}

	record PlanRequest(
			@NotBlank(message = "El título es obligatorio.") @PlainText
			@Size(max = 150, message = "El título admite hasta 150 caracteres.") String title,
			@PlainText(allowLineBreaks = true)
			@Size(max = 4000, message = "El objetivo admite hasta 4000 caracteres.") String objective,
			@PlainText(allowLineBreaks = true)
			@Size(max = 4000, message = "Las alternativas admiten hasta 4000 caracteres.") String alternatives,
			@PlainText(allowLineBreaks = true)
			@Size(max = 4000, message = "Los riesgos admiten hasta 4000 caracteres.") String risks,
			@Valid @Size(max = 100, message = "Un plan admite hasta 100 ítems.") List<ItemRequest> items,
			@PlainText(allowLineBreaks = true)
			@Size(max = 4000, message = "La justificación admite hasta 4000 caracteres.") String justification) {
	}

	record PlanUpdateRequest(
			@NotBlank(message = "El título es obligatorio.") @PlainText
			@Size(max = 150, message = "El título admite hasta 150 caracteres.") String title,
			@PlainText(allowLineBreaks = true)
			@Size(max = 4000, message = "El objetivo admite hasta 4000 caracteres.") String objective,
			@PlainText(allowLineBreaks = true)
			@Size(max = 4000, message = "Las alternativas admiten hasta 4000 caracteres.") String alternatives,
			@PlainText(allowLineBreaks = true)
			@Size(max = 4000, message = "Los riesgos admiten hasta 4000 caracteres.") String risks,
			@NotNull(message = "La versión es obligatoria.") Integer version,
			@PlainText(allowLineBreaks = true)
			@Size(max = 4000, message = "La justificación admite hasta 4000 caracteres.") String justification) {
	}

	record DecisionRequest(@NotNull(message = "Indica la respuesta del paciente.") Boolean accepted,
			@PlainText @Size(max = 300, message = "El motivo admite hasta 300 caracteres.") String reason) {
	}

	record StatusRequest(
			@NotNull(message = "El estado es obligatorio.")
			@Pattern(regexp = "^CANCELADO$", message = "Solo se puede cambiar el estado a CANCELADO; los demás estados "
					+ "cambian al registrar procedimientos.") String to,
			@PlainText @Size(max = 300, message = "El motivo admite hasta 300 caracteres.") String reason) {
	}

	record CancelItemRequest(
			@PlainText @Size(max = 300, message = "El motivo admite hasta 300 caracteres.") String reason) {
	}

	@GetMapping
	@PreAuthorize("hasAuthority('clinical:read')")
	List<PlanSummary> list(@PathVariable UUID patientId, @RequestParam(required = false) String status) {
		return service.list(patientId, status == null || status.isBlank() ? null : status.strip().toUpperCase());
	}

	@GetMapping("/{planId}")
	@PreAuthorize("hasAuthority('clinical:read')")
	PlanDetail detail(@PathVariable UUID patientId, @PathVariable UUID planId) {
		return service.detail(patientId, planId);
	}

	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	@PreAuthorize("hasAuthority('clinical:write')")
	PlanDetail create(@AuthenticationPrincipal SonrisaUserDetails actor, @PathVariable UUID patientId,
			@Valid @RequestBody PlanRequest body) {
		List<ItemCommand> items = body.items() == null ? List.of()
				: body.items().stream().map(ItemRequest::toCommand).toList();
		return service.create(actor, patientId, new PlanCommand(body.title().strip(), Texts.blankToNull(body.objective()),
				Texts.blankToNull(body.alternatives()), Texts.blankToNull(body.risks()), items, Texts.blankToNull(body.justification())));
	}

	@PutMapping("/{planId}")
	@PreAuthorize("hasAuthority('clinical:write')")
	PlanDetail update(@AuthenticationPrincipal SonrisaUserDetails actor, @PathVariable UUID patientId,
			@PathVariable UUID planId, @Valid @RequestBody PlanUpdateRequest body) {
		return service.update(actor, patientId, planId, body.title().strip(), Texts.blankToNull(body.objective()),
				Texts.blankToNull(body.alternatives()), Texts.blankToNull(body.risks()), body.version(), Texts.blankToNull(body.justification()));
	}

	@PostMapping("/{planId}/status")
	@PreAuthorize("hasAuthority('clinical:write')")
	PlanDetail status(@AuthenticationPrincipal SonrisaUserDetails actor, @PathVariable UUID patientId,
			@PathVariable UUID planId, @Valid @RequestBody StatusRequest body) {
		return service.cancel(actor, patientId, planId, Texts.blankToNull(body.reason()));
	}

	@PostMapping("/{planId}/decision")
	@PreAuthorize("hasAuthority('clinical:write')")
	PlanDetail decision(@AuthenticationPrincipal SonrisaUserDetails actor, @PathVariable UUID patientId,
			@PathVariable UUID planId, @Valid @RequestBody DecisionRequest body) {
		return service.decide(actor, patientId, planId, body.accepted(), Texts.blankToNull(body.reason()));
	}

	@PostMapping("/{planId}/items")
	@ResponseStatus(HttpStatus.CREATED)
	@PreAuthorize("hasAuthority('clinical:write')")
	PlanItem addItem(@AuthenticationPrincipal SonrisaUserDetails actor, @PathVariable UUID patientId,
			@PathVariable UUID planId, @Valid @RequestBody ItemRequest body) {
		return service.addItem(actor, patientId, planId, body.toCommand());
	}

	@PutMapping("/{planId}/items/{itemId}")
	@PreAuthorize("hasAuthority('clinical:write')")
	PlanItem updateItem(@AuthenticationPrincipal SonrisaUserDetails actor, @PathVariable UUID patientId,
			@PathVariable UUID planId, @PathVariable UUID itemId, @Valid @RequestBody ItemUpdateRequest body) {
		return service.updateItem(actor, patientId, planId, itemId, new ItemCommand(body.description().strip(),
				body.serviceId(), body.toothCode(), body.surface(), body.plannedSessions(),
				Texts.blankToNull(body.anatomicalArea())), body.version());
	}

	@PostMapping("/{planId}/items/{itemId}/cancel")
	@PreAuthorize("hasAuthority('clinical:write')")
	PlanItem cancelItem(@AuthenticationPrincipal SonrisaUserDetails actor, @PathVariable UUID patientId,
			@PathVariable UUID planId, @PathVariable UUID itemId,
			@Valid @RequestBody(required = false) CancelItemRequest body) {
		return service.cancelItem(actor, patientId, planId, itemId,
				body == null ? null : Texts.blankToNull(body.reason()));
	}
}
