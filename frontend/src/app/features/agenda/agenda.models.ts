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

/**
 * Respuesta del paciente a la solicitud de confirmación por WhatsApp. Es INDEPENDIENTE del estado operativo de la cita:
 * confirmar o rechazar por WhatsApp nunca cambia `AppointmentResponse.status`; lo decide el personal.
 */
export type ConfirmationStatus = 'PENDIENTE' | 'CONFIRMADA' | 'RECHAZADA' | 'SIN_CONTACTO' | 'VENCIDA';

export interface ConfirmationResponse {
  id: string;
  status: ConfirmationStatus;
  statusReason: string | null;
  requestedAt: string;
  expiresAt: string;
  respondedAt: string | null;
  /** Pasó el plazo sin respuesta (aunque la solicitud todavía figure como pendiente). */
  overdue: boolean;
  messageCount: number;
  lastMessageStatus: string | null;
  lastMessageBlockedReason: string | null;
  lastMessageErrorCode: string | null;
  lastMessageAt: string | null;
  lastSentAt: string | null;
  lastDeliveredAt: string | null;
  lastReadAt: string | null;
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
  confirmation: ConfirmationResponse | null;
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
  /** Key of the registered operation: the server creates at most one appointment for it. */
  idempotencyKey?: string;
}

/** An attempt to create an appointment, as the server knows it. */
export interface AppointmentOperation {
  key: string;
  patientId: string;
  startsAt: string;
  state: 'PENDING' | 'COMPLETED' | 'ABANDONED';
  appointmentId: string | null;
  /** How the created appointment stands now. */
  appointmentStatus: AppointmentResponse['status'] | null;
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
  PROGRAMADA: 'scheduled',
  PENDIENTE_CONFIRMACION: 'pending',
  CONFIRMADA: 'ok',
  EN_RECEPCION: 'reception',
  EN_ATENCION: 'attending',
  COMPLETADA: 'done',
  CANCELADA: 'danger',
  REPROGRAMADA: 'moved',
  NO_ASISTIO: 'absent',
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
  INVALID_PHONE: 'El teléfono del paciente no es válido para WhatsApp.',
  TEMPLATE_UNAVAILABLE: 'La plantilla del mensaje no está disponible.',
  TEMPLATE_NOT_APPROVED: 'Meta todavía no aprobó la plantilla del mensaje.',
  RECIPIENT_NOT_ALLOWED: 'El número no está en la lista de destinatarios autorizados.',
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
  /** Each of these is null when the role cannot read its module. */
  documentsAwaitingSignature: number | null;
  activeTreatments: number | null;
  outstandingBalance: string | null;
}

// ---- Confirmación del paciente (WhatsApp) -------------------------------------------------------------------------

export interface ConfirmationView {
  label: string;
  tone: BadgeTone;
  /** Qué significa para el personal, en una frase. */
  hint: string;
}

const NO_CONTACT_REASONS: Record<string, string> = {
  CONFIRMATION_CLOSED: 'La solicitud ya estaba cerrada cuando se iba a enviar.',
  APPOINTMENT_PAST: 'La cita ya había empezado cuando se iba a enviar.',
  PROVIDER_REJECTED: 'WhatsApp rechazó el mensaje.',
};

const EXPIRY_REASONS: Record<string, string> = {
  SIN_RESPUESTA: 'Terminó el plazo sin respuesta del paciente. La cita no se considera confirmada.',
  CITA_CANCELADA: 'La cita se canceló antes de que el paciente respondiera.',
  CITA_REPROGRAMADA: 'La cita se reprogramó antes de que el paciente respondiera.',
};

/**
 * Cómo se presenta la respuesta del paciente. Las etiquetas hablan del PACIENTE («Paciente confirmó») para no mezclarse con
 * el estado operativo de la cita («Confirmada»), que decide el personal.
 */
export function confirmationView(c: ConfirmationResponse): ConfirmationView {
  switch (c.status) {
    case 'CONFIRMADA':
      return { label: 'Paciente confirmó', tone: 'ok', hint: 'El paciente confirmó por WhatsApp. El estado de la cita no cambia solo.' };
    case 'RECHAZADA':
      return {
        label: 'Paciente rechazó',
        tone: 'danger',
        hint: 'El paciente indicó que no asistirá. La cita sigue vigente: el consultorio decide qué hacer.',
      };
    case 'SIN_CONTACTO': {
      const why = c.lastMessageBlockedReason ?? c.lastMessageErrorCode ?? c.statusReason;
      return {
        label: 'Sin contacto',
        tone: 'warn',
        hint: `No se pudo avisar al paciente por WhatsApp. ${why ? (NO_CONTACT_REASONS[why] ?? blockedReasonLabel(why)) : ''}`.trim(),
      };
    }
    case 'VENCIDA':
      return {
        label: 'Plazo vencido',
        tone: 'muted',
        hint: EXPIRY_REASONS[c.statusReason ?? ''] ?? 'La solicitud ya no admite respuesta.',
      };
    default:
      return c.overdue
        ? { label: 'Sin respuesta', tone: 'warn', hint: 'Pasó el plazo y el paciente no respondió. La cita no se considera confirmada.' }
        : { label: 'Esperando respuesta', tone: 'muted', hint: 'Se pidió confirmación al paciente y todavía no responde.' };
  }
}

/** Solo tiene sentido mostrar la confirmación mientras la cita todavía puede ocurrir. */
export function showsConfirmation(a: Pick<AppointmentResponse, 'status' | 'confirmation'>): boolean {
  return a.confirmation != null && (a.status === 'PROGRAMADA' || a.status === 'PENDIENTE_CONFIRMACION' || a.status === 'CONFIRMADA');
}

const DELIVERY_LABELS: Record<string, string> = {
  PENDING: 'En cola',
  SENDING: 'Enviando',
  SENT: 'Enviado',
  DELIVERED: 'Entregado',
  READ: 'Leído',
  FAILED: 'Falló el envío',
  BLOCKED: 'No se envió',
  CANCELLED: 'Cancelado',
  DEAD: 'Se agotaron los intentos',
};

export function deliveryLabel(status: string | null | undefined): string {
  return status ? (DELIVERY_LABELS[status] ?? status) : 'Sin mensajes';
}
