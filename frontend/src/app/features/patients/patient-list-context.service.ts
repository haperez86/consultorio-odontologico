import { Location } from '@angular/common';
import { Injectable, inject } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { NavigationEnd, NavigationSkipped, Router } from '@angular/router';
import { SessionLock } from '../../core/auth/session-lock.service';
import { SessionService } from '../../core/auth/session.service';
import { StatusFilter } from './patient.models';

/** Lo que el usuario estaba viendo en la lista. Nunca incluye resultados ni identificadores de pacientes. */
export interface PatientListView {
  q: string;
  status: StatusFilter;
  page: number;
  scroll: number;
}

const INITIAL: PatientListView = { q: '', status: 'ACTIVE', page: 0, scroll: 0 };
const STATE_KEY = 'listaPacientes';
const LIST_URL = '/pacientes';

/**
 * Conserva búsqueda, filtro, página y posición solo en el recorrido «lista → ficha → lista».
 *
 * Cada visita a la lista tiene una clave opaca, y cada pantalla abierta desde ella la lleva en su entrada del historial:
 * así se sabe qué visita abrió esa ficha. Una ficha sin clave (Panel, Agenda, dirección directa) vuelve a la lista limpia.
 * Salir del módulo o cerrarse la sesión descarta todo.
 *
 * El texto buscado suele ser un nombre o un documento: vive únicamente en la memoria de esta página. No va en la
 * dirección, el historial ni el almacenamiento del navegador, por lo que una recarga o una pestaña nueva empiezan de cero.
 */
@Injectable({ providedIn: 'root' })
export class PatientListContext {
  private readonly location = inject(Location);
  private readonly router = inject(Router);
  private readonly session = inject(SessionService);

  private readonly views = new Map<string, PatientListView>();
  /** Visita a la lista a la que pertenece la pantalla actual; `null` si no se llegó desde la lista. */
  private origin: string | null = null;
  private owner: string | null = null;
  private visits = 0;

  constructor() {
    inject(SessionLock).ended$.pipe(takeUntilDestroyed()).subscribe(() => this.forget());
    this.router.events.pipe(takeUntilDestroyed()).subscribe((e) => {
      if (e instanceof NavigationEnd) {
        this.arrive(e.urlAfterRedirects, this.isTraversal());
      } else if (e instanceof NavigationSkipped) {
        this.stay();
      }
    });
  }

  /** Contexto para la lista que se está abriendo. */
  open(): PatientListView {
    if (this.owner !== this.userId()) {
      this.forget();
    }
    const known = this.entryKey();
    if (known) {
      this.origin = known; // «Atrás» o «Adelante» hasta esa misma visita
    } else {
      const from = this.origin && !this.isTraversal() ? this.views.get(this.origin) : undefined;
      // La hora evita coincidir con claves que dejó en el historial la página anterior a una recarga.
      this.origin = `${Date.now().toString(36)}-${this.visits++}`;
      this.views.set(this.origin, { ...(from ?? INITIAL) });
      this.stamp(this.origin);
    }
    this.owner = this.userId();
    return { ...this.views.get(this.origin)! };
  }

  /** Sin visita vigente no guarda nada: tras cerrarse la sesión, la pantalla aún puede intentarlo. */
  save(changes: Partial<PatientListView>): void {
    const view = this.origin && this.views.get(this.origin);
    if (view) {
      Object.assign(view, changes);
    }
  }

  private arrive(url: string, traversal: boolean): void {
    const path = url.split(/[?#]/)[0];
    if (path === LIST_URL) {
      return; // la lista ya abrió su visita
    }
    if (!path.startsWith(`${LIST_URL}/`)) {
      this.forget();
      return;
    }
    const known = this.entryKey();
    if (known || traversal) {
      this.origin = known; // al recorrer el historial manda la entrada: pudo abrirla otra visita, u otro módulo
    } else if (this.origin) {
      this.stamp(this.origin);
    }
  }

  /** El navegador cambió de entrada, pero como la dirección es la misma la pantalla sigue igual. */
  private stay(): void {
    if (this.router.url === LIST_URL) {
      if (this.origin) {
        this.stamp(this.origin);
      }
    } else {
      this.arrive(this.router.url, true);
    }
  }

  private isTraversal(): boolean {
    return this.router.currentNavigation()?.trigger === 'popstate';
  }

  /** Clave de la entrada actual del historial, solo si su contexto sigue vigente en esta página. */
  private entryKey(): string | null {
    const key = (this.location.getState() as Record<string, unknown> | null)?.[STATE_KEY];
    return typeof key === 'string' && this.views.has(key) ? key : null;
  }

  private stamp(key: string): void {
    const state = this.location.getState() as Record<string, unknown> | null;
    this.location.replaceState(this.location.path(true), '', { ...state, [STATE_KEY]: key });
  }

  private forget(): void {
    this.views.clear();
    this.origin = this.owner = null;
  }

  private userId(): string | null {
    const id = this.session.user()?.id;
    return id === undefined ? null : String(id);
  }
}
