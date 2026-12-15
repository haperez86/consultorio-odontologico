import { ClinicalSummary, EncounterDetail, EncounterSummary } from '../clinical-record.models';

/** Synthetic fixtures for clinical specs (no real data). */
export const PATIENT = {
  id: 'p1', documentType: 'CC', documentNumber: '0000001', firstName: 'Paciente', lastName: 'Prueba',
  birthDate: '1990-01-01', age: 36, minor: false, needsRepresentative: false, sex: 'OTRO',
  phone: '3000000000', secondaryPhone: null, email: null, address: null, city: null, status: 'ACTIVE',
  deactivatedAt: null, deactivationReason: null, duplicateJustification: null,
  createdAt: '2026-01-01T00:00:00Z', updatedAt: '2026-01-01T00:00:00Z',
};

export const AUTHOR = { id: 1, displayName: 'Usuario de Prueba' };

export const OPEN_ENCOUNTER: EncounterSummary = {
  id: 'e1', status: 'OPEN', startedAt: '2026-12-11T15:00:00Z', professional: AUTHOR,
  reason: 'Dolor en molar', closedAt: null, appointmentId: null,
};

export function summary(overrides: Partial<ClinicalSummary> = {}): ClinicalSummary {
  return {
    opened: true, recordId: 'r1', openedAt: '2026-12-01T10:00:00Z',
    alerts: {
      allergies: [{ id: 'a1', substance: 'Penicilina', reaction: null, notes: null, createdAt: '2026-12-01T10:00:00Z', author: AUTHOR, endedAt: null, endReason: null }],
      medications: [{ id: 'm1', name: 'Warfarina', dose: null, notes: null, createdAt: '2026-12-01T10:00:00Z', author: AUTHOR, endedAt: null, endReason: null }],
      conditions: ['Hipertensión'],
    },
    anamnesisVersion: 2, openEncounter: null, lastEncounterAt: null,
    counts: { encounters: 0, activeDiagnoses: 0, openTreatmentItems: 0 },
    recordNumber: 'HC-000001', recordNumberSource: 'SEQUENCE',
    ...overrides,
  };
}

export function encounterDetail(overrides: Partial<EncounterDetail> = {}): EncounterDetail {
  return {
    id: 'e1', status: 'OPEN', startedAt: '2026-12-11T15:00:00Z', professional: AUTHOR, reason: 'Dolor en molar',
    proceduresSummary: null, findings: null, indications: null, followUpPlan: null, version: 3,
    closedAt: null, closedBy: null, appointmentId: null, exam: null, procedures: [], diagnoses: [],
    toothFindings: [], addenda: [], ...overrides,
  };
}
