import { RowTag } from '../../shared/ui/appointment-row.component';
import { fullName } from '../../shared/util/format';
import { addDays, dayKey, formatDayLong, formatTime, formatTimeRange } from '../agenda/agenda-dates';
import {
  AppointmentResponse,
  ConfirmationResponse,
  DashboardAppointment,
  appointmentTitle,
  blockedReasonLabel,
  confirmationView,
  showsConfirmation,
  statusLabel,
  statusTone,
} from '../agenda/agenda.models';

/** Cita del día lista para mostrar: datos de `/api/dashboard` más la respuesta del paciente, si se pudo consultar. */
export interface DayRow {
  id: string;
  startsAt: string;
  rawStatus: DashboardAppointment['status'];
  start: string;
  time: string;
  patient: string;
  service: string;
  status: RowTag;
  /** Respuesta del paciente por WhatsApp, aparte del estado de la cita. */
  response: RowTag | null;
  rejected: boolean;
  /** Solo cuando el recordatorio no puede salir. */
  note: string | null;
}

export type CaseKind = 'rechazos' | 'vencidas' | 'sin-contacto' | 'en-espera';

export interface CaseRow {
  id: string;
  patientId: string;
  patient: string;
  when: string;
  service: string;
  status: string;
  response: RowTag;
  /** Por qué no se pudo avisar al paciente; en los demás grupos basta la explicación del grupo. */
  reason: string | null;
}

export interface CaseGroup {
  kind: CaseKind;
  label: string;
  hint: string;
  cases: CaseRow[];
}

/** Lo dice ya la explicación del grupo; en cada caso solo interesa el motivo. */
const NO_CONTACT_PREFIX = 'No se pudo avisar al paciente por WhatsApp.';

const CLOSED: ReadonlySet<string> = new Set(['COMPLETADA', 'CANCELADA', 'REPROGRAMADA', 'NO_ASISTIO']);

export function isClosed(status: string): boolean {
  return CLOSED.has(status);
}

function minutesBetween(startsAt: string, endsAt: string): number {
  return Math.round((Date.parse(endsAt) - Date.parse(startsAt)) / 60_000);
}

export function dayRow(a: DashboardAppointment, detail: AppointmentResponse | undefined, tz: string): DayRow {
  const confirmation = detail && showsConfirmation(detail) ? detail.confirmation : null;
  return {
    id: a.id,
    startsAt: a.startsAt,
    rawStatus: a.status,
    start: formatTime(a.startsAt, tz),
    time: formatTimeRange(a.startsAt, a.endsAt, tz),
    patient: a.patientName,
    service: `${a.serviceName ?? 'Sin servicio'} · ${minutesBetween(a.startsAt, a.endsAt)} min`,
    status: { label: statusLabel(a.status), tone: statusTone(a.status) },
    response: confirmation ? confirmationView(confirmation) : null,
    rejected: confirmation?.status === 'RECHAZADA',
    note:
      a.reminderStatus === 'BLOCKED' && !isClosed(a.status)
        ? `Recordatorio bloqueado. ${detail?.reminder ? blockedReasonLabel(detail.reminder.blockedReason) : ''}`.trim()
        : null,
  };
}

/**
 * Próxima cita. El backend devuelve la primera sin terminar, que puede ser la que ya está en atención;
 * en ese caso sigue la primera posterior que todavía no ha empezado.
 */
export function nextAppointment(appointments: DashboardAppointment[], next: DashboardAppointment | null): DashboardAppointment | null {
  if (next?.status !== 'EN_ATENCION') {
    return next;
  }
  return appointments.slice(appointments.findIndex((a) => a.id === next.id) + 1).find((a) => !isClosed(a.status) && a.status !== 'EN_ATENCION') ?? null;
}

function caseKind(c: ConfirmationResponse): CaseKind | null {
  switch (c.status) {
    case 'RECHAZADA':
      return 'rechazos';
    case 'VENCIDA':
      return 'vencidas';
    case 'SIN_CONTACTO':
      return 'sin-contacto';
    case 'PENDIENTE':
      return c.overdue ? 'vencidas' : 'en-espera';
    default:
      return null;
  }
}

function whenLabel(startsAt: string, today: string, tz: string): string {
  const day = dayKey(startsAt, tz);
  const name = day === today ? 'Hoy' : day === addDays(today, 1) ? 'Mañana' : formatDayLong(day);
  return `${name}, ${formatTime(startsAt, tz)}`;
}

/**
 * Citas vigentes que no han terminado y cuya respuesta del paciente requiere seguimiento, de lo más urgente a lo menos.
 * Si el personal ya confirmó la cita, la falta de respuesta deja de ser un pendiente; un rechazo lo sigue siendo.
 * Eso no cambia la respuesta del paciente: la cita conserva las dos cosas por separado.
 */
export function caseGroups(appointments: AppointmentResponse[], now: Date, today: string, tz: string): CaseGroup[] {
  const groups: CaseGroup[] = [
    { kind: 'rechazos', label: 'Rechazaron la cita', hint: 'Indicaron que no asistirán. La cita sigue vigente hasta que decidas qué hacer.', cases: [] },
    { kind: 'vencidas', label: 'Sin respuesta, plazo vencido', hint: 'Terminó el plazo y no respondieron.', cases: [] },
    { kind: 'sin-contacto', label: 'Sin contacto', hint: 'No se les pudo avisar por WhatsApp.', cases: [] },
    { kind: 'en-espera', label: 'Esperando respuesta', hint: 'Todavía están dentro del plazo.', cases: [] },
  ];
  const pending = appointments
    .filter((a) => showsConfirmation(a) && Date.parse(a.endsAt) >= now.getTime())
    .sort((a, b) => Date.parse(a.startsAt) - Date.parse(b.startsAt));
  for (const a of pending) {
    const kind = caseKind(a.confirmation!);
    if (!kind || (a.status === 'CONFIRMADA' && kind !== 'rechazos')) {
      continue;
    }
    const view = confirmationView(a.confirmation!);
    groups.find((g) => g.kind === kind)!.cases.push({
      id: a.id,
      patientId: a.patient.id,
      patient: fullName(a.patient),
      when: whenLabel(a.startsAt, today, tz),
      service: appointmentTitle(a),
      status: statusLabel(a.status),
      response: { label: view.label, tone: view.tone },
      reason: kind === 'sin-contacto' ? view.hint.replace(NO_CONTACT_PREFIX, '').trim() || null : null,
    });
  }
  return groups.filter((g) => g.cases.length > 0);
}
