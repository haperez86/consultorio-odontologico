import { HttpErrorResponse } from '@angular/common/http';
import { errorMessage } from '../../../shared/util/http-errors';

/** Message for a failed clinical write: 403 gets a fixed text, 409/400 keep the server's explanation. */
export function writeErrorMessage(error: unknown, fallback: string): string {
  if (error instanceof HttpErrorResponse && error.status === 403) {
    return 'No tienes permiso para realizar esta acción.';
  }
  return errorMessage(error, fallback);
}
