import { AgendaFilters, applyFilters, parseResponse, parseStatus, patientResponse } from './agenda-filters';
import { AppointmentStatus, ConfirmationResponse, STATUS_LABELS } from './agenda.models';
import { fakeAppointment } from './testing';

const ALL: AgendaFilters = { status: null, response: null, showReleased: false };

function appt(id: string, status: AppointmentStatus, confirmation: Partial<ConfirmationResponse> | null = null) {
  return fakeAppointment({ id, status, confirmation: confirmation && ({ statusReason: null, overdue: false, ...confirmation } as ConfirmationResponse) });
}

/** Una cita por estado; el id es el estado. */
const EVERY = (Object.keys(STATUS_LABELS) as AppointmentStatus[]).map((s) => appt(s, s));

describe('filtros de la agenda', () => {
  const ids = (list: ReturnType<typeof appt>[], f: Partial<AgendaFilters>) => applyFilters(list, { ...ALL, ...f }).shown.map((a) => a.id);

  it('por defecto solo faltan canceladas y reprogramadas: las inasistencias se ven', () => {
    expect(ids(EVERY, {})).toEqual(EVERY.map((a) => a.id).filter((s) => s !== 'CANCELADA' && s !== 'REPROGRAMADA'));
    expect(ids(EVERY, {})).toContain('NO_ASISTIO');
    expect(applyFilters(EVERY, ALL).released).toBe(2);
    expect(ids(EVERY, { showReleased: true })).toHaveLength(9);
    expect(applyFilters(EVERY, { ...ALL, showReleased: true }).released).toBe(0);
  });

  it('cada estado muestra solo sus citas, también cancelada y reprogramada sin marcar nada más', () => {
    for (const status of Object.keys(STATUS_LABELS) as AppointmentStatus[]) {
      expect(ids(EVERY, { status })).toEqual([status]);
      expect(applyFilters(EVERY, { ...ALL, status }).released).toBe(0);
    }
  });

  it('la respuesta se filtra aparte del estado y se combina sin perder resultados', () => {
    const list = [
      appt('p-rechazo', 'PENDIENTE_CONFIRMACION', { status: 'RECHAZADA' }),
      appt('c-rechazo', 'CONFIRMADA', { status: 'RECHAZADA' }),
      appt('x-rechazo', 'CANCELADA', { status: 'RECHAZADA' }),
      appt('c-confirmo', 'CONFIRMADA', { status: 'CONFIRMADA' }),
      appt('n-confirmo', 'NO_ASISTIO', { status: 'CONFIRMADA' }),
      appt('vencida', 'PENDIENTE_CONFIRMACION', { status: 'VENCIDA', statusReason: 'SIN_RESPUESTA' }),
      appt('atrasada', 'PROGRAMADA', { status: 'PENDIENTE', overdue: true }),
      appt('espera', 'PROGRAMADA', { status: 'PENDIENTE' }),
      appt('sin-contacto', 'PROGRAMADA', { status: 'SIN_CONTACTO' }),
      appt('sin-solicitud', 'CONFIRMADA'),
    ];
    expect(ids(list, { response: 'rechazo' })).toEqual(['p-rechazo', 'c-rechazo']);
    expect(applyFilters(list, { ...ALL, response: 'rechazo' }).released).toBe(1);
    expect(ids(list, { response: 'rechazo', showReleased: true })).toEqual(['p-rechazo', 'c-rechazo', 'x-rechazo']);
    expect(ids(list, { response: 'rechazo', status: 'CANCELADA' })).toEqual(['x-rechazo']);
    expect(ids(list, { response: 'rechazo', status: 'CONFIRMADA' })).toEqual(['c-rechazo']);
    expect(ids(list, { response: 'confirmo' })).toEqual(['c-confirmo', 'n-confirmo']);
    expect(ids(list, { response: 'sin-respuesta' })).toEqual(['vencida', 'atrasada']);
    expect(ids(list, { response: 'en-espera' })).toEqual(['espera']);
    expect(ids(list, { response: 'sin-contacto' })).toEqual(['sin-contacto']);
  });

  it('una solicitud cerrada al cancelar o mover la cita no cuenta como falta de respuesta', () => {
    expect(patientResponse(appt('a', 'CANCELADA', { status: 'VENCIDA', statusReason: 'CITA_CANCELADA' }))).toBeNull();
    expect(patientResponse(appt('a', 'REPROGRAMADA', { status: 'VENCIDA', statusReason: 'CITA_REPROGRAMADA' }))).toBeNull();
    expect(patientResponse(appt('a', 'COMPLETADA', { status: 'PENDIENTE' }))).toBeNull();
    expect(patientResponse(appt('a', 'PROGRAMADA'))).toBeNull();
  });

  it('ignora valores no válidos de la dirección', () => {
    expect(parseStatus('CONFIRMADA')).toBe('CONFIRMADA');
    expect(parseStatus('toString')).toBeNull();
    expect(parseStatus('')).toBeNull();
    expect(parseResponse('rechazo')).toBe('rechazo');
    expect(parseResponse('otra')).toBeNull();
  });
});
