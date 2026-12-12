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
