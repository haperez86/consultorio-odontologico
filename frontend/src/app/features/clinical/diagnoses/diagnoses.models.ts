import { ClinicalAuthor } from '../odontogram/odontogram.models';

export type DiagnosisStatus = 'ACTIVE' | 'RESOLVED';
export type DiagnosisFilter = DiagnosisStatus | 'ALL';

export interface DiagnosisEntry {
  id: string;
  toothCode: number | null;
  description: string;
  status: DiagnosisStatus;
  encounterId: string;
  supersedesId: string | null;
  createdAt: string;
  author: ClinicalAuthor;
}

export interface DiagnosisCreateRequest {
  encounterId: string;
  description: string;
  toothCode?: number;
}

export interface DiagnosisReviseRequest {
  encounterId: string;
  description?: string;
  status?: DiagnosisStatus;
}

export const DIAGNOSIS_STATUS_LABELS: Record<DiagnosisStatus, string> = { ACTIVE: 'Activo', RESOLVED: 'Resuelto' };

export const DIAGNOSIS_FILTERS: { value: DiagnosisFilter; label: string }[] = [
  { value: 'ACTIVE', label: 'Activos' },
  { value: 'RESOLVED', label: 'Resueltos' },
  { value: 'ALL', label: 'Todos' },
];
