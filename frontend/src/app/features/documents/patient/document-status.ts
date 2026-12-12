import { BadgeTone } from '../../../shared/ui/status-badge.component';
import { DocumentStatus } from '../document.models';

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
