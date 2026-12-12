import { BadgeTone } from '../../shared/ui/status-badge.component';

/** Contrato de API de agenda (S6-S8). Instantes en UTC (ISO-8601); la UI los presenta en la zona del consultorio. */
export type AppointmentStatus =
  | 'PROGRAMADA'
  | 'PENDIENTE_CONFIRMACION'
  | 'CONFIRMADA'
  | 'EN_RECEPCION'
  | 'EN_ATENCION'
  | 'COMPLETADA'
  | 'CANCELADA'
  | 'REPROGRAMADA'
  | 'NO_ASISTIO';

export type ReminderStatus = 'SCHEDULED' | 'SENT_SIMULATED' | 'BLOCKED' | 'CANCELLED';

export interface ReminderResponse {
  id: string;
  status: ReminderStatus;
  blockedReason: string | null;
  scheduledFor: string | null;
  simulatedAt: string | null;
  messagePreview: string | null;
}

export interface AppointmentResponse {
  id: string;
  patient: { id: string; firstName: string; lastName: string };
  service: { id: string; name: string } | null;
  reason: string | null;
  startsAt: string;
  endsAt: string;
  durationMinutes: number;
  status: AppointmentStatus;
  adminNotes: string | null;
  checkedInAt: string | null;
  startedAt: string | null;
  completedAt: string | null;
  cancelledAt: string | null;
  cancellationReason: string | null;
  rescheduledFromId: string | null;
  rescheduledToId: string | null;
  reminder: ReminderResponse | null;
  createdAt: string;
  updatedAt: string;
}

export interface AppointmentEvent {
  id: string;
  eventType: string;
  fromStatus: AppointmentStatus | null;
  toStatus: AppointmentStatus | null;
  fromStartsAt: string | null;
  fromEndsAt: string | null;
  toStartsAt: string | null;
  toEndsAt: string | null;
  reason: string | null;
  actorName: string | null;
  occurredAt: string;
}

export interface AppointmentDetail extends AppointmentResponse {
  events: AppointmentEvent[];
}

export interface AppointmentQuery {
  from: string;
  to: string;
  status?: AppointmentStatus;
  patientId?: string;
}

export interface AppointmentRequest {
  patientId: string;
  serviceId?: string | null;
  reason?: string | null;
  startsAt: string;
  durationMinutes?: number | null;
  adminNotes?: string | null;
}

export interface RescheduleRequest {
  startsAt: string;
  durationMinutes?: number | null;
  reason: string;
}

export interface TransitionRequest {
  to: AppointmentStatus;
  reason?: string;
}

export const STATUS_LABELS: Record<AppointmentStatus, string> = {
  PROGRAMADA: 'Programada',
  PENDIENTE_CONFIRMACION: 'Pendiente de confirmación',
  CONFIRMADA: 'Confirmada',
  EN_RECEPCION: 'En recepción',
  EN_ATENCION: 'En atención',
  COMPLETADA: 'Completada',
  CANCELADA: 'Cancelada',
  REPROGRAMADA: 'Reprogramada',
  NO_ASISTIO: 'No asistió',
};

const STATUS_TONES: Record<AppointmentStatus, BadgeTone> = {
  PROGRAMADA: 'muted',
  PENDIENTE_CONFIRMACION: 'warn',
  CONFIRMADA: 'ok',
  EN_RECEPCION: 'ok',
  EN_ATENCION: 'ok',
  COMPLETADA: 'muted',
  CANCELADA: 'danger',
  REPROGRAMADA: 'muted',
  NO_ASISTIO: 'danger',
};

export function statusLabel(status: string): string {
  return STATUS_LABELS[status as AppointmentStatus] ?? status;
}

export function statusTone(status: string): BadgeTone {
  return STATUS_TONES[status as AppointmentStatus] ?? 'muted';
}

/** Estados que ocupan la franja (el backend decide los cruces; aquí solo se pinta). */
const OCCUPYING: ReadonlySet<string> = new Set([
  'PROGRAMADA',
  'PENDIENTE_CONFIRMACION',
  'CONFIRMADA',
  'EN_RECEPCION',
  'EN_ATENCION',
  'COMPLETADA',
]);

export function occupiesSlot(status: string): boolean {
  return OCCUPYING.has(status);
}

export const REMINDER_LABELS: Record<ReminderStatus, string> = {
  SCHEDULED: 'Recordatorio programado',
  SENT_SIMULATED: 'Recordatorio simulado',
  BLOCKED: 'Recordatorio bloqueado',
  CANCELLED: 'Recordatorio cancelado',
};

const BLOCKED_REASONS: Record<string, string> = {
  NO_OPT_IN: 'El paciente no ha aceptado recibir mensajes por WhatsApp.',
  NO_PHONE: 'El paciente no tiene teléfono registrado.',
  CONSENT_WITHDRAWN: 'El paciente rechazó o retiró el consentimiento de datos.',
  INACTIVE: 'El paciente está inactivo.',
};

export function blockedReasonLabel(reason: string | null | undefined): string {
  if (!reason) {
    return 'Falta consentimiento o canal de comunicación.';
  }
  return BLOCKED_REASONS[reason] ?? reason;
}

export const EVENT_LABELS: Record<string, string> = {
  CREATED: 'Cita creada',
  UPDATED: 'Datos actualizados',
  STATUS_CHANGED: 'Cambio de estado',
  RESCHEDULED: 'Reprogramada',
  CANCELLED: 'Cancelada',
  REMINDER_SIMULATED: 'Recordatorio simulado',
};

export function eventLabel(type: string): string {
  return EVENT_LABELS[type] ?? type;
}

/** Resumen de la cita para tarjetas: servicio o motivo. */
export function appointmentTitle(a: Pick<AppointmentResponse, 'service' | 'reason'>): string {
  return a.service?.name ?? a.reason ?? 'Sin motivo indicado';
}

// ---- Panel (S9) ----
export interface DashboardAppointment {
  id: string;
  startsAt: string;
  endsAt: string;
  patientName: string;
  serviceName: string | null;
  status: AppointmentStatus;
  reminderStatus: ReminderStatus | null;
}

export interface DashboardResponse {
  date: string;
  timezone: string;
  today: {
    total: number;
    byStatus: Record<string, number>;
    appointments: DashboardAppointment[];
    next: DashboardAppointment | null;
  };
  pendingConfirmation: { count: number; items: DashboardAppointment[] };
  remindersBlocked: number;
  minorsWithoutRepresentative: number | null;
}
