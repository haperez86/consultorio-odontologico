/** Fecha solo-día (ISO yyyy-MM-dd) -> dd/MM/yyyy, sin desplazamiento por zona horaria. */
export function formatDate(value: string | null | undefined): string {
  if (!value) {
    return '—';
  }
  const [y, m, d] = value.slice(0, 10).split('-');
  return y && m && d ? `${d}/${m}/${y}` : value;
}

/** Instante ISO (UTC) -> fecha y hora legibles en la zona del consultorio (es-CO). */
export function formatDateTime(value: string | null | undefined, timeZone = 'America/Bogota'): string {
  if (!value) {
    return '—';
  }
  return new Intl.DateTimeFormat('es-CO', { dateStyle: 'medium', timeStyle: 'short', timeZone }).format(
    new Date(value),
  );
}

export function fullName(p: { firstName: string; lastName: string }): string {
  return `${p.firstName} ${p.lastName}`.trim();
}

/** Instante ISO (UTC) -> solo la fecha, en la zona del consultorio. Para fechas sin hora use `formatDate`. */
export function formatDay(value: string | null | undefined, timeZone = 'America/Bogota'): string {
  return value ? new Intl.DateTimeFormat('es-CO', { day: '2-digit', month: '2-digit', year: 'numeric', timeZone }).format(new Date(value)) : '—';
}

/** Instante ISO (UTC) -> solo la hora, en la zona del consultorio. */
export function formatTime(value: string, timeZone = 'America/Bogota'): string {
  return new Intl.DateTimeFormat('es-CO', { timeStyle: 'short', timeZone }).format(new Date(value));
}

/** Documento de identidad sin exponerlo completo: basta el final para confirmar de quién se trata. */
export function shortDocument(type: string | null | undefined, number: string): string {
  return (number.length > 5 ? `${type ?? 'Documento'} terminado en ${number.slice(-3)}` : `${type ?? ''} ${number}`).trim();
}
