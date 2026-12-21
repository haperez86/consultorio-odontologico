import { ConfirmationResponse, confirmationView, deliveryLabel, showsConfirmation } from './agenda.models';
import { fakeAppointment } from './testing';

function confirmation(overrides: Partial<ConfirmationResponse> = {}): ConfirmationResponse {
  return {
    id: 'c1', status: 'PENDIENTE', statusReason: null, requestedAt: '2026-12-10T13:00:00Z', expiresAt: '2026-12-11T13:00:00Z',
    respondedAt: null, overdue: false, messageCount: 1, lastMessageStatus: 'SENT', lastMessageBlockedReason: null,
    lastMessageErrorCode: null, lastMessageAt: '2026-12-10T13:00:00Z', lastSentAt: '2026-12-10T13:00:05Z',
    lastDeliveredAt: null, lastReadAt: null, ...overrides,
  };
}

describe('confirmationView', () => {
  it('names who answered and never calls it the appointment status', () => {
    expect(confirmationView(confirmation({ status: 'CONFIRMADA' }))).toMatchObject({ label: 'Paciente confirmó', tone: 'ok' });
    const rejected = confirmationView(confirmation({ status: 'RECHAZADA' }));
    expect(rejected).toMatchObject({ label: 'Paciente rechazó', tone: 'danger' });
    expect(rejected.hint).toContain('La cita sigue vigente');
  });

  it('tells waiting from an unanswered, overdue request and never treats silence as a confirmation', () => {
    expect(confirmationView(confirmation())).toMatchObject({ label: 'Esperando respuesta', tone: 'muted' });
    const overdue = confirmationView(confirmation({ overdue: true }));
    expect(overdue).toMatchObject({ label: 'Sin respuesta', tone: 'warn' });
    expect(overdue.hint).toContain('no se considera confirmada');
  });

  it('explains why nobody could be contacted and why a request expired', () => {
    expect(confirmationView(confirmation({ status: 'SIN_CONTACTO', lastMessageBlockedReason: 'NO_OPT_IN' })).hint)
      .toContain('no ha aceptado recibir mensajes');
    expect(confirmationView(confirmation({ status: 'SIN_CONTACTO', lastMessageBlockedReason: 'INVALID_PHONE' })).hint)
      .toContain('teléfono');
    expect(confirmationView(confirmation({ status: 'VENCIDA', statusReason: 'SIN_RESPUESTA' })).label).toBe('Plazo vencido');
    expect(confirmationView(confirmation({ status: 'VENCIDA', statusReason: 'CITA_CANCELADA' })).hint).toContain('se canceló');
  });
});

describe('showsConfirmation', () => {
  it('is shown only while the appointment can still happen', () => {
    const c = confirmation();
    expect(showsConfirmation(fakeAppointment({ confirmation: c }))).toBe(true);
    expect(showsConfirmation(fakeAppointment({ confirmation: c, status: 'CONFIRMADA' }))).toBe(true);
    expect(showsConfirmation(fakeAppointment({ confirmation: c, status: 'CANCELADA' }))).toBe(false);
    expect(showsConfirmation(fakeAppointment({ confirmation: c, status: 'COMPLETADA' }))).toBe(false);
    expect(showsConfirmation(fakeAppointment({ confirmation: null }))).toBe(false);
  });
});

describe('deliveryLabel', () => {
  it('uses plain Spanish for the delivery state', () => {
    expect(deliveryLabel('DELIVERED')).toBe('Entregado');
    expect(deliveryLabel('BLOCKED')).toBe('No se envió');
    expect(deliveryLabel(null)).toBe('Sin mensajes');
  });
});
