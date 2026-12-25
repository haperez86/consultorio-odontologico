/** Contrato de API de pacientes, representantes, privacidad y comunicación (S1-S4). */
export interface PageResponse<T> {
  items: T[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
}

export interface DocumentType {
  code: string;
  name: string;
}

export type PatientStatus = 'ACTIVE' | 'INACTIVE';
export type StatusFilter = PatientStatus | 'ALL';
/** Dato que el formulario entrega a la ficha en `info` de la navegación, solo tras la respuesta correcta del servidor. */
export interface PatientSavedInfo {
  patientSaved: 'created' | 'updated';
}
export type Sex = 'FEMENINO' | 'MASCULINO' | 'OTRO';

export const SEX_LABELS: Record<Sex, string> = {
  FEMENINO: 'Femenino',
  MASCULINO: 'Masculino',
  OTRO: 'Otro',
};

export interface PatientSummary {
  id: string;
  firstName: string;
  lastName: string;
  documentType: string;
  documentNumber: string;
  phone: string | null;
  birthDate: string;
  age: number;
  minor: boolean;
  needsRepresentative: boolean;
  status: PatientStatus;
}

export interface PatientResponse extends Omit<PatientSummary, 'phone'> {
  sex: Sex | null;
  phone: string | null;
  secondaryPhone: string | null;
  email: string | null;
  address: string | null;
  city: string | null;
  deactivatedAt: string | null;
  deactivationReason: string | null;
  duplicateJustification: string | null;
  createdAt: string;
  updatedAt: string;
}

export interface PatientRequest {
  documentType: string;
  documentNumber: string;
  firstName: string;
  lastName: string;
  birthDate: string;
  sex?: Sex | null;
  phone?: string | null;
  secondaryPhone?: string | null;
  email?: string | null;
  address?: string | null;
  city?: string | null;
  duplicateJustification?: string | null;
}

export interface PatientQuery {
  q?: string;
  status?: StatusFilter;
  page?: number;
  size?: number;
}

export interface DuplicateQuery {
  documentType: string;
  documentNumber: string;
  firstName: string;
  lastName: string;
  birthDate: string;
}

export interface DuplicateMatch {
  patient: PatientSummary;
  reason: 'DOCUMENT' | 'NAME_BIRTHDATE';
}

export interface DuplicatesResponse {
  matches: DuplicateMatch[];
}

export interface RepresentativeResponse {
  id: string;
  patientId: string;
  fullName: string;
  documentType: string;
  documentNumber: string;
  relationship: string;
  phone: string | null;
  email: string | null;
  address: string | null;
  validFrom: string | null;
  validUntil: string | null;
  active: boolean;
}

export interface RepresentativeRequest {
  fullName: string;
  documentType: string;
  documentNumber: string;
  relationship: string;
  phone?: string | null;
  email?: string | null;
  address?: string | null;
  validFrom?: string | null;
  validUntil?: string | null;
}

export type ConsentDecision = 'ACCEPTED' | 'REJECTED' | 'REVOKED';
export type RecordChannel = 'IN_PERSON' | 'PHONE' | 'EMAIL' | 'WHATSAPP' | 'OTHER';
export type GivenBy = 'PATIENT' | 'REPRESENTATIVE';

export const DECISION_LABELS: Record<ConsentDecision, string> = {
  ACCEPTED: 'Aceptado',
  REJECTED: 'Rechazado',
  REVOKED: 'Revocado',
};
export const RECORD_CHANNEL_LABELS: Record<RecordChannel, string> = {
  IN_PERSON: 'Presencial',
  PHONE: 'Teléfono',
  EMAIL: 'Correo electrónico',
  WHATSAPP: 'WhatsApp',
  OTHER: 'Otro',
};
export const GIVEN_BY_LABELS: Record<GivenBy, string> = {
  PATIENT: 'El paciente',
  REPRESENTATIVE: 'Su representante',
};

export interface PrivacyConsent {
  id: string;
  decision: ConsentDecision;
  policyVersion: string;
  channel: RecordChannel;
  givenBy: GivenBy;
  representativeId: string | null;
  grantedAt: string;
  evidenceNote: string | null;
  recordedAt: string;
  recordedByName: string;
}

export interface PrivacyConsentsResponse {
  history: PrivacyConsent[];
  current: PrivacyConsent | null;
}

export interface PrivacyConsentRequest {
  decision: ConsentDecision;
  policyVersion: string;
  channel: RecordChannel;
  givenBy: GivenBy;
  representativeId?: string | null;
  grantedAt?: string | null;
  evidenceNote?: string | null;
}

export type CommChannel = 'WHATSAPP' | 'PHONE' | 'EMAIL';
export type PrefStatus = 'OPT_IN' | 'OPT_OUT';

export const COMM_CHANNEL_LABELS: Record<CommChannel, string> = {
  WHATSAPP: 'WhatsApp',
  PHONE: 'Teléfono',
  EMAIL: 'Correo electrónico',
};
export const PREF_STATUS_LABELS: Record<PrefStatus, string> = {
  OPT_IN: 'Acepta recibir mensajes',
  OPT_OUT: 'No desea recibir mensajes',
};

export interface CommunicationPreference {
  id: string;
  channel: CommChannel;
  status: PrefStatus;
  source: RecordChannel;
  note: string | null;
  recordedAt: string;
  recordedByName: string;
}

export interface CommunicationPreferencesResponse {
  current: Record<CommChannel, CommunicationPreference | null>;
  history: CommunicationPreference[];
}

export interface CommunicationPreferenceRequest {
  channel: CommChannel;
  status: PrefStatus;
  source: RecordChannel;
  note?: string | null;
}
