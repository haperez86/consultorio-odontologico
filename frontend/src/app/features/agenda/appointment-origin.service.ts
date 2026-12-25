import { Location } from '@angular/common';
import { Injectable, inject } from '@angular/core';
import { NavigationEnd, Router } from '@angular/router';
import { SessionLock } from '../../core/auth/session-lock.service';

export interface AppointmentOriginView {
  url: string;
  label: string;
}

const STATE_KEY = 'citaOrigen';
const AGENDA = '/agenda';

/** Pantallas desde las que se abre una cita y a las que tiene sentido regresar. */
function backLabel(url: string): string | null {
  const path = url.split(/[?#]/)[0];
  if (path === '/') {
    return 'Volver al panel';
  }
  if (path === AGENDA) {
    return 'Volver a la agenda';
  }
  return /^\/pacientes\/[0-9a-z-]+$/i.test(path) && path !== '/pacientes/nuevo' ? 'Volver al paciente' : null;
}

/**
 * Recuerda desde dónde se abrió una cita, con su fecha y filtros, para que «Volver» regrese allí.
 * El origen se guarda en la entrada del historial del detalle: se conserva al recargar y con «Atrás» y «Adelante».
 * Sin origen conocido (por ejemplo, un enlace abierto en otra pestaña) se regresa a la Agenda.
 */
@Injectable({ providedIn: 'root' })
export class AppointmentOrigin {
  private readonly location = inject(Location);
  private last = AGENDA;

  constructor() {
    inject(Router).events.subscribe((e) => {
      if (e instanceof NavigationEnd && backLabel(e.urlAfterRedirects)) {
        this.last = e.urlAfterRedirects;
      }
    });
    inject(SessionLock).ended$.subscribe(() => (this.last = AGENDA));
  }

  /** Última pantalla de origen visitada. */
  current(): AppointmentOriginView {
    return { url: this.last, label: backLabel(this.last)! };
  }

  /** Origen de la entrada actual del historial; la primera vez lo deja anotado en ella. */
  forCurrentEntry(): AppointmentOriginView {
    const state = this.location.getState() as Record<string, unknown> | null;
    const saved = state?.[STATE_KEY];
    if (typeof saved === 'string') {
      const label = backLabel(saved);
      if (label) {
        return { url: saved, label };
      }
    }
    this.location.replaceState(this.location.path(true), '', { ...state, [STATE_KEY]: this.last });
    return this.current();
  }
}
