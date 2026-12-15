/** Types for the orthodontic clinical data (V20). The classification and scope lists come from the API `config`. */

export type FieldKey =
  | 'orthodontic_diagnosis'
  | 'skeletal_class'
  | 'molar_class'
  | 'involved_teeth'
  | 'estimated_treatment_time';

export type FieldStatus = 'EMPTY' | 'ENTERED' | 'CONFIRMED';
export type ValueKind = 'VALUE' | 'NOT_APPLICABLE' | 'SCOPE_GENERALIZED';
export type ValueSource = 'CLINICAL_HISTORY' | 'EXAM' | 'TREATMENT_PLAN' | 'DENTIST_ENTRY';
export type ValueAction = 'TYPED' | 'SUGGESTION_COPIED' | 'SUGGESTION_EDITED';

export interface Confirmation {
  confirmedByName: string;
  confirmedAt: string;
}

export interface Version {
  id: string;
  versionNo: number;
  valueKind: ValueKind;
  valueText: string | null;
  teeth: number[] | null;
  scopeCode: string | null;
  justification: string | null;
  printedJustification: string | null;
  source: ValueSource;
  action: ValueAction;
  enteredByName: string;
  enteredAt: string;
  confirmation: Confirmation | null;
}

export interface Suggestion {
  source: ValueSource;
  originLabel: string;
  valueText: string | null;
  teeth: number[] | null;
  refId: string | null;
}

export interface FieldState {
  fieldKey: FieldKey;
  label: string;
  required: boolean;
  allowsNotApplicable: boolean;
  allowsScope: boolean;
  status: FieldStatus;
  current: Version | null;
  suggestions: Suggestion[];
  references: string[];
}

export interface OrthodonticsConfig {
  /** null = free text (the clinic has not defined a list yet). */
  classOptions: string[] | null;
  /** Empty = «generalized scope» is not offered until the clinic defines it. */
  scopeOptions: string[];
  minJustificationChars: number;
  minPrintedChars: number;
  printedMaxChars: number;
}

export interface OrthodonticsView {
  recordId: string;
  canWrite: boolean;
  canConfirm: boolean;
  config: OrthodonticsConfig;
  fields: FieldState[];
  confirmedCount: number;
  pendingKeys: string[];
}

export interface FieldWriteRequest {
  expectedVersionNo: number;
  valueKind: ValueKind;
  valueText: string | null;
  teeth: number[] | null;
  scopeCode: string | null;
  justification: string | null;
  printedJustification: string | null;
  action: ValueAction;
  sourceRefId?: string | null;
}

export const SOURCE_LABELS: Record<ValueSource, string> = {
  CLINICAL_HISTORY: 'Historia clínica',
  EXAM: 'Examen',
  TREATMENT_PLAN: 'Plan de tratamiento',
  DENTIST_ENTRY: 'Ingresado por el odontólogo',
};

export const ACTION_LABELS: Record<ValueAction, string> = {
  TYPED: 'Escrito por el odontólogo',
  SUGGESTION_COPIED: 'Sugerencia usada tal cual',
  SUGGESTION_EDITED: 'Sugerencia editada',
};

/** Text shown for a version, exactly as stored (the screen never rewrites clinical text). */
export function versionText(v: Pick<Version, 'valueKind' | 'valueText' | 'teeth' | 'scopeCode'>): string {
  if (v.valueKind === 'NOT_APPLICABLE') {
    return 'No aplica';
  }
  if (v.valueKind === 'SCOPE_GENERALIZED') {
    return v.scopeCode ?? '';
  }
  if (v.teeth && v.teeth.length > 0) {
    return v.teeth.join(', ');
  }
  return v.valueText ?? '';
}
