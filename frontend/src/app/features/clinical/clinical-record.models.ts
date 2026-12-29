/** Types of the clinical record core API (T1) and the plan types consumed to link procedures. */

export interface Author {
  id: number | string;
  displayName: string;
}

export interface PageResponse<T> {
  items: T[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
}

export interface Allergy {
  id: string;
  substance: string;
  reaction: string | null;
  notes: string | null;
  createdAt: string;
  author: Author;
  endedAt: string | null;
  endReason: string | null;
}

export interface Medication {
  id: string;
  name: string;
  dose: string | null;
  notes: string | null;
  createdAt: string;
  author: Author;
  endedAt: string | null;
  endReason: string | null;
}

export interface EncounterSummary {
  id: string;
  status: 'OPEN' | 'CLOSED';
  startedAt: string;
  professional: Author;
  reason: string;
  closedAt: string | null;
  appointmentId: string | null;
}

export interface ClinicalSummary {
  opened: true;
  recordId: string;
  openedAt: string;
  alerts: { allergies: Allergy[]; medications: Medication[]; conditions: string[] };
  anamnesisVersion: number | null;
  openEncounter: EncounterSummary | null;
  lastEncounterAt: string | null;
  counts: { encounters: number; activeDiagnoses: number; openTreatmentItems: number };
  /** Permanent number of the record; null while no one has assigned it (existing records are never numbered automatically). */
  recordNumber: string | null;
  recordNumberSource: 'SEQUENCE' | 'PHYSICAL' | null;
}

export type ClinicalSummaryResponse = ClinicalSummary | { opened: false };

export interface AnamnesisFields {
  chiefComplaint: string | null;
  currentIllness: string | null;
  medicalHistory: string | null;
  surgicalHistory: string | null;
  familyHistory: string | null;
  dentalHistory: string | null;
  habits: string | null;
  occupation: string | null;
  conditions: string[] | null;
  pregnancyWeeks: number | null;
}

export interface Anamnesis extends AnamnesisFields {
  id: string;
  version: number;
  createdAt: string;
  author: Author;
}

export interface AnamnesisResponse {
  current: Anamnesis | null;
  history: Anamnesis[];
}

export type AnamnesisRequest = { [K in keyof AnamnesisFields]?: AnamnesisFields[K] | undefined } & {
  encounterId?: string;
};

export type EntryKind = 'allergies' | 'medications';

export interface AllergyRequest {
  substance: string;
  reaction?: string;
  notes?: string;
}

export interface MedicationRequest {
  name: string;
  dose?: string;
  notes?: string;
}

export interface Exam {
  extraoral: string | null;
  intraoral: string | null;
  tmj: string | null;
  softTissue: string | null;
  periodontium: string | null;
  observations: string | null;
}

export type ExamRequest = { [K in keyof Exam]?: string };

export interface Procedure {
  id: string;
  description: string;
  toothCode: string | null;
  surface: string | null;
  notes: string | null;
  treatmentItemId: string | null;
  treatmentItemLabel?: string | null;
  anatomicalArea?: string | null;
  createdAt: string;
  author: Author;
}

export interface ProcedureRequest {
  anatomicalArea?: string;
  description: string;
  toothCode?: string;
  surface?: string;
  notes?: string;
  treatmentItemId?: string;
  completesItem?: boolean;
}

export interface DiagnosisEntry {
  id: string;
  toothCode: string | null;
  description: string;
  status: 'ACTIVE' | 'RESOLVED';
  encounterId: string;
  createdAt: string;
  author: Author;
}

export interface ToothFindingEntry {
  id: string;
  toothCode: string;
  surface: string | null;
  conditionCode: string;
  conditionName: string;
  notes: string | null;
  encounterId: string;
  createdAt: string;
  author: Author;
}

export type AddendumTarget = 'ENCOUNTER' | 'ANAMNESIS' | 'DIAGNOSIS' | 'TREATMENT_PLAN';

export interface Addendum {
  id: string;
  targetType: AddendumTarget;
  targetId: string;
  reason: string;
  content: string;
  createdAt: string;
  author: Author;
}

export interface AddendumRequest {
  targetType: AddendumTarget;
  targetId: string;
  reason: string;
  content: string;
}

export interface EncounterDetail {
  id: string;
  status: 'OPEN' | 'CLOSED';
  startedAt: string;
  professional: Author;
  reason: string;
  proceduresSummary: string | null;
  findings: string | null;
  indications: string | null;
  followUpPlan: string | null;
  assessment?: string | null;
  prognosis?: string | null;
  supplies?: string | null;
  incidents?: string | null;
  patientResponse?: string | null;
  version: number;
  closedAt: string | null;
  closedBy: Author | null;
  appointmentId: string | null;
  exam: Exam | null;
  procedures: Procedure[];
  diagnoses: DiagnosisEntry[];
  toothFindings: ToothFindingEntry[];
  addenda: Addendum[];
}

export interface EncounterUpdateRequest {
  reason: string;
  proceduresSummary?: string;
  findings?: string;
  indications?: string;
  assessment?: string;
  prognosis?: string;
  supplies?: string;
  incidents?: string;
  patientResponse?: string;
  followUpPlan?: string;
  version: number;
}

export type TimelineType =
  | 'ENCOUNTER'
  | 'ANAMNESIS'
  | 'DIAGNOSIS'
  | 'FINDING'
  | 'PLAN'
  | 'PLAN_EVENT'
  | 'ADDENDUM'
  | 'ALLERGY'
  | 'MEDICATION';

export interface TimelineItem {
  type: TimelineType;
  at: string;
  author: Author | null;
  title: string;
  refType: string | null;
  refId: string | null;
  encounterId: string | null;
}

export const TIMELINE_TYPE_LABELS: Record<TimelineType, string> = {
  ENCOUNTER: 'Atenciones',
  ANAMNESIS: 'Anamnesis',
  DIAGNOSIS: 'Diagnósticos',
  FINDING: 'Hallazgos',
  PLAN: 'Planes',
  PLAN_EVENT: 'Avance del plan',
  ADDENDUM: 'Adendas',
  ALLERGY: 'Alergias',
  MEDICATION: 'Medicamentos',
};

/** Minimal plan shapes consumed to link a procedure with a treatment plan item. */
export interface PlanSummaryRef {
  id: string;
  title: string;
  status: string;
}

export interface PlanItemRef {
  id: string;
  seq: number;
  description: string;
  status: string;
  toothCode?: number | null;
}

export interface PlanDetailRef extends PlanSummaryRef {
  items: PlanItemRef[];
}

/** An open plan item the professional can link a procedure to. */
export interface LinkableItem {
  id: string;
  label: string;
}

export interface AppointmentOption {
  id: string;
  startsAt: string;
  serviceName: string | null;
}
