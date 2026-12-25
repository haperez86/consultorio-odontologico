import { AppointmentResponse, AppointmentStatus, ConfirmationView, STATUS_LABELS, confirmationView } from './agenda.models';

/** Respuesta del paciente por WhatsApp. Es independiente del estado de la cita. */
export type ResponseFilter = 'confirmo' | 'rechazo' | 'sin-respuesta' | 'sin-contacto' | 'en-espera';

export interface PatientResponse extends Pick<ConfirmationView, 'label' | 'tone'> {
  kind: ResponseFilter;
  /** Texto para bloques angostos. */
  short: string;
}

export interface AgendaFilters {
  status: AppointmentStatus | null;
  response: ResponseFilter | null;
  /** Incluir las citas que ya no ocupan su horario porque se cancelaron o se movieron. */
  showReleased: boolean;
}

export const STATUS_OPTIONS = Object.entries(STATUS_LABELS).map(([value, label]) => ({ value: value as AppointmentStatus, label }));

export const RESPONSE_OPTIONS: { value: ResponseFilter; label: string }[] = [
  { value: 'rechazo', label: 'Paciente rechazó' },
  { value: 'sin-respuesta', label: 'Sin respuesta, plazo vencido' },
  { value: 'sin-contacto', label: 'Sin contacto' },
  { value: 'en-espera', label: 'Esperando respuesta' },
  { value: 'confirmo', label: 'Paciente confirmó' },
];

const SHORT: Record<ResponseFilter, string> = {
  confirmo: 'Pac. confirmó',
  rechazo: 'Pac. rechazó',
  'sin-respuesta': 'Sin respuesta',
  'sin-contacto': 'Sin contacto',
  'en-espera': 'En espera',
};

const LIVE: ReadonlySet<string> = new Set(['PROGRAMADA', 'PENDIENTE_CONFIRMACION', 'CONFIRMADA']);

function responseKind(a: AppointmentResponse): ResponseFilter | null {
  const c = a.confirmation;
  switch (c?.status) {
    case 'CONFIRMADA':
      return 'confirmo';
    case 'RECHAZADA':
      return 'rechazo';
    case 'SIN_CONTACTO':
      return 'sin-contacto';
    case 'VENCIDA':
      // Si la solicitud se cerró por cancelar o mover la cita, el paciente no dejó de responder.
      return c.statusReason === 'CITA_CANCELADA' || c.statusReason === 'CITA_REPROGRAMADA' ? null : 'sin-respuesta';
    case 'PENDIENTE':
      return c.overdue ? 'sin-respuesta' : LIVE.has(a.status) ? 'en-espera' : null;
    default:
      return null;
  }
}

/** Lo que se muestra y lo que se filtra salen de aquí: un resultado filtrado siempre enseña la respuesta buscada. */
export function patientResponse(a: AppointmentResponse): PatientResponse | null {
  const kind = responseKind(a);
  if (!kind) {
    return null;
  }
  const { label, tone } = confirmationView(a.confirmation!);
  return { kind, label, tone, short: SHORT[kind] };
}

/** Canceladas y reprogramadas dejan libre su horario. Una inasistencia no: el paciente tenía la cita y no llegó. */
export function isReleased(status: string): boolean {
  return status === 'CANCELADA' || status === 'REPROGRAMADA';
}

/**
 * `shown`: citas que cumplen todos los filtros. `released`: las que también los cumplen, pero no se ven por estar
 * canceladas o reprogramadas. Elegir uno de esos estados las muestra sin tener que marcar nada más.
 */
export function applyFilters(items: AppointmentResponse[], f: AgendaFilters): { shown: AppointmentResponse[]; released: number } {
  const matches = items.filter(
    (a) => (!f.status || a.status === f.status) && (!f.response || patientResponse(a)?.kind === f.response),
  );
  const shown = f.showReleased || f.status ? matches : matches.filter((a) => !isReleased(a.status));
  return { shown, released: matches.length - shown.length };
}

export function parseStatus(value: string | undefined): AppointmentStatus | null {
  return value && Object.hasOwn(STATUS_LABELS, value) ? (value as AppointmentStatus) : null;
}

export function parseResponse(value: string | undefined): ResponseFilter | null {
  return RESPONSE_OPTIONS.find((o) => o.value === value)?.value ?? null;
}

/** Texto del estado partido: lo que se lee siempre y lo que se omite en bloques angostos. */
export function statusParts(status: AppointmentStatus): { main: string; rest: string } {
  return status === 'PENDIENTE_CONFIRMACION' ? { main: 'Pendiente', rest: ' de confirmación' } : { main: STATUS_LABELS[status], rest: '' };
}

/** «L. Ejemplo»: el apellido siempre se conserva. */
export function initialOf(firstName: string): string {
  return firstName ? `${[...firstName][0]}.` : '';
}
