import { BadgeTone } from '../../../shared/ui/status-badge.component';
import { DocClass, FieldType } from '../document.models';

/** Estados de una versión de plantilla (backend: TemplateService). */
export const VERSION_STATUS_LABEL: Record<string, string> = {
  DRAFT: 'Borrador',
  IN_REVIEW: 'En revisión',
  CURRENT: 'Vigente',
  INACTIVE: 'Inactiva',
};

export function versionStatusTone(status: string | null): BadgeTone {
  switch (status) {
    case 'CURRENT':
      return 'ok';
    case 'IN_REVIEW':
      return 'warn';
    default:
      return 'muted';
  }
}

export function versionStatusLabel(status: string | null): string {
  return status ? (VERSION_STATUS_LABEL[status] ?? status) : 'Sin versiones';
}

export const FIELD_TYPE_LABEL: Record<FieldType, string> = {
  TEXT: 'Texto',
  DATE: 'Fecha',
  SINGLE_CHOICE: 'Opción única',
  MULTI_CHOICE: 'Opción múltiple',
  YES_NO: 'Sí / No',
  DECISION: 'Decisión (autoriza / no autoriza)',
};

export const FIELD_SOURCE_LABEL: Record<string, string> = {
  PATIENT: 'Paciente',
  PROFESSIONAL: 'Profesional',
  CLINICAL_RECORD: 'Historia clínica',
  MANUAL: 'Manual',
};

export const DOC_CLASSES = Object.keys({
  HISTORY_FORM: 0,
  PROCEDURE_CONSENT: 0,
  COMPLEMENTARY_AUTH: 0,
  SPECIAL_PROFILE: 0,
  OTHER: 0,
}) as DocClass[];

/** Primeros 12 caracteres de una huella; el valor completo va en `title`. */
export function shortHash(hash: string | null | undefined): string {
  return hash ? hash.slice(0, 12) : '—';
}
