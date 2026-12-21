import { AppointmentDetail, AppointmentResponse } from './agenda.models';

/** Cita ficticia para pruebas (hora local de Bogotá = UTC-5). */
export function fakeAppointment(overrides: Partial<AppointmentResponse> = {}): AppointmentResponse {
  return {
    id: 'a1',
    patient: { id: 'p1', firstName: 'Paciente', lastName: 'Prueba' },
    service: { id: 's1', name: 'Limpieza de prueba' },
    reason: null,
    startsAt: '2026-12-11T13:00:00Z',
    endsAt: '2026-12-11T13:30:00Z',
    durationMinutes: 30,
    status: 'PROGRAMADA',
    adminNotes: null,
    checkedInAt: null,
    startedAt: null,
    completedAt: null,
    cancelledAt: null,
    cancellationReason: null,
    rescheduledFromId: null,
    rescheduledToId: null,
    reminder: null,
    confirmation: null,
    createdAt: '2026-12-01T00:00:00Z',
    updatedAt: '2026-12-01T00:00:00Z',
    ...overrides,
  };
}

export function fakeDetail(overrides: Partial<AppointmentDetail> = {}): AppointmentDetail {
  return { ...fakeAppointment(), events: [], ...overrides } as AppointmentDetail;
}
