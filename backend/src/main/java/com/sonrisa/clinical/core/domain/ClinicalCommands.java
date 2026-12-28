package com.sonrisa.clinical.core.domain;

import java.util.List;
import java.util.UUID;

/** Validated inputs of the clinical core, independent of the web layer. */
public final class ClinicalCommands {

	private ClinicalCommands() {
	}

	public record AnamnesisInput(String chiefComplaint, String currentIllness, String medicalHistory,
			String surgicalHistory, String familyHistory, String dentalHistory, String habits, String occupation,
			List<String> conditions, Integer pregnancyWeeks, UUID encounterId) {
	}

	public record AllergyInput(String substance, String reaction, String notes) {
	}

	public record MedicationInput(String name, String dose, String notes) {
	}

	public record EncounterOpen(String reason, UUID appointmentId) {
	}

	public record EncounterEdit(String reason, String proceduresSummary, String findings, String indications,
			String followUpPlan, int version, String assessment, String prognosis, String supplies,
			String incidents, String patientResponse) {
	}

	public record ExamInput(String extraoral, String intraoral, String tmj, String softTissue, String periodontium,
			String observations) {
	}

	public record ProcedureInput(String description, Integer toothCode, String surface, String notes,
			UUID treatmentItemId, boolean completesItem, String anatomicalArea) {
	}

	public record AddendumInput(String targetType, UUID targetId, String reason, String content) {
	}
}
