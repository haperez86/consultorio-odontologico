import { HttpErrorResponse } from '@angular/common/http';

/** Mensaje en español a partir de un error HTTP; usa el `detail` de ProblemDetail si existe. */
export function errorMessage(error: unknown, fallback: string): string {
  if (!(error instanceof HttpErrorResponse)) {
    return fallback;
  }
  if (error.status === 0) {
    return 'No se pudo conectar con el servidor. Revisa tu conexión e inténtalo de nuevo.';
  }
  const detail = (error.error as { detail?: unknown } | null)?.detail;
  if (typeof detail === 'string' && detail.trim().length > 0 && error.status !== 500) {
    return detail;
  }
  if (error.status >= 500) {
    return 'Ocurrió un error en el servidor. Inténtalo de nuevo en unos minutos.';
  }
  return fallback;
}

/**
 * Errores por campo de una solicitud rechazada. El servidor los envía en `errors` como `campo: mensaje`;
 * de cada campo se conserva el primero.
 */
export function fieldErrors(error: unknown): Record<string, string> {
  const list = error instanceof HttpErrorResponse ? (error.error as { errors?: unknown } | null)?.errors : null;
  const result: Record<string, string> = {};
  for (const item of Array.isArray(list) ? list : []) {
    const [, field, message] = /^(\w+): (.+)$/s.exec(String(item)) ?? [];
    if (field && !(field in result)) {
      result[field] = message;
    }
  }
  return result;
}

/** Evita redirecciones abiertas: solo rutas internas. */
export function safeReturnUrl(value: string | null | undefined): string {
  return value && value.startsWith('/') && !value.startsWith('//') ? value : '/';
}
