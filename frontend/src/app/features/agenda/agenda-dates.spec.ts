import { addDays, dayKey, daysBetween, formatTime, utcRange, weekStart, zonedToUtcIso } from './agenda-dates';

describe('agenda-dates', () => {
  it('convierte hora local de Bogotá (UTC-5) a UTC y viceversa', () => {
    expect(zonedToUtcIso('2026-12-11', '08:30', 'America/Bogota')).toBe('2026-12-11T13:30:00Z');
    expect(dayKey('2026-12-12T03:00:00Z', 'America/Bogota')).toBe('2026-12-11');
    expect(formatTime('2026-12-11T13:30:00Z', 'America/Bogota')).toBe('08:30');
  });

  it('respeta el horario de verano de otra zona', () => {
    expect(zonedToUtcIso('2026-07-01', '09:00', 'America/New_York')).toBe('2026-07-01T13:00:00Z');
    expect(zonedToUtcIso('2026-01-15', '09:00', 'America/New_York')).toBe('2026-01-15T14:00:00Z');
  });

  it('suma días y calcula el lunes de la semana', () => {
    expect(addDays('2026-12-31', 1)).toBe('2027-01-01');
    expect(addDays('2026-03-01', -1)).toBe('2026-02-28');
    expect(weekStart('2026-12-11')).toBe('2026-12-07'); // viernes -> lunes
    expect(weekStart('2026-12-13')).toBe('2026-12-07'); // domingo -> lunes
    expect(weekStart('2026-12-07')).toBe('2026-12-07');
    expect(daysBetween('2026-12-07', '2026-12-14')).toBe(7);
  });

  it('construye el rango UTC de un día en la zona del consultorio', () => {
    expect(utcRange('2026-12-11', '2026-12-12', 'America/Bogota')).toEqual({
      from: '2026-12-11T05:00:00Z',
      to: '2026-12-12T05:00:00Z',
    });
  });
});
