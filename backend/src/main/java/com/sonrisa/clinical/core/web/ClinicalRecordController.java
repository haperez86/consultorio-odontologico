package com.sonrisa.clinical.core.web;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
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

import com.sonrisa.clinical.core.application.ClinicalRecordService;
import com.sonrisa.clinical.core.domain.ClinicalCommands.AllergyInput;
import com.sonrisa.clinical.core.domain.ClinicalCommands.AnamnesisInput;
import com.sonrisa.clinical.core.domain.ClinicalCommands.MedicationInput;
import com.sonrisa.clinical.core.domain.ClinicalViews.Allergy;
import com.sonrisa.clinical.core.domain.ClinicalViews.Anamnesis;
import com.sonrisa.clinical.core.domain.ClinicalViews.AnamnesisHistory;
import com.sonrisa.clinical.core.domain.ClinicalViews.ClinicalSummary;
import com.sonrisa.clinical.core.domain.ClinicalViews.Medication;
import com.sonrisa.identity.domain.SonrisaUserDetails;
import com.sonrisa.shared.web.PlainText;

/** Clinical record, anamnesis, allergies and medications (RF-019..RF-022). */
@RestController
@RequestMapping("/api/patients/{patientId}/clinical-record")
class ClinicalRecordController {

	private final ClinicalRecordService service;

	ClinicalRecordController(ClinicalRecordService service) {
		this.service = service;
	}

	record AnamnesisRequest(
			@PlainText(allowLineBreaks = true) @Size(max = 4000, message = "El motivo de consulta admite hasta 4000 caracteres.") String chiefComplaint,
			@PlainText(allowLineBreaks = true) @Size(max = 4000, message = "La enfermedad actual admite hasta 4000 caracteres.") String currentIllness,
			@PlainText(allowLineBreaks = true) @Size(max = 4000, message = "Los antecedentes médicos admiten hasta 4000 caracteres.") String medicalHistory,
			@PlainText(allowLineBreaks = true) @Size(max = 4000, message = "Los antecedentes quirúrgicos admiten hasta 4000 caracteres.") String surgicalHistory,
			@PlainText(allowLineBreaks = true) @Size(max = 4000, message = "Los antecedentes familiares admiten hasta 4000 caracteres.") String familyHistory,
			@PlainText(allowLineBreaks = true) @Size(max = 4000, message = "Los antecedentes odontológicos admiten hasta 4000 caracteres.") String dentalHistory,
			@PlainText(allowLineBreaks = true) @Size(max = 4000, message = "Los hábitos admiten hasta 4000 caracteres.") String habits,
			@PlainText @Size(max = 120, message = "La ocupación admite hasta 120 caracteres.") String occupation,
			@Size(max = 30, message = "Se admiten hasta 30 condiciones.") List<@NotBlank(message = "Las condiciones no pueden estar vacías.")
					@Pattern(regexp = "[^\\p{Cntrl}]*", message = "El texto contiene caracteres no permitidos.") @Size(max = 100, message = "Cada condición admite hasta 100 caracteres.") String> conditions,
			@Min(value = 1, message = "Las semanas de embarazo deben estar entre 1 y 45.")
			@Max(value = 45, message = "Las semanas de embarazo deben estar entre 1 y 45.") Integer pregnancyWeeks,
			UUID encounterId) {
	}

	record AllergyRequest(
			@NotBlank(message = "La sustancia es obligatoria.") @PlainText
			@Size(max = 150, message = "La sustancia admite hasta 150 caracteres.") String substance,
			@PlainText @Size(max = 300, message = "La reacción admite hasta 300 caracteres.") String reaction,
			@PlainText(allowLineBreaks = true) @Size(max = 500, message = "Las notas admiten hasta 500 caracteres.") String notes) {
	}

	record MedicationRequest(
			@NotBlank(message = "El nombre del medicamento es obligatorio.") @PlainText
			@Size(max = 150, message = "El nombre admite hasta 150 caracteres.") String name,
			@PlainText @Size(max = 150, message = "La dosis admite hasta 150 caracteres.") String dose,
			@PlainText(allowLineBreaks = true) @Size(max = 500, message = "Las notas admiten hasta 500 caracteres.") String notes) {
	}

	record NumberRequest(
			@NotBlank(message = "Indique si el número es automático (SEQUENCE) o físico (PHYSICAL).")
			@Pattern(regexp = "SEQUENCE|PHYSICAL", message = "El modo debe ser SEQUENCE o PHYSICAL.") String mode,
			@Size(max = 30, message = "El número no puede superar 30 caracteres.") String number, boolean confirmed) {
	}

