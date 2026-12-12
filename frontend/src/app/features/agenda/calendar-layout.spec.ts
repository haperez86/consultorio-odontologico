import { fakeAppointment } from './testing';
import { addMonths, minutesOfDay, minutesToTime, monthGridDays } from './agenda-dates';
import { layoutDay } from './calendar-layout';

describe('calendar-layout', () => {
  const tz = 'America/Bogota';

  it('posiciona la cita en minutos del día de la zona del consultorio', () => {
    const [b] = layoutDay([fakeAppointment({ startsAt: '2026-12-11T13:00:00Z', endsAt: '2026-12-11T13:45:00Z' })], '2026-12-11', tz);
    expect(b.startMin).toBe(8 * 60);
    expect(b.endMin).toBe(8 * 60 + 45);
    expect(b.lanes).toBe(1);
  });

  it('descarta citas de otros días y reparte en carriles las que se solapan', () => {
    const blocks = layoutDay(
      [
        fakeAppointment({ id: 'a', startsAt: '2026-12-11T13:00:00Z', endsAt: '2026-12-11T14:00:00Z' }),
        fakeAppointment({ id: 'b', startsAt: '2026-12-11T13:30:00Z', endsAt: '2026-12-11T14:30:00Z', status: 'CANCELADA' }),
        fakeAppointment({ id: 'c', startsAt: '2026-12-11T16:00:00Z', endsAt: '2026-12-11T16:30:00Z' }),
        fakeAppointment({ id: 'd', startsAt: '2026-12-12T13:00:00Z', endsAt: '2026-12-12T13:30:00Z' }),
      ],
      '2026-12-11',
      tz,
    );
    expect(blocks.map((b) => b.appointment.id)).toEqual(['a', 'b', 'c']);
    expect(blocks[0].lanes).toBe(2);
    expect(blocks[1].lane).toBe(1);
    expect(blocks[2].lanes).toBe(1);
  });
});

describe('agenda-dates (calendario)', () => {
  it('minutesOfDay y minutesToTime usan la zona America/Bogota (UTC-5)', () => {
    expect(minutesOfDay('2026-12-11T13:30:00Z', 'America/Bogota')).toBe(8 * 60 + 30);
    expect(minutesToTime(8 * 60 + 5)).toBe('08:05');
  });

  it('addMonths conserva el último día válido y monthGridDays devuelve 42 días de lunes a domingo', () => {
    expect(addMonths('2026-01-31', 1)).toBe('2026-02-28');
    expect(addMonths('2026-12-11', 1)).toBe('2027-01-11');
    const days = monthGridDays('2026-12-11');
    expect(days.length).toBe(42);
    expect(days[0]).toBe('2026-11-30');
    expect(days[41]).toBe('2027-01-10');
  });
});
