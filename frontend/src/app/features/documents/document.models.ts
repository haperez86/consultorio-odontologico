/** Tipos del módulo documental. Reflejan las respuestas de /api/document-templates, /api/document-rules y /api/patient-documents. */

export type DocClass =
  | 'HISTORY_FORM'
  | 'PROCEDURE_CONSENT'
  | 'COMPLEMENTARY_AUTH'
  | 'SPECIAL_PROFILE'
  | 'OTHER';

export type SignerRole = 'PATIENT' | 'LEGAL_REPRESENTATIVE' | 'DENTIST' | 'ORTHODONTIST' | 'WITNESS';

export type FieldType = 'TEXT' | 'DATE' | 'SINGLE_CHOICE' | 'MULTI_CHOICE' | 'YES_NO' | 'DECISION';

export interface TemplateCatalogEntry {
  id: string;
  code: string;
  name: string;
  docClass: DocClass;
  active: boolean;
  currentVersionId: string | null;
  currentVersionNo: number | null;
  approvedAt: string | null;
  latestVersionId: string | null;
  latestVersionNo: number | null;
  latestStatus: string | null;
  linkScope?: LinkScope;
  itemRequired?: boolean;
}

export interface VersionSummary {
  id: string;
  versionNo: number;
  status: string;
  originalSha256: string;
  contentSha256: string;
  uploadedAt: string;
  approvedAt: string | null;
  approvedByName: string | null;
  validFrom: string | null;
  validUntil: string | null;
}

export interface TemplateDetail {
  id: string;
  code: string;
  name: string;
  docClass: DocClass;
  active: boolean;
  versions: VersionSummary[];
}

export interface TemplateFieldView {
  key: string;
  label: string;
  type: FieldType;
  required: boolean;
  source: string;
  options: string[] | null;
  anchor: string | null;
  position: number;
}

export interface TemplateSignerView {
  role: SignerRole;
  required: boolean;
  position: number;
}

export interface SuggestedSigner {
  role: SignerRole;
  caption: string;
  places: number;
}

export type FidelityState = 'NONE' | 'PERSISTED' | 'LEGACY';

/** Immutable assets of a template version: reviewed field map + base PDF generated from the DOCX. */
export interface FidelityInfo {
  state: FidelityState;
  fieldmapSha256: string | null;
  basePdfSha256: string | null;
  basePdfSize: number | null;
  originalSha256: string | null;
  converter: string | null;
  attachedAt: string | null;
  attachedByName: string | null;
  frozen: boolean;
  fields: number;
  signatures: number;
  selections: number;
}

export interface FidelityCheck {
  name: string;
  ok: boolean;
  detail: string;
}

export interface FidelityVerification {
  ok: boolean;
  checks: FidelityCheck[];
}

export interface VersionDetail {
  templateId: string;
  templateCode: string;
  templateName: string;
  version: VersionSummary;
  contentIntact: boolean;
  hasSessionControls: boolean;
  fields: TemplateFieldView[];
  signers: TemplateSignerView[];
  suggestedSigners: SuggestedSigner[];
  fidelity: FidelityInfo;
}

export interface FieldInput {
  key: string;
  label: string;
  type: FieldType;
  required: boolean;
  source: string;
  options?: string[] | null;
  anchor?: string | null;
}

export interface SignerInput {
  role: SignerRole;
  required: boolean;
}

// ---- reglas por servicio (RF-057/058) ----------------------------------------------------------------------------

export type RuleLevel = 'REQUIRED' | 'RECOMMENDED' | 'OPTIONAL';
export type RuleCondition = 'ANY' | 'MINOR' | 'SYSTEMIC_CONDITION';

export interface RuleView {
  id: string;
  serviceId: string | null;
  serviceName: string | null;
  templateId: string;
  templateCode: string;
  templateName: string;
  level: RuleLevel;
  condition: RuleCondition;
  active: boolean;
  templateActive: boolean;
  templateHasCurrentVersion: boolean;
}

export interface RuleInput {
  /** null = rule applies to any service (supported by the backend: service_id NULL). */
  serviceId: string | null;
  templateId: string;
  level: RuleLevel;
  condition?: RuleCondition | null;
}

export interface SetReason {
  ruleId: string;
  serviceId: string;
  level: RuleLevel;
  condition: string | null;
}

