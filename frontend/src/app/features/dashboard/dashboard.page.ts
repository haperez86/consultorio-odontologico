import { ChangeDetectionStrategy, Component, DestroyRef, OnInit, computed, inject, input, signal } from '@angular/core';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { Subscription } from 'rxjs';
import { SessionService } from '../../core/auth/session.service';
import { UserActivity } from '../../core/auth/user-activity.service';
import { DashboardFiguresComponent } from './dashboard-figures.component';
import { AppointmentRowComponent } from '../../shared/ui/appointment-row.component';
import { IconComponent } from '../../shared/ui/icon.component';
import { NoticeComponent } from '../../shared/ui/notice.component';
import { StateMessageComponent } from '../../shared/ui/state-message.component';
import { StatusBadgeComponent } from '../../shared/ui/status-badge.component';
import { errorMessage } from '../../shared/util/http-errors';
import { ACTION_LABELS, AppointmentAction, TRANSITION_TARGET, allowedActions } from '../agenda/agenda-actions';
import { AgendaApi, DashboardApi } from '../agenda/agenda-api.service';
import { addDays, dayKey, formatDayLong, formatTime, todayKey, utcRange } from '../agenda/agenda-dates';
import { AppointmentResponse, DashboardResponse, statusLabel } from '../agenda/agenda.models';
import { CaseGroup, CaseKind, caseGroups, dayRow, isClosed, nextAppointment } from './dashboard-view';

type LoadStatus = 'loading' | 'ready' | 'error';

/** Días que cubre «Por resolver», contando hoy. */
const FOLLOW_UP_DAYS = 7;
/** Cada cuánto se actualiza el panel mientras está a la vista. */
const REFRESH_MS = 60_000;
/** Casos visibles por grupo antes de «Ver los n». Los que siguen en plazo no son urgentes: solo se cuentan. */
const CASES_SHOWN: Record<CaseKind, number> = { rechazos: 3, vencidas: 3, 'sin-contacto': 3, 'en-espera': 0 };

/**
 * Panel: quién sigue, qué hay que resolver y cómo va el día.
 * `/api/dashboard` da la jornada; `/api/appointments` agrega las respuestas de los pacientes y solo se consulta
 * con `appointment:read`. Sin `dashboard:read` solo se muestran los accesos.
 */
@Component({
  selector: 'app-dashboard-page',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [AppointmentRowComponent, DashboardFiguresComponent, NoticeComponent, RouterLink, IconComponent, StateMessageComponent, StatusBadgeComponent],
  templateUrl: './dashboard.page.html',
  styleUrl: './dashboard.page.scss',
})
export class DashboardPage implements OnInit {
  private readonly api = inject(DashboardApi);
  private readonly agenda = inject(AgendaApi);
  private readonly session = inject(SessionService);
  private readonly activity = inject(UserActivity);
  private readonly router = inject(Router);
  private readonly route = inject(ActivatedRoute);
  private readonly destroyRef = inject(DestroyRef);

  /** Grupos desplegados (?ver=finalizadas,vencidas): se conservan al volver desde el detalle de una cita. */
  readonly ver = input<string | undefined>(undefined);

  protected readonly status = signal<LoadStatus>('loading');
  protected readonly loadError = signal('');
  protected readonly data = signal<DashboardResponse | null>(null);
  protected readonly followUpStatus = signal<LoadStatus>('loading');
  protected readonly followUp = signal<AppointmentResponse[]>([]);
  protected readonly expanded = signal<ReadonlySet<string>>(new Set());
  protected readonly now = signal(new Date());
  /** Hora de los datos en pantalla, y si la última actualización automática falló. */
  protected readonly syncedAt = signal<Date | null>(null);
  protected readonly stale = signal(false);
  protected readonly busy = signal(false);
  protected readonly actionError = signal('');
  protected readonly actionDone = signal('');

  protected readonly perms = computed(() => {
    this.session.user();
    const has = (p: string) => this.session.hasPermission(p);
    return {
      dashboard: has('dashboard:read'),
      appointmentRead: has('appointment:read'),
      appointmentWrite: has('appointment:write'),
      appointmentAttend: has('appointment:attend'),
      patientRead: has('patient:read'),
    };
  });

  protected readonly tz = computed(() => this.data()?.timezone ?? 'America/Bogota');
  protected readonly today = computed(() => this.data()?.date ?? todayKey(this.tz(), this.now()));
  protected readonly dateText = computed(() => formatDayLong(this.today()));

