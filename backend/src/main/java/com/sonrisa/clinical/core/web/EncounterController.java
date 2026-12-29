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
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.sonrisa.clinical.core.application.EncounterService;
import com.sonrisa.clinical.core.domain.ClinicalCommands.EncounterEdit;
import com.sonrisa.clinical.core.domain.ClinicalCommands.EncounterOpen;
import com.sonrisa.clinical.core.domain.ClinicalCommands.ExamInput;
import com.sonrisa.clinical.core.domain.ClinicalCommands.ProcedureInput;
import com.sonrisa.clinical.core.domain.ClinicalViews.AppointmentOption;
import com.sonrisa.clinical.core.domain.ClinicalViews.EncounterDetail;
import com.sonrisa.clinical.core.domain.ClinicalViews.EncounterSummary;
import com.sonrisa.clinical.core.domain.ClinicalViews.Exam;
import com.sonrisa.clinical.core.domain.ClinicalViews.Procedure;
import com.sonrisa.identity.domain.SonrisaUserDetails;
import com.sonrisa.shared.web.PageResponse;
import com.sonrisa.shared.web.PlainText;

/** Encounters, exam, procedures and closing (RF-023, RF-028, RF-041). */
@RestController
@RequestMapping("/api/patients/{patientId}/clinical-record/encounters")
class EncounterController {

	private final EncounterService service;

	EncounterController(EncounterService service) {
		this.service = service;
	}

	record OpenRequest(
			@NotBlank(message = "El motivo de la atención es obligatorio.") @PlainText
			@Size(max = 500, message = "El motivo admite hasta 500 caracteres.") String reason,
			UUID appointmentId) {
	}

	record UpdateRequest(
			@NotBlank(message = "El motivo de la atención es obligatorio.") @PlainText
			@Size(max = 500, message = "El motivo admite hasta 500 caracteres.") String reason,
			@PlainText(allowLineBreaks = true) @Size(max = 4000, message = "Los procedimientos admiten hasta 4000 caracteres.") String proceduresSummary,
			@PlainText(allowLineBreaks = true) @Size(max = 4000, message = "Los hallazgos admiten hasta 4000 caracteres.") String findings,
			@PlainText(allowLineBreaks = true) @Size(max = 4000, message = "Las indicaciones admiten hasta 4000 caracteres.") String indications,
			@PlainText(allowLineBreaks = true) @Size(max = 4000, message = "El seguimiento admite hasta 4000 caracteres.") String followUpPlan,
			@PlainText(allowLineBreaks = true) @Size(max = 4000, message = "La valoración admite hasta 4000 caracteres.") String assessment,
			@PlainText(allowLineBreaks = true) @Size(max = 4000, message = "El pronóstico admite hasta 4000 caracteres.") String prognosis,
			@PlainText(allowLineBreaks = true) @Size(max = 4000, message = "Medicamentos y materiales admiten hasta 4000 caracteres.") String supplies,
			@PlainText(allowLineBreaks = true) @Size(max = 4000, message = "Los incidentes admiten hasta 4000 caracteres.") String incidents,
			@PlainText(allowLineBreaks = true) @Size(max = 4000, message = "La respuesta del paciente admite hasta 4000 caracteres.") String patientResponse,
			@NotNull(message = "La versión es obligatoria.") Integer version) {
	}

	record ExamRequest(
			@PlainText(allowLineBreaks = true) @Size(max = 4000, message = "El examen extraoral admite hasta 4000 caracteres.") String extraoral,
			@PlainText(allowLineBreaks = true) @Size(max = 4000, message = "El examen intraoral admite hasta 4000 caracteres.") String intraoral,
			@PlainText(allowLineBreaks = true) @Size(max = 4000, message = "El examen de la ATM admite hasta 4000 caracteres.") String tmj,
			@PlainText(allowLineBreaks = true) @Size(max = 4000, message = "Los tejidos blandos admiten hasta 4000 caracteres.") String softTissue,
			@PlainText(allowLineBreaks = true) @Size(max = 4000, message = "El periodonto admite hasta 4000 caracteres.") String periodontium,
			@PlainText(allowLineBreaks = true) @Size(max = 4000, message = "Las observaciones admiten hasta 4000 caracteres.") String observations) {
	}