export interface SetItem {
  templateId: string;
  code: string;
  name: string;
  docClass: DocClass;
  level: RuleLevel;
  currentVersionId: string | null;
  currentVersionNo: number | null;
  issuable: boolean;
  blockedReason: string | null;
  needsConfirmation: boolean;
  reasons: SetReason[];
  /** Configuración del tipo documental (PATIENT, HISTORY o TREATMENT_ITEM); no la edita el usuario. */
  linkScope?: LinkScope;
  /** El tipo exige un procedimiento del plan para emisiones nuevas (el backend lo valida). */
  itemRequired?: boolean;
}

export interface DocumentSet {
  patientId: string;
  serviceIds: string[];
  minor: boolean;
  systemicCondition: string | null;
  items: SetItem[];
}

// ---- documentos del paciente -------------------------------------------------------------------------------------

export type DocumentStatus =
  | 'BORRADOR'
  | 'PENDIENTE_FIRMA'
  | 'ENVIADO'
  | 'VISTO'
  | 'PARCIALMENTE_FIRMADO'
  | 'FIRMADO'
  | 'RECHAZADO'
  | 'EXPIRADO'
  | 'ANULADO'
  | 'SUPERADO';

export type ParticipantStatus = 'PENDING' | 'SIGNED' | 'REJECTED';

export type LinkScope = 'PATIENT' | 'HISTORY' | 'TREATMENT_ITEM';
/** Dónde cuelga realmente el documento; UNLINKED = histórico sin asociación. */
export type LinkClassification = 'TREATMENT_ITEM' | 'HISTORY' | 'UNLINKED';

export interface ParticipantSummary {
  role: string;
  fullName: string;
  required: boolean;
  status: ParticipantStatus;
  decidedAt: string | null;
}

export interface DocumentSummary {
  id: string;
  status: DocumentStatus;
  templateCode: string;
  templateName: string;
  versionNo: number;
  createdAt: string;
  issuedAt: string | null;
  completedAt: string | null;
  documentSetId: string | null;
  recordId?: string | null;
  encounterId?: string | null;
  treatmentItemId?: string | null;
  linkScope?: LinkScope;
  classification?: LinkClassification;
  unsignedPdfSha256?: string | null;
  finalPdfSha256?: string | null;
  annulledAt?: string | null;
  participants?: ParticipantSummary[];
}

export type RepresentationState = 'VIGENTE' | 'NO_VIGENTE_AUN' | 'VENCIDA' | 'INACTIVA';

/** Validity of a legal representative's representation (only for the LEGAL_REPRESENTATIVE role). */
export interface RepresentationView {
  state: RepresentationState;
  valid: boolean;
  validFrom: string;
  validUntil: string | null;
  openEnded: boolean;
  evaluatedOn: string;
  /** True once signed: the evidence stored at signing time instead of a live evaluation. */
  atSigning: boolean;
  message: string;
}

export interface ParticipantView {
  id: string;
  role: SignerRole;
  fullName: string;
  documentType: string | null;
  documentNumber: string | null;
  relationship: string | null;
  required: boolean;
  position: number;
  status: ParticipantStatus;
  decidedAt: string | null;
  userId: string | null;
  representation: RepresentationView | null;
}

export interface DocumentEvent {
  type: string;
  participantId: string | null;
  occurredAt: string;
}

export interface DecisionView {
  id: string;
  participantId: string;
  key: string;
  decision: 'AUTHORIZE' | 'DENY';
  decidedAt: string;
  replacesId: string | null;
  inForce: boolean;
}

export interface SessionEntryView {
  id: string;
  sessionDate: string;
  procedure: string;
  toothCode: number | null;
  wireText: string | null;
  correctsId: string | null;
  hasSignature: boolean;
}

export interface DocumentFieldView {
  key: string;
  label: string;
  type: FieldType;
  required: boolean;
  source: string;
  options: string[] | null;
}

export interface SelectionOptionView {
  code: string;
  label: string;
  exclusive: boolean;
  otherText: boolean;
}

export interface SelectionView {
  key: string;
  label: string;
  required: boolean;
  multiple: boolean;
  options: SelectionOptionView[];
  /** Codes already confirmed by the dentist. */
  confirmed: string[];
  otherText: string | null;
  /** Suggestion only (e.g. arch deduced from the plan's tooth); never confirmed. */
  suggested: string[];
  suggestionSource: string | null;
}

export interface SelectionConfirm {
  key: string;
  codes: string[];
  other: string | null;
}