  protected readonly summary = computed(() => {
    const t = this.data()?.today;
    const count = (status: string) => t?.byStatus[status] ?? 0;
    const completed = count('COMPLETADA');
    return [
      { n: t?.total ?? 0, label: t?.total === 1 ? 'cita hoy' : 'citas hoy' },
      { n: count('EN_RECEPCION'), label: 'en recepción' },
      { n: count('EN_ATENCION'), label: 'en atención' },
      { n: completed, label: completed === 1 ? 'completada' : 'completadas' },
    ];
  });

  private readonly rows = computed(() => {
    const details = new Map(this.followUp().map((a) => [a.id, a]));
    return [...(this.data()?.today.appointments ?? [])]
      .sort((a, b) => Date.parse(a.startsAt) - Date.parse(b.startsAt))
      .map((a) => dayRow(a, details.get(a.id), this.tz()));
  });
  protected readonly openRows = computed(() => this.rows().filter((r) => !isClosed(r.rawStatus)));
  protected readonly closedRows = computed(() => this.rows().filter((r) => isClosed(r.rawStatus)));
  /** Desglose del grupo plegado, para que una inasistencia o cancelación se note sin abrirlo. */
  protected readonly closedSummary = computed(() => {
    const counts = new Map<string, number>();
    this.closedRows().forEach((r) => counts.set(r.status.label, (counts.get(r.status.label) ?? 0) + 1));
    return [...counts].map(([label, n]) => `${label}: ${n}`).join(' · ');
  });

  /** Primera cita que aún no empieza: delante de ella va la marca de la hora actual. */
  protected readonly nowBefore = computed(() => {
    const now = this.now();
    if (dayKey(now, this.tz()) !== this.data()?.date) {
      return null;
    }
    return this.openRows().find((r) => Date.parse(r.startsAt) > now.getTime())?.id ?? null;
  });
  protected readonly nowText = computed(() => formatTime(this.now().toISOString(), this.tz()));

  protected readonly next = computed(() => {
    const t = this.data()?.today;
    const next = t ? nextAppointment(t.appointments, t.next) : null;
    return next ? (this.rows().find((r) => r.id === next.id) ?? dayRow(next, undefined, this.tz())) : null;
  });
  /** Siguiente paso de la cita según su estado y los permisos. Un rechazo se decide en el detalle, no con un toque aquí. */
  protected readonly nextAction = computed<AppointmentAction | null>(() => {
    const next = this.next();
    if (!next || next.rejected) {
      return null;
    }
    const { appointmentWrite: write, appointmentAttend: attend } = this.perms();
    const action = allowedActions(next.rawStatus, { write, attend })[0];
    return action && action !== 'cancel' && TRANSITION_TARGET[action] ? action : null;
  });

  protected readonly groups = computed(() => caseGroups(this.followUp(), this.now(), this.today(), this.tz()));
  protected readonly labels = ACTION_LABELS;
  protected readonly syncText = computed(() => {
    const at = this.syncedAt();
    if (!at) {
      return '';
    }
    const time = formatTime(at.toISOString(), this.tz());
    return this.stale() ? `No se pudo actualizar. Datos de las ${time}.` : `Actualizado a las ${time}`;
  });

  private dashboardSub?: Subscription;
  private followUpSub?: Subscription;
  private timer?: ReturnType<typeof setInterval>;
  /** Sin consultas automáticas hasta la próxima interacción. */
  private paused = false;

  ngOnInit(): void {
    this.expanded.set(new Set((this.ver() ?? '').split(',').filter(Boolean)));
    this.startTimer();
    const activity = this.activity.changes$.subscribe((state) => (state === 'activo' ? this.resume() : this.stop()));
    const onVisibility = () => {
      if (document.visibilityState !== 'visible') {
        this.pause();
      }
    };
    onVisibility();
    document.addEventListener('visibilitychange', onVisibility);
    this.destroyRef.onDestroy(() => {
      activity.unsubscribe();
      document.removeEventListener('visibilitychange', onVisibility);
      this.stop();
    });
    if (this.perms().dashboard) {
      this.load();
    } else {
      this.status.set('ready');
    }
  }

  protected load(): void {
    this.status.set('loading');
    this.refresh();
  }

