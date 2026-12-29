package com.sonrisa.clinical.core.domain;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Read models of the clinical core (record, anamnesis, allergies, medications, encounters, addenda). */
public final class ClinicalViews {

	private ClinicalViews() {
	}

	public record Author(UUID id, String displayName) {
	}

	public record Allergy(UUID id, String substance, String reaction, String notes, Instant createdAt, Author author,
			Instant endedAt, String endReason) {
	}

	public record Medication(UUID id, String name, String dose, String notes, Instant createdAt, Author author,
			Instant endedAt, String endReason) {
	}

	public record Anamnesis(UUID id, int version, String chiefComplaint, String currentIllness, String medicalHistory,
			String surgicalHistory, String familyHistory, String dentalHistory, String habits, String occupation,
			List<String> conditions, Integer pregnancyWeeks, UUID encounterId, Instant createdAt, Author author) {
	}

	public record AnamnesisHistory(Anamnesis current, List<Anamnesis> history) {
	}

	public record EncounterSummary(UUID id, String status, Instant startedAt, Author professional, String reason,
			Instant closedAt, UUID appointmentId) {
	}

	/** An appointment a new encounter can be linked to. */
	public record AppointmentOption(UUID id, Instant startsAt, String serviceName) {
	}

	public record Exam(UUID id, String extraoral, String intraoral, String tmj, String softTissue, String periodontium,
			String observations, Instant updatedAt, Author author) {
	}

	public record Procedure(UUID id, UUID encounterId, UUID treatmentItemId, String description, Integer toothCode,
			String surface, String notes, boolean completesItem, Instant createdAt, Author author, String anatomicalArea,
			String treatmentItemLabel) {
	}

	public record DiagnosisEntry(UUID id, Integer toothCode, String description, String status, UUID encounterId,
			UUID supersedesId, Instant createdAt, Author author) {
	}

	public record ToothFindingEntry(UUID id, int toothCode, String surface, String conditionCode,
			String conditionName, String notes, UUID encounterId, Instant createdAt, Author author) {
	}

	public record Addendum(UUID id, String targetType, UUID targetId, String reason, String content, Instant createdAt,
			Author author) {
	}

	public record EncounterDetail(UUID id, String status, Instant startedAt, Author professional, String reason,
			String proceduresSummary, String findings, String indications, String followUpPlan, int version,
			Instant closedAt, Author closedBy, UUID appointmentId, Exam exam, List<Procedure> procedures,
			List<DiagnosisEntry> diagnoses, List<ToothFindingEntry> toothFindings, List<Addendum> addenda,
			String assessment, String prognosis, String supplies, String incidents, String patientResponse) {
	}

	public record Alerts(List<Allergy> allergies, List<Medication> medications, List<String> conditions) {
	}

	public record Counts(long encounters, long activeDiagnoses, long openTreatmentItems) {
	}

	public record ClinicalSummary(boolean opened, UUID recordId, Instant openedAt, Alerts alerts,
			Integer anamnesisVersion, EncounterSummary openEncounter, Instant lastEncounterAt, Counts counts,
			String recordNumber, String recordNumberSource) {
	}
}
