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

/** Evita redirecciones abiertas: solo rutas internas. */
export function safeReturnUrl(value: string | null | undefined): string {
  return value && value.startsWith('/') && !value.startsWith('//') ? value : '/';
}