export interface PatientDocument {
  id: string;
  patientId: string;
  status: DocumentStatus;
  templateId: string;
  templateCode: string;
  templateName: string;
  versionNo: number;
  documentSetId: string | null;
  encounterId: string | null;
  treatmentItemId: string | null;
  createdAt: string;
  issuedAt: string | null;
  unsignedPdfSha256: string | null;
  finalPdfSha256: string | null;
  filledCopySha256?: string | null;
  completedAt: string | null;
  annulledAt: string | null;
  annulReason: string | null;
  fieldValues: Record<string, unknown>;
  participants: ParticipantView[];
  events: DocumentEvent[];
  decisions: DecisionView[];
  sessionEntries: SessionEntryView[];
  fields: DocumentFieldView[];
  /** Clinical selections of the format; empty (or absent) when the format has none. */
  selections?: SelectionView[];
}

export interface ParticipantInput {
  role: SignerRole;
  fullName?: string | null;
  documentType?: string | null;
  documentNumber?: string | null;
  representativeId?: string | null;
  userId?: string | null;
}

export interface CreateDocumentRequest {
  patientId: string;
  templateId: string;
  encounterId?: string | null;
  treatmentItemId?: string | null;
  documentSetId?: string | null;
  serviceIds?: string[] | null;
  participants: ParticipantInput[];
  fieldValues?: Record<string, unknown> | null;
}

export interface DecisionInput {
  key: string;
  decision: 'AUTHORIZE' | 'DENY';
}

/** Cuerpo de la firma. El texto exacto de las declaraciones es una decisión pendiente del consultorio: aquí solo viajan sus códigos. */
export interface SignRequest {
  identityChecked?: boolean;
  readComplete: boolean;
  acceptedStatements: string[];
  strokePng?: string | null;
  decisions: DecisionInput[];
}

export interface SignResult {
  documentStatus: DocumentStatus;
  participantStatus: ParticipantStatus;
}

export interface LinkIssued {
  linkId: string;
  participantId: string;
  expiresAt: string;
  delivery: 'SIMULATED' | string;
  /** Solo se devuelve mientras el envío es simulado (F4 enviará el enlace por el canal real). */
  token: string | null;
  otp: string | null;
}

export interface SessionInput {
  sessionDate: string;
  procedureText: string;
  toothCode?: number | null;
  wireText?: string | null;
  encounterId?: string | null;
  strokePng?: string | null;
  correctsId?: string | null;
  correctionReason?: string | null;
}

export interface FileCheck {
  kind: string;
  documentSha256: string | null;
  registrySha256: string | null;
  actualStatus: string;
  valid: boolean;
}

export interface EvidenceCheck {
  participantId: string;
  role: string;
  method: string;
  signedAt: string;
  documentSha256: string;
  pointsAtIssuedPdf: boolean;
}

export interface Verification {
  documentId: string;
  status: DocumentStatus;
  templateVersionId: string;
  versionNo: number;
  templateOriginalSha256: string;
  templateContentSha256: string;
  issuedPdf: FileCheck | null;
  finalPdf: FileCheck | null;
  filledCopy?: FileCheck | null;
  evidence: EvidenceCheck[];
  valid: boolean;
  problems: string[];
  checkedAt: string;
}

// ---- firma remota pública ----------------------------------------------------------------------------------------

export interface PublicLinkInfo {
  role: SignerRole;
  templateName: string;
  expiresAt: string;
  attemptsLeft: number;
  /** Preguntas de autorización que este firmante debe responder de forma explícita. */
  decisions: { key: string; label: string }[];
}

/** Textos en español de estados y roles: una sola fuente para toda la interfaz documental. */
export const STATUS_LABEL: Record<string, string> = {
  BORRADOR: 'Borrador',
  PENDIENTE_FIRMA: 'Pendiente de firma',
  ENVIADO: 'Enviado',
  VISTO: 'Visto',
  PARCIALMENTE_FIRMADO: 'Parcialmente firmado',
  FIRMADO: 'Firmado',
  RECHAZADO: 'Rechazado',
  EXPIRADO: 'Expirado',
  ANULADO: 'Anulado',
  SUPERADO: 'Superado',
};

export const ROLE_LABEL: Record<string, string> = {
  PATIENT: 'Paciente',
  LEGAL_REPRESENTATIVE: 'Representante legal',
  DENTIST: 'Odontólogo',
  ORTHODONTIST: 'Ortodoncista',
  WITNESS: 'Testigo',
};

export const CLASS_LABEL: Record<string, string> = {
  HISTORY_FORM: 'Formulario de historia',
  PROCEDURE_CONSENT: 'Consentimiento de procedimiento',
  COMPLEMENTARY_AUTH: 'Autorización complementaria',
  SPECIAL_PROFILE: 'Perfil especial',
  OTHER: 'Otro',
};

