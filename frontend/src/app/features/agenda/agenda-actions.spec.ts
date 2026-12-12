import { ACTION_LABELS, AppointmentAction, allowedActions } from './agenda-actions';
import { AppointmentStatus } from './agenda.models';

const ALL: AppointmentStatus[] = [
  'PROGRAMADA', 'PENDIENTE_CONFIRMACION', 'CONFIRMADA', 'EN_RECEPCION', 'EN_ATENCION',
  'COMPLETADA', 'CANCELADA', 'REPROGRAMADA', 'NO_ASISTIO',
];
const WRITE = { write: true, attend: false };
const ATTEND = { write: false, attend: true };
const BOTH = { write: true, attend: true };
const NONE = { write: false, attend: false };

describe('allowedActions', () => {
  const expected: Record<AppointmentStatus, { both: AppointmentAction[]; write: AppointmentAction[]; attend: AppointmentAction[] }> = {
    PROGRAMADA: { both: ['request-confirmation', 'simulate-reminder', 'cancel'], write: ['request-confirmation', 'simulate-reminder', 'cancel'], attend: [] },
    PENDIENTE_CONFIRMACION: { both: ['confirm', 'simulate-reminder', 'reschedule', 'cancel'], write: ['confirm', 'simulate-reminder', 'reschedule', 'cancel'], attend: [] },
    CONFIRMADA: { both: ['check-in', 'reschedule', 'no-show', 'cancel'], write: ['check-in', 'reschedule', 'no-show', 'cancel'], attend: [] },
    EN_RECEPCION: { both: ['start', 'cancel'], write: ['cancel'], attend: ['start'] },
    EN_ATENCION: { both: ['complete'], write: [], attend: ['complete'] },
    COMPLETADA: { both: [], write: [], attend: [] },
    CANCELADA: { both: [], write: [], attend: [] },
    REPROGRAMADA: { both: [], write: [], attend: [] },
    NO_ASISTIO: { both: [], write: [], attend: [] },
  };

  for (const status of ALL) {
    it(`${status}: acciones según permisos`, () => {
      expect(allowedActions(status, BOTH)).toEqual(expected[status].both);
      expect(allowedActions(status, WRITE)).toEqual(expected[status].write);
      expect(allowedActions(status, ATTEND)).toEqual(expected[status].attend);
      expect(allowedActions(status, NONE)).toEqual([]);
    });
  }

  it('todas las acciones tienen rótulo en español', () => {
    for (const status of ALL) {
      for (const a of allowedActions(status, BOTH)) {
        expect(ACTION_LABELS[a]).toBeTruthy();
      }
    }
  });
});
