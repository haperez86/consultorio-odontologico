import { BadgeTone } from '../../../shared/ui/status-badge.component';
import { ApprovalState, DocumentStatus } from '../document.models';

/** Tono de la insignia según el estado del documento (siempre acompañado de texto e icono). */
export function statusTone(status: DocumentStatus | string): BadgeTone {
  switch (status) {
    case 'FIRMADO':
      return 'ok';
    case 'PENDIENTE_FIRMA':
    case 'ENVIADO':
    case 'VISTO':
    case 'PARCIALMENTE_FIRMADO':
      return 'warn';
    case 'RECHAZADO':
    case 'ANULADO':
      return 'danger';
    default:
      return 'muted';
  }
}

/** Estados en los que el documento todavía espera firmas. */
export const OPEN_STATUSES: readonly string[] = ['PENDIENTE_FIRMA', 'ENVIADO', 'VISTO', 'PARCIALMENTE_FIRMADO'];

export const EVENT_LABEL: Record<string, string> = {
  CREATED: 'Borrador creado',
  ISSUED: 'Documento emitido',
  SENT: 'Enlace de firma enviado (simulado)',
  VIEWED: 'Documento visto',
  ACCEPTED: 'Declaraciones aceptadas',
  SIGNED: 'Firma registrada',
  REJECTED: 'Rechazado',
  EXPIRED: 'Expirado',
  ANNULLED: 'Anulado',
  SUPERSEDED: 'Superado',
  DOWNLOADED: 'PDF descargado',
  VERIFIED: 'Integridad verificada',
  LINK_REJECTED: 'Intento de enlace rechazado',
};

export const APPROVAL_LABEL: Record<ApprovalState, string> = {
  NOT_REQUIRED: 'Sin aprobación previa (documento anterior)',
  PENDING_REVIEW: 'Pendiente de revisión',
  REQUIRES_CORRECTION: 'Requiere corrección',
  APPROVED: 'Aprobado para firma',
  INVALIDATED: 'Aprobación invalidada',
};

export function approvalTone(state: ApprovalState): BadgeTone {
  switch (state) {
    case 'APPROVED':
      return 'ok';
    case 'PENDING_REVIEW':
      return 'warn';
    case 'REQUIRES_CORRECTION':
    case 'INVALIDATED':
      return 'danger';
    default:
      return 'muted';
  }
}

export const TRAIL_LABEL: Record<string, string> = {
  DOCUMENT_REVIEW_REQUESTED: 'Revisión solicitada',
  DOCUMENT_APPROVED: 'Aprobado para firma',
  DOCUMENT_CORRECTION_REQUESTED: 'Devuelto para corrección',
  DOCUMENT_APPROVAL_INVALIDATED: 'Aprobación invalidada',
};

/** Etiqueta del estado de un participante en listados (misma redacción que el detalle del documento). */
export function participantStatusLabel(status: string): string {
  return status === 'SIGNED' ? 'Firmó' : status === 'REJECTED' ? 'No firmó' : 'Pendiente';
}

export const CLASSIFICATION_LABEL: Record<string, string> = {
  TREATMENT_ITEM: 'De un procedimiento',
  HISTORY: 'De la historia clínica',
  UNLINKED: 'Sin asociación',
};

export const LINK_SCOPE_LABEL: Record<string, string> = {
  PATIENT: 'General del paciente',
  HISTORY: 'De la historia clínica',
  TREATMENT_ITEM: 'De un procedimiento',
};