export interface ProfessionalStatus {
  status: 'VERIFIED' | 'NOT_LINKED' | 'PROFILE_INCOMPLETE' | 'INACTIVE' | 'LINK_MODEL_UNAVAILABLE';
  verified: boolean;
  message: string;
}

// ---- V22: aprobación profesional previa a la firma -----------------------------------------------------------------

export type ApprovalState = 'NOT_REQUIRED' | 'PENDING_REVIEW' | 'REQUIRES_CORRECTION' | 'APPROVED' | 'INVALIDATED';

export type TrailType =
  | 'DOCUMENT_REVIEW_REQUESTED'
  | 'DOCUMENT_APPROVED'
  | 'DOCUMENT_CORRECTION_REQUESTED'
  | 'DOCUMENT_APPROVAL_INVALIDATED';

export interface ApprovalChecklistItem {
  key: string;
  label: string;
}

export interface AutomaticCheck {
  code: string;
  label: string;
  passed: boolean;
  detail: string;
}

export interface TrailEntry {
  id: number;
  type: TrailType;
  outcome: 'SUCCESS' | 'FAILURE';
  occurredAt: string;
  actorUserId: string | null;
  actorName: string | null;
  reason: string | null;
  checklist: Record<string, boolean>;
  evidence: Record<string, string | number | string[]>;
}

export interface ApprovalView {
  state: ApprovalState;
  required: boolean;
  message: string;
  canDecide: boolean;
  blockers: string[];
  checklist: ApprovalChecklistItem[];
  automaticChecks: AutomaticCheck[];
  current: TrailEntry | null;
  integrityOk: boolean;
  changed: string[];
  clinicTimeZone: string;
  signingEnabled: boolean;
}

// ---- V20: datos clínicos de ortodoncia incorporados al documento -------------------------------------------------------

export type ClinicalMissingReason = 'EMPTY' | 'ENTERED' | 'INVALID';

export interface ClinicalValueMissing {
  fieldKey: string;
  label: string;
  reason: ClinicalMissingReason;
}

export interface ClinicalValueItem {
  fieldKey: string;
  label: string;
  versionNo: number;
  valueKind: 'VALUE' | 'NOT_APPLICABLE' | 'SCOPE_GENERALIZED';
  displayText: string;
  confirmedByName: string;
  confirmedAt: string;
}

export interface ClinicalSnapshotEntry extends ClinicalValueItem {
  printedJustification: string | null;
}

export interface ClinicalSnapshot {
  frozenAt: string;
  snapshotSha256: string;
  entries: ClinicalSnapshotEntry[];
}

/** `applies` is false for documents whose template version does not declare the orthodontic data: nothing is shown then. */
export interface ClinicalValuesView {
  applies: boolean;
  ready: boolean;
  missing: ClinicalValueMissing[];
  values: ClinicalValueItem[];
  snapshot: ClinicalSnapshot | null;
}

export const CLINICAL_MISSING_LABEL: Record<ClinicalMissingReason, string> = {
  EMPTY: 'Sin dato',
  ENTERED: 'Sin confirmar',
  INVALID: 'Dato no válido',
};

// ---- Revisión del importador (vista derivada del original; nada se persiste) ---------------------------------------

export interface ImportFieldReview { key: string; label: string; type: string; recognized: boolean }
export interface ImportSignerSuggestion {
  role: SignerRole; label: string; optionalMention: boolean; source: string; confident: boolean; alternative: SignerRole | null;
}
export interface ImportSelection { key: string; label: string; kind: string; options: string[] }
export interface ImportDate { label: string; format: string; fieldKey: string | null }
export interface ImportSignatureBox { caption: string; role: SignerRole; widthPt: number | null; freeHeightPt: number | null; status: string; reason: string }
export interface ImportNote { code: string; text: string }
export interface PdfSignatureAssessment {
  spec: { key?: string; role?: string } | null; status: string; widthPt: number | null; heightPt: number | null; reason: string; occupiedBy: string[];
}
export interface ImportReviewView {
  review: {
    fields: ImportFieldReview[]; signers: ImportSignerSuggestion[]; selections: ImportSelection[]; dates: ImportDate[];
    signatureBoxes: ImportSignatureBox[]; notes: ImportNote[];
  };
  pdfSignatures: PdfSignatureAssessment[];
  pdfMeasured: boolean;
}