	record EndRequest(
			@NotBlank(message = "El motivo es obligatorio.") @PlainText
			@Size(min = 5, max = 300, message = "El motivo debe tener entre 5 y 300 caracteres.") String reason) {
	}

	@GetMapping
	@PreAuthorize("hasAuthority('clinical:read')")
	Object summary(@AuthenticationPrincipal SonrisaUserDetails actor, @PathVariable UUID patientId) {
		ClinicalSummary summary = service.summary(actor, patientId);
		return summary.opened() ? summary : Map.of("opened", false);
	}

	@PostMapping
	@PreAuthorize("hasAuthority('clinical:write')")
	ResponseEntity<ClinicalSummary> open(@AuthenticationPrincipal SonrisaUserDetails actor,
			@PathVariable UUID patientId) {
		ClinicalRecordService.OpenResult result = service.open(actor, patientId);
		return ResponseEntity.status(result.created() ? HttpStatus.CREATED : HttpStatus.OK).body(result.summary());
	}

	/** Assigns the permanent clinical record number (once). Only a user who can write clinical information may do it. */
	@PostMapping("/number")
	@PreAuthorize("hasAuthority('clinical:write')")
	ClinicalSummary assignNumber(@AuthenticationPrincipal SonrisaUserDetails actor, @PathVariable UUID patientId,
			@Valid @RequestBody NumberRequest body) {
		return service.assignNumber(actor, patientId, body.mode(), body.number(), body.confirmed());
	}

	@GetMapping("/anamnesis")
	@PreAuthorize("hasAuthority('clinical:read')")
	AnamnesisHistory anamnesis(@AuthenticationPrincipal SonrisaUserDetails actor, @PathVariable UUID patientId) {
		return service.anamnesis(actor, patientId);
	}

	@PostMapping("/anamnesis")
	@ResponseStatus(HttpStatus.CREATED)
	@PreAuthorize("hasAuthority('clinical:write')")
	Anamnesis saveAnamnesis(@AuthenticationPrincipal SonrisaUserDetails actor, @PathVariable UUID patientId,
			@Valid @RequestBody AnamnesisRequest body) {
		return service.saveAnamnesis(actor, patientId,
				new AnamnesisInput(body.chiefComplaint(), body.currentIllness(), body.medicalHistory(),
						body.surgicalHistory(), body.familyHistory(), body.dentalHistory(), body.habits(),
						body.occupation(), body.conditions(), body.pregnancyWeeks(), body.encounterId()));
	}

	@GetMapping("/allergies")
	@PreAuthorize("hasAuthority('clinical:read')")
	List<Allergy> allergies(@PathVariable UUID patientId, @RequestParam(required = false) Boolean active) {
		return service.allergies(patientId, active);
	}

	@PostMapping("/allergies")
	@ResponseStatus(HttpStatus.CREATED)
	@PreAuthorize("hasAuthority('clinical:write')")
	Allergy addAllergy(@AuthenticationPrincipal SonrisaUserDetails actor, @PathVariable UUID patientId,
			@Valid @RequestBody AllergyRequest body) {
		return service.addAllergy(actor, patientId, new AllergyInput(body.substance(), body.reaction(), body.notes()));
	}

	@PostMapping("/allergies/{id}/end")
	@PreAuthorize("hasAuthority('clinical:write')")
	Allergy endAllergy(@AuthenticationPrincipal SonrisaUserDetails actor, @PathVariable UUID patientId,
			@PathVariable UUID id, @Valid @RequestBody EndRequest body) {
		return service.endAllergy(actor, patientId, id, body.reason());
	}

	@GetMapping("/medications")
	@PreAuthorize("hasAuthority('clinical:read')")
	List<Medication> medications(@PathVariable UUID patientId, @RequestParam(required = false) Boolean active) {
		return service.medications(patientId, active);
	}

	@PostMapping("/medications")
	@ResponseStatus(HttpStatus.CREATED)
	@PreAuthorize("hasAuthority('clinical:write')")
	Medication addMedication(@AuthenticationPrincipal SonrisaUserDetails actor, @PathVariable UUID patientId,
			@Valid @RequestBody MedicationRequest body) {
		return service.addMedication(actor, patientId, new MedicationInput(body.name(), body.dose(), body.notes()));
	}

	@PostMapping("/medications/{id}/end")
	@PreAuthorize("hasAuthority('clinical:write')")
	Medication endMedication(@AuthenticationPrincipal SonrisaUserDetails actor, @PathVariable UUID patientId,
			@PathVariable UUID id, @Valid @RequestBody EndRequest body) {
		return service.endMedication(actor, patientId, id, body.reason());
	}
}
