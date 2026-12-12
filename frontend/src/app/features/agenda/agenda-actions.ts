import { AppointmentStatus } from './agenda.models';

/**
 * Acciones que la UI ofrece para una cita. Es solo ayuda de UX: el backend valida
 * transiciones y permisos (v1.0 §8.1) y responde 409/403 si no corresponde.
 */
export type AppointmentAction =
  | 'request-confirmation' // PROGRAMADA -> PENDIENTE_CONFIRMACION
  | 'confirm' // PENDIENTE_CONFIRMACION -> CONFIRMADA
  | 'check-in' // CONFIRMADA -> EN_RECEPCION
  | 'start' // EN_RECEPCION -> EN_ATENCION (appointment:attend)
  | 'complete' // EN_ATENCION -> COMPLETADA (appointment:attend)
  | 'no-show' // CONFIRMADA -> NO_ASISTIO
  | 'reschedule'
  | 'cancel'
  | 'simulate-reminder';

export interface ActionPermissions {
  write: boolean;
  attend: boolean;
}

const BY_STATUS: Record<AppointmentStatus, AppointmentAction[]> = {
  PROGRAMADA: ['request-confirmation', 'simulate-reminder', 'cancel'],
  PENDIENTE_CONFIRMACION: ['confirm', 'simulate-reminder', 'reschedule', 'cancel'],
  CONFIRMADA: ['check-in', 'reschedule', 'no-show', 'cancel'],
  EN_RECEPCION: ['start', 'cancel'],
  EN_ATENCION: ['complete'],
  COMPLETADA: [],
  CANCELADA: [],
  REPROGRAMADA: [],
  NO_ASISTIO: [],
};

const NEEDS_ATTEND: ReadonlySet<AppointmentAction> = new Set(['start', 'complete']);

export function allowedActions(status: AppointmentStatus, perms: ActionPermissions): AppointmentAction[] {
  return (BY_STATUS[status] ?? []).filter((a) => (NEEDS_ATTEND.has(a) ? perms.attend : perms.write));
}

/** Estado destino de las acciones que son una transición simple (sin motivo obligatorio salvo cancelar). */
export const TRANSITION_TARGET: Partial<Record<AppointmentAction, AppointmentStatus>> = {
  'request-confirmation': 'PENDIENTE_CONFIRMACION',
  confirm: 'CONFIRMADA',
  'check-in': 'EN_RECEPCION',
  start: 'EN_ATENCION',
  complete: 'COMPLETADA',
  'no-show': 'NO_ASISTIO',
  cancel: 'CANCELADA',
};

export const ACTION_LABELS: Record<AppointmentAction, string> = {
  'request-confirmation': 'Marcar pendiente de confirmación',
  confirm: 'Confirmar cita',
  'check-in': 'Registrar llegada',
  start: 'Iniciar atención',
  complete: 'Completar atención',
  'no-show': 'Marcar no asistió',
  reschedule: 'Reprogramar',
  cancel: 'Cancelar cita',
  'simulate-reminder': 'Simular recordatorio',
};