  /**
   * Cada consulta autenticada reinicia en el servidor los 30 minutos de inactividad: sin pausar, una pantalla
   * desatendida nunca cerraría la sesión.
   */
  private resume(): void {
    if (this.paused && document.visibilityState === 'visible') {
      this.paused = false;
      this.now.set(new Date());
      this.startTimer();
      this.autoRefresh();
    }
  }

  /** También cancela lo que esté en curso, para que no encadene otra consulta. */
  private stop(): void {
    this.pause();
    this.cancelRequests();
  }

  private pause(): void {
    this.paused = true;
    clearInterval(this.timer);
  }

  private cancelRequests(): void {
    this.dashboardSub?.unsubscribe();
    this.followUpSub?.unsubscribe();
  }

  /** El minuto se cuenta desde la última consulta: una actualización manual no va seguida de otra automática. */
  private startTimer(): void {
    clearInterval(this.timer);
    if (this.paused) {
      return;
    }
    this.timer = setInterval(() => {
      if (this.activity.isIdle()) {
        this.pause(); // tras suspender el equipo, este aviso puede llegar antes que el del plazo
        return;
      }
      this.now.set(new Date());
      this.autoRefresh();
    }, REFRESH_MS);
  }

  /** Solo lectura. No consulta con la pestaña oculta, con otra consulta en curso ni durante una acción del usuario. */
  private autoRefresh(): void {
    const running = [this.dashboardSub, this.followUpSub].some((s) => s && !s.closed);
    if (this.perms().dashboard && document.visibilityState === 'visible' && !running && !this.busy()) {
      this.refresh(true);
    }
  }

  /** Vuelve a consultar sin retirar lo que ya está en pantalla. En automático, un fallo conserva los datos y lo avisa. */
  private refresh(auto = false): void {
    this.cancelRequests();
    this.startTimer();
    this.dashboardSub = this.api.get().subscribe({
      next: (d) => {
        this.now.set(new Date());
        this.syncedAt.set(new Date());
        this.stale.set(false);
        this.data.set(d);
        this.status.set('ready');
        this.loadFollowUp(auto);
      },
      error: (e) => {
        if (auto && this.data()) {
          this.stale.set(true);
          return;
        }
        this.loadError.set(errorMessage(e, 'No se pudo cargar el panel.'));
        this.status.set('error');
      },
    });
  }

  protected loadFollowUp(auto = false): void {
    if (!this.perms().appointmentRead) {
      return;
    }
    if (!auto && this.followUpStatus() !== 'ready') {
      this.followUpStatus.set('loading');
    }
    this.followUpSub?.unsubscribe();
    this.followUpSub = this.agenda.list(utcRange(this.today(), addDays(this.today(), FOLLOW_UP_DAYS), this.tz())).subscribe({
      next: (list) => {
        this.followUp.set(list);
        this.followUpStatus.set('ready');
      },
      error: () => {
        if (auto && this.followUpStatus() === 'ready') {
          this.stale.set(true);
          return;
        }
        this.followUp.set([]); // una respuesta desactualizada confunde más que un bloque con error
        this.followUpStatus.set('error');
      },
    });
  }

  protected runNext(id: string, action: AppointmentAction): void {
    const to = TRANSITION_TARGET[action]!;
    this.busy.set(true);
    this.actionError.set('');
    this.actionDone.set('');
    this.agenda.transition(id, { to }).subscribe({
      next: () => {
        this.busy.set(false);
        this.actionDone.set(`Cita actualizada: ${statusLabel(to)}.`);
        this.refresh();
      },
      error: (e) => {
        this.busy.set(false);
        this.actionError.set(errorMessage(e, 'No se pudo actualizar la cita.'));
      },
    });
  }

  protected toggle(key: string): void {
    const open = new Set(this.expanded());
    if (!open.delete(key)) {
      open.add(key);
    }
    this.expanded.set(open);
    void this.router.navigate([], {
      relativeTo: this.route,
      queryParams: { ver: [...open].join(',') || null },
      queryParamsHandling: 'merge',
      replaceUrl: true,
    });
  }

  protected shown(g: CaseGroup): CaseGroup['cases'] {
    return this.expanded().has(g.kind) ? g.cases : g.cases.slice(0, CASES_SHOWN[g.kind]);
  }

  protected hasMore(g: CaseGroup): boolean {
    return g.cases.length > CASES_SHOWN[g.kind];
  }

  protected actionLabel(kind: CaseKind): string {
    return kind === 'rechazos' ? 'Resolver' : 'Ver cita';
  }
}
