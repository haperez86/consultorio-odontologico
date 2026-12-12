/**
 * Utilidades de fecha/hora en la zona del consultorio. Las claves de día son `yyyy-MM-dd` (día calendario
 * en esa zona); los instantes viajan a la API en UTC (ISO-8601 con `Z`).
 */
export const DEFAULT_TIMEZONE = 'America/Bogota';

function zonedParts(instant: Date, timeZone: string): Record<string, number> {
  const parts = new Intl.DateTimeFormat('en-US', {
    timeZone,
    hourCycle: 'h23',
    year: 'numeric',
    month: '2-digit',
    day: '2-digit',
    hour: '2-digit',
    minute: '2-digit',
    second: '2-digit',
  }).formatToParts(instant);
  const out: Record<string, number> = {};
  for (const p of parts) {
    if (p.type !== 'literal') {
      out[p.type] = Number(p.value);
    }
  }
  return out;
}

/** Desfase (ms) de la zona respecto a UTC en el instante dado. */
function offsetMs(instant: Date, timeZone: string): number {
  const p = zonedParts(instant, timeZone);
  const asUtc = Date.UTC(p['year'], p['month'] - 1, p['day'], p['hour'], p['minute'], p['second']);
  return asUtc - Math.floor(instant.getTime() / 1000) * 1000;
}

function pad(n: number): string {
  return String(n).padStart(2, '0');
}

/** Día calendario (yyyy-MM-dd) de un instante, en la zona indicada. */
export function dayKey(instant: string | Date, timeZone = DEFAULT_TIMEZONE): string {
  const p = zonedParts(typeof instant === 'string' ? new Date(instant) : instant, timeZone);
  return `${p['year']}-${pad(p['month'])}-${pad(p['day'])}`;
}

export function todayKey(timeZone = DEFAULT_TIMEZONE, now: Date = new Date()): string {
  return dayKey(now, timeZone);
}

/** Fecha local (yyyy-MM-dd) + hora local (HH:mm) en la zona -> instante UTC ISO (`...Z`). */
export function zonedToUtcIso(date: string, time: string, timeZone = DEFAULT_TIMEZONE): string {
  const [y, m, d] = date.split('-').map(Number);
  const [hh, mm] = time.split(':').map(Number);
  const naive = Date.UTC(y, m - 1, d, hh, mm, 0);
  let guess = naive - offsetMs(new Date(naive), timeZone);
  // Segunda pasada: corrige cambios de horario (DST) cercanos al instante.
  guess = naive - offsetMs(new Date(guess), timeZone);
  return new Date(guess).toISOString().replace('.000Z', 'Z');
}

export function addDays(key: string, days: number): string {
  const [y, m, d] = key.split('-').map(Number);
  const t = new Date(Date.UTC(y, m - 1, d + days));
  return `${t.getUTCFullYear()}-${pad(t.getUTCMonth() + 1)}-${pad(t.getUTCDate())}`;
}

/** Lunes de la semana que contiene el día dado. */
export function weekStart(key: string): string {
  const [y, m, d] = key.split('-').map(Number);
  const dow = new Date(Date.UTC(y, m - 1, d)).getUTCDay(); // 0 = domingo
  return addDays(key, -((dow + 6) % 7));
}

export function daysBetween(fromKey: string, toKey: string): number {
  const f = fromKey.split('-').map(Number);
  const t = toKey.split('-').map(Number);
  return Math.round((Date.UTC(t[0], t[1] - 1, t[2]) - Date.UTC(f[0], f[1] - 1, f[2])) / 86_400_000);
}

/** Rango UTC [from, to) que cubre desde el inicio de `fromKey` hasta el inicio de `toKeyExclusive`. */
export function utcRange(
  fromKey: string,
  toKeyExclusive: string,
  timeZone = DEFAULT_TIMEZONE,
): { from: string; to: string } {
  return { from: zonedToUtcIso(fromKey, '00:00', timeZone), to: zonedToUtcIso(toKeyExclusive, '00:00', timeZone) };
}

export function formatTime(instant: string | null | undefined, timeZone = DEFAULT_TIMEZONE): string {
  if (!instant) {
    return '—';
  }
  return new Intl.DateTimeFormat('es-CO', {
    hour: '2-digit',
    minute: '2-digit',
    hourCycle: 'h23',
    timeZone,
  }).format(new Date(instant));
}

export function formatTimeRange(startsAt: string, endsAt: string, timeZone = DEFAULT_TIMEZONE): string {
  return `${formatTime(startsAt, timeZone)} – ${formatTime(endsAt, timeZone)}`;
}

/** "lunes, 11 de diciembre" a partir de una clave de día (sin desfase de zona). */
export function formatDayLong(key: string): string {
  const [y, m, d] = key.split('-').map(Number);
  return new Intl.DateTimeFormat('es-CO', { weekday: 'long', day: 'numeric', month: 'long', timeZone: 'UTC' }).format(
    new Date(Date.UTC(y, m - 1, d, 12)),
  );
}

export function formatWeekday(key: string, style: 'short' | 'long' = 'short'): string {
  const [y, m, d] = key.split('-').map(Number);
  return new Intl.DateTimeFormat('es-CO', { weekday: style, timeZone: 'UTC' }).format(new Date(Date.UTC(y, m - 1, d, 12)));
}

export function dayOfMonth(key: string): number {
  return Number(key.slice(8, 10));
}

/** Minutos transcurridos desde la medianoche (en la zona) de un instante. */
export function minutesOfDay(instant: string | Date, timeZone = DEFAULT_TIMEZONE): number {
  const p = zonedParts(typeof instant === 'string' ? new Date(instant) : instant, timeZone);
  return p['hour'] * 60 + p['minute'];
}

/** "HH:mm" a partir de minutos desde la medianoche. */
export function minutesToTime(minutes: number): string {
  return `${pad(Math.floor(minutes / 60))}:${pad(minutes % 60)}`;
}

/** Primer día del mes de la clave dada. */
export function monthStart(key: string): string {
  return `${key.slice(0, 7)}-01`;
}

/** Suma meses conservando el día cuando existe (o el último día del mes destino). */
export function addMonths(key: string, months: number): string {
  const [y, m, d] = key.split('-').map(Number);
  const target = new Date(Date.UTC(y, m - 1 + months, 1));
  const last = new Date(Date.UTC(target.getUTCFullYear(), target.getUTCMonth() + 1, 0)).getUTCDate();
  return `${target.getUTCFullYear()}-${pad(target.getUTCMonth() + 1)}-${pad(Math.min(d, last))}`;
}

/** Los 42 días (6 semanas, lunes a domingo) que cubren el mes de la clave dada. */
export function monthGridDays(key: string): string[] {
  const start = weekStart(monthStart(key));
  return Array.from({ length: 42 }, (_, i) => addDays(start, i));
}

/** "diciembre de 2026" */
export function formatMonthLong(key: string): string {
  const [y, m] = key.split('-').map(Number);
  return new Intl.DateTimeFormat('es-CO', { month: 'long', year: 'numeric', timeZone: 'UTC' }).format(
    new Date(Date.UTC(y, m - 1, 1, 12)),
  );
}