	record ProcedureRequest(
			@NotBlank(message = "La descripción del procedimiento es obligatoria.") @PlainText
			@Size(max = 300, message = "La descripción admite hasta 300 caracteres.") String description,
			Integer toothCode,
			@Pattern(regexp = "[MDVLO]", message = "La superficie debe ser M, D, V, L u O.") String surface,
			@PlainText(allowLineBreaks = true) @Size(max = 500, message = "Las notas admiten hasta 500 caracteres.") String notes,
			UUID treatmentItemId, Boolean completesItem,
			@PlainText @Size(max = 100, message = "La zona admite hasta 100 caracteres.") String anatomicalArea) {
	}

	record CloseRequest(@NotNull(message = "La versión es obligatoria.") Integer version) {
	}

	@GetMapping
	@PreAuthorize("hasAuthority('clinical:read')")
	PageResponse<EncounterSummary> list(@PathVariable UUID patientId,
			@RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
		return service.list(patientId, page, size);
	}

	@GetMapping("/appointment-options")
	@PreAuthorize("hasAuthority('clinical:write')")
	List<AppointmentOption> appointmentOptions(@PathVariable UUID patientId) {
		return service.appointmentOptions(patientId);
	}

	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	@PreAuthorize("hasAuthority('clinical:write')")
	EncounterDetail open(@AuthenticationPrincipal SonrisaUserDetails actor, @PathVariable UUID patientId,
			@Valid @RequestBody OpenRequest body) {
		return service.open(actor, patientId, new EncounterOpen(body.reason(), body.appointmentId()));
	}

	@GetMapping("/{id}")
	@PreAuthorize("hasAuthority('clinical:read')")
	EncounterDetail detail(@AuthenticationPrincipal SonrisaUserDetails actor, @PathVariable UUID patientId,
			@PathVariable UUID id) {
		return service.detail(actor, patientId, id);
	}

	@PutMapping("/{id}")
	@PreAuthorize("hasAuthority('clinical:write')")
	EncounterDetail update(@AuthenticationPrincipal SonrisaUserDetails actor, @PathVariable UUID patientId,
			@PathVariable UUID id, @Valid @RequestBody UpdateRequest body) {
		return service.update(actor, patientId, id, new EncounterEdit(body.reason(), body.proceduresSummary(),
				body.findings(), body.indications(), body.followUpPlan(), body.version(),
				body.assessment(), body.prognosis(), body.supplies(), body.incidents(), body.patientResponse()));
	}

	@PutMapping("/{id}/exam")
	@PreAuthorize("hasAuthority('clinical:write')")
	Exam saveExam(@AuthenticationPrincipal SonrisaUserDetails actor, @PathVariable UUID patientId,
			@PathVariable UUID id, @Valid @RequestBody ExamRequest body) {
		return service.saveExam(actor, patientId, id, new ExamInput(body.extraoral(), body.intraoral(), body.tmj(),
				body.softTissue(), body.periodontium(), body.observations()));
	}

	@PostMapping("/{id}/procedures")
	@ResponseStatus(HttpStatus.CREATED)
	@PreAuthorize("hasAuthority('clinical:write')")
	Procedure addProcedure(@AuthenticationPrincipal SonrisaUserDetails actor, @PathVariable UUID patientId,
			@PathVariable UUID id, @Valid @RequestBody ProcedureRequest body) {
		return service.addProcedure(actor, patientId, id, new ProcedureInput(body.description(), body.toothCode(),
				body.surface(), body.notes(), body.treatmentItemId(), Boolean.TRUE.equals(body.completesItem()), body.anatomicalArea()));
	}

	@PostMapping("/{id}/close")
	@PreAuthorize("hasAuthority('clinical:close')")
	EncounterDetail close(@AuthenticationPrincipal SonrisaUserDetails actor, @PathVariable UUID patientId,
			@PathVariable UUID id, @Valid @RequestBody CloseRequest body) {
		return service.close(actor, patientId, id, body.version());
	}
}
