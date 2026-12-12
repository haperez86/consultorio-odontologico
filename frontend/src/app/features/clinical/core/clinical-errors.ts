import { HttpErrorResponse } from '@angular/common/http';
import { errorMessage } from '../../../shared/util/http-errors';

/** Spanish message for a clinical API error: backend detail first, then a status-based fallback. */
export function clinicalError(error: unknown, fallback: string): string {
  if (error instanceof HttpErrorResponse) {
    const detail = (error.error as { detail?: unknown } | null)?.detail;
    const hasDetail = typeof detail === 'string' && detail.trim().length > 0 && error.status < 500;
    if (!hasDetail) {
      if (error.status === 403) {
        return 'No tienes permiso para realizar esta acción.';
      }
      if (error.status === 404) {
        return 'No se encontró el registro solicitado.';
      }
      if (error.status === 409) {
        return 'La acción no se pudo completar porque el registro cambió o su estado no lo permite. Recarga e inténtalo de nuevo.';
      }
    }
  }
  return errorMessage(error, fallback);
}

/** Trimmed text or undefined, to build request bodies that omit empty fields. */
export function textOrUndefined(value: string | null | undefined): string | undefined {
  const text = (value ?? '').trim();
  return text.length > 0 ? text : undefined;
}
