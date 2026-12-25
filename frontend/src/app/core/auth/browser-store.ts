/**
 * Marcas compartidas entre pestañas y recargas: la hora de la última interacción y si hay que volver a autenticarse.
 * Nunca guarda datos de usuarios ni de pacientes. Sin almacenamiento disponible, cada pestaña se controla sola.
 */
export const LAST_ACTIVITY_KEY = 'sn-ultima-actividad';
export const LOCK_KEY = 'sn-sesion-cerrada';

export function readMark(key: string): string | null {
  try {
    return localStorage.getItem(key);
  } catch {
    return null;
  }
}

export function writeMark(key: string, value: string | null): void {
  try {
    if (value === null) {
      localStorage.removeItem(key);
    } else {
      localStorage.setItem(key, value);
    }
  } catch {
    // Navegación privada o almacenamiento bloqueado.
  }
}
