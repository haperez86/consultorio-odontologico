import { HttpClient } from '@angular/common/http';
import { Injectable, inject, signal } from '@angular/core';
import { SessionService } from '../../core/auth/session.service';
import { DEFAULT_TIMEZONE } from './agenda-dates';

/**
 * Zona horaria del consultorio (GET /api/clinic -> timezone). Si el usuario no puede leer la
 * configuración o la consulta falla, se usa America/Bogota. Se consulta una sola vez por sesión de la app.
 */
@Injectable({ providedIn: 'root' })
export class ClinicTimezone {
  private readonly http = inject(HttpClient);
  private readonly session = inject(SessionService);
  private readonly _zone = signal(DEFAULT_TIMEZONE);
  private requested = false;

  readonly zone = this._zone.asReadonly();

  load(): void {
    if (this.requested || !this.session.hasPermission('clinic:read')) {
      return;
    }
    this.requested = true;
    this.http.get<{ timezone?: string | null }>('/api/clinic').subscribe({
      next: (clinic) => {
        const tz = clinic.timezone;
        if (tz && isValidZone(tz)) {
          this._zone.set(tz);
        }
      },
      error: () => {
        // Se conserva la zona por defecto.
      },
    });
  }
}

function isValidZone(tz: string): boolean {
  try {
    new Intl.DateTimeFormat('es-CO', { timeZone: tz });
    return true;
  } catch {
    return false;
  }
}
