import { DestroyRef, ChangeDetectionStrategy, Component, OnInit, computed, effect, inject, input, signal, untracked } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { SessionService } from '../../core/auth/session.service';
import { AppointmentRowComponent } from '../../shared/ui/appointment-row.component';
import { FilterBarComponent } from '../../shared/ui/filter-bar.component';
import { IconComponent } from '../../shared/ui/icon.component';
import { SheetComponent } from '../../shared/ui/sheet.component';
import { StateMessageComponent } from '../../shared/ui/state-message.component';
import { StickyActionsComponent } from '../../shared/ui/sticky-actions.component';
import { StatusBadgeComponent } from '../../shared/ui/status-badge.component';
import { errorMessage } from '../../shared/util/http-errors';
import { AgendaApi } from './agenda-api.service';
import {
  addDays,
  addMonths,
  dayKey,
  daysBetween,
  formatDayLong,
  formatMonthLong,
  formatTimeRange,
  minutesOfDay,
  monthGridDays,
  todayKey,
  utcRange,
  weekStart,
  zonedToUtcIso,
} from './agenda-dates';
import {
  AgendaFilters,
  PatientResponse,
  RESPONSE_OPTIONS,
  STATUS_OPTIONS,
  applyFilters,
  parseResponse,
  parseStatus,
  patientResponse,
} from './agenda-filters';
import { AppointmentResponse, REMINDER_LABELS, statusLabel, statusTone } from './agenda.models';
import { AppointmentRowView, appointmentRow } from './appointment-row';
import { CalendarGridComponent, MoveRequest, SlotSelection, isMovable } from './calendar-grid.component';
import { CalendarMonthComponent } from './calendar-month.component';
import { ClinicTimezone } from './clinic-timezone.service';

export type AgendaView = 'dia' | 'semana' | 'mes' | 'lista';

/** Máximo de días que admite el backend por consulta (rango máx. 62 días). */
export const MAX_RANGE_DAYS = 62;

/**
 * Ventana horaria visible por defecto (solo visual, NO es un horario de atención: el backend no impone ninguno
 * y está pendiente de validación del consultorio). Se amplía sola si hay citas fuera de ella y el usuario puede
 * mostrar las 24 horas.
 */
const DEFAULT_VISIBLE_START = 7;
const DEFAULT_VISIBLE_END = 20;

interface DayGroup {
  key: string;
  label: string;
  rows: (AppointmentRowView & { id: string })[];
}

interface Summary {
  a: AppointmentResponse;
  range: string;
  day: string;
  status: string;
  tone: ReturnType<typeof statusTone>;
  response: PatientResponse | null;
  reminder: string | null;
  movable: boolean;
}

const DATE_KEY = /^\d{4}-\d{2}-\d{2}$/;
const LIST_DAYS = 13;

/** Lo que la Agenda guarda en su dirección para conservarlo al volver de una cita. `null` = valor inicial. */
type AgendaParams = Record<'vista' | 'fecha' | 'desde' | 'hasta' | 'estado' | 'respuesta' | 'canceladas' | 'horas', string | null>;

/**
 * Agenda con vistas de calendario: Día y Semana (cuadrícula horaria), Mes y Lista. Crear desde un espacio libre,
 * abrir un resumen sin salir del calendario y reprogramar arrastrando/redimensionando; toda reprogramación pasa
 * por el endpoint de reprogramación (motivo obligatorio) y, si el backend la rechaza, el bloque queda donde estaba.
 */
@Component({
  selector: 'app-agenda-page',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    ReactiveFormsModule,
    RouterLink,
    IconComponent,
    SheetComponent,
    StateMessageComponent,
    StatusBadgeComponent,
    StickyActionsComponent,
    AppointmentRowComponent,
    FilterBarComponent,
    CalendarGridComponent,
    CalendarMonthComponent,
  ],
  templateUrl: './agenda.page.html',
  styleUrl: './agenda.page.scss',
})
export class AgendaPage implements OnInit {
  private readonly api = inject(AgendaApi);
  private readonly session = inject(SessionService);
  private readonly clinicTz = inject(ClinicTimezone);
  private readonly router = inject(Router);
  private readonly route = inject(ActivatedRoute);
  private readonly fb = inject(FormBuilder);
  private readonly destroyRef = inject(DestroyRef);

  /**
   * Estado en la dirección, enlazado por la ruta: ?vista=dia|semana|mes|lista&fecha=yyyy-MM-dd&desde=&hasta=
   * &estado=CONFIRMADA&respuesta=rechazo&canceladas=1|0&horas=24. Solo aparece lo que difiere del valor inicial.
   */
  readonly vista = input<string | undefined>(undefined);
  readonly fecha = input<string | undefined>(undefined);
  readonly desde = input<string | undefined>(undefined);
  readonly hasta = input<string | undefined>(undefined);
  readonly estado = input<string | undefined>(undefined);
  readonly respuesta = input<string | undefined>(undefined);
  readonly canceladas = input<string | undefined>(undefined);
  readonly horas = input<string | undefined>(undefined);

  protected readonly tz = this.clinicTz.zone;
  protected readonly view = signal<AgendaView>('dia');
  protected readonly date = signal(todayKey(this.clinicTz.zone()));
  protected readonly listFrom = signal(todayKey(this.clinicTz.zone()));
  protected readonly listTo = signal(addDays(todayKey(this.clinicTz.zone()), LIST_DAYS));
  protected readonly status = signal<'loading' | 'ready' | 'error'>('loading');
  protected readonly loadError = signal('');
  protected readonly rangeError = signal('');
  protected readonly items = signal<AppointmentResponse[]>([]);
  protected readonly notice = signal('');
  protected readonly statusFilter = signal<AgendaFilters['status']>(null);
  protected readonly responseFilter = signal<AgendaFilters['response']>(null);
  /** Elección expresa sobre canceladas y reprogramadas; `null` = lo habitual de la vista. */
  private readonly releasedChoice = signal<boolean | null>(null);
  protected readonly statusOptions = STATUS_OPTIONS;
  protected readonly responseOptions = RESPONSE_OPTIONS;
  /** Minuto al que se desplaza la cuadrícula al cargar: la hora actual si el día de hoy está a la vista. */
  protected readonly scrollMin = signal<number | null>(null);
  protected readonly full24 = signal(false);
  /** Pantalla angosta (< 768 px): sin vista Semana; se prioriza Día y Lista. */
  protected readonly compact = signal(false);
  protected readonly now = signal(new Date());
  protected readonly summary = signal<Summary | null>(null);
  protected readonly resched = signal<{ a: AppointmentResponse; fromRange: string } | null>(null);
  protected readonly reschedError = signal('');
  protected readonly reschedBusy = signal(false);

  protected readonly reschedForm = this.fb.nonNullable.group({
    date: ['', [Validators.required]],
    time: ['', [Validators.required]],
    duration: [30, [Validators.required, Validators.min(5), Validators.max(480)]],
    reason: ['', [Validators.required, Validators.minLength(5), Validators.maxLength(300)]],
  });

  protected readonly canWrite = computed(() => {
    this.session.user();
    return this.session.hasPermission('appointment:write');
  });

  protected readonly views = computed<{ id: AgendaView; label: string }[]>(() => {
    const all: { id: AgendaView; label: string }[] = [
      { id: 'dia', label: 'Día' },
      { id: 'semana', label: 'Semana' },
      { id: 'mes', label: 'Mes' },
      { id: 'lista', label: 'Lista' },
    ];
    return this.compact() ? all.filter((v) => v.id !== 'semana') : all;
  });

  private seq = 0;
  private loadedFrom = '';

  protected readonly today = computed(() => todayKey(this.tz(), this.now()));
  protected readonly nowMin = computed(() => minutesOfDay(this.now(), this.tz()));
  protected readonly isToday = computed(() => this.date() === this.today());
  protected readonly isGrid = computed(() => this.view() === 'dia' || this.view() === 'semana');

  protected readonly heading = computed(() => {
    switch (this.view()) {
      case 'semana': {
        const start = weekStart(this.date());
        return `Semana del ${formatDayLong(start)} al ${formatDayLong(addDays(start, 6))}`;
      }
      case 'mes':
        return formatMonthLong(this.date());
      default:
        return formatDayLong(this.date()) + (this.isToday() ? ' (hoy)' : '');
    }
  });

  /** En el calendario una cita cancelada taparía a la que ocupa ahora su horario; la Lista las muestra. */
  private readonly releasedDefault = computed(() => this.view() === 'lista');
  protected readonly showReleased = computed(() => this.releasedChoice() ?? this.releasedDefault());
  protected readonly activeFilters = computed(
    () => (this.statusFilter() ? 1 : 0) + (this.responseFilter() ? 1 : 0) + (this.showReleased() === this.releasedDefault() ? 0 : 1),
  );
  private readonly filtered = computed(() =>
    applyFilters(this.items(), { status: this.statusFilter(), response: this.responseFilter(), showReleased: this.showReleased() }),
  );
  /** Citas que se muestran en cualquiera de las vistas. */
  protected readonly shown = computed(() => this.filtered().shown);

  /** Total que corresponde a lo que se ve. En Mes no cuenta los días de los meses vecinos. */
  protected readonly countText = computed(() => {
    const month = this.date().slice(0, 7);
    const inScope = (a: AppointmentResponse) => this.view() !== 'mes' || dayKey(a.startsAt, this.tz()).startsWith(month);
    const scoped = this.items().filter(inScope);
    const { released } = applyFilters(scoped, { status: this.statusFilter(), response: this.responseFilter(), showReleased: this.showReleased() });
    const shown = this.shown().filter(inScope).length;
    const filtering = this.statusFilter() || this.responseFilter();
    const count = filtering ? `${shown} de ${scoped.length} citas` : shown === 1 ? '1 cita' : `${shown} citas`;
    return released > 0 ? `${count} · ${released === 1 ? '1 cancelada o reprogramada' : `${released} canceladas o reprogramadas`} sin mostrar` : count;
  });

  private readonly params = computed<AgendaParams>(() => {
    const today = this.today();
    const choice = this.releasedChoice();
    return {
      vista: this.view() === 'dia' ? null : this.view(),
      fecha: this.date() === today ? null : this.date(),
      desde: this.listFrom() === today ? null : this.listFrom(),
      hasta: this.listTo() === addDays(today, LIST_DAYS) ? null : this.listTo(),
      estado: this.statusFilter(),
      respuesta: this.responseFilter(),
      canceladas: choice === null ? null : choice ? '1' : '0',
      horas: this.full24() ? '24' : null,
    };
  });

  protected readonly gridDays = computed(() => {
    if (this.view() === 'semana') {
      const start = weekStart(this.date());
      return Array.from({ length: 7 }, (_, i) => addDays(start, i));
    }
    return [this.date()];
  });
  protected readonly monthDays = computed(() => monthGridDays(this.date()));

  /** Ventana horaria: 07–20 por defecto (visual), ampliada si hay citas fuera, o 0–24 a pedido. */
  protected readonly hours = computed(() => {
    if (this.full24()) {
      return { start: 0, end: 24 };
    }
    let start = DEFAULT_VISIBLE_START;
    let end = DEFAULT_VISIBLE_END;
    for (const a of this.shown()) {
      start = Math.min(start, Math.floor(minutesOfDay(a.startsAt, this.tz()) / 60));
      const endMin = minutesOfDay(new Date(new Date(a.endsAt).getTime() - 1), this.tz()) + 1;
      end = Math.max(end, Math.min(24, Math.ceil(endMin / 60)));
    }
    return { start, end };
  });

  protected readonly groups = computed<DayGroup[]>(() => {
    const byDay = new Map<string, DayGroup['rows']>();
    for (const a of [...this.shown()].sort((x, y) => Date.parse(x.startsAt) - Date.parse(y.startsAt))) {
      const key = dayKey(a.startsAt, this.tz());
      const row = { id: a.id, ...appointmentRow(a, this.tz()), response: patientResponse(a) };
      byDay.set(key, [...(byDay.get(key) ?? []), row]);
    }
    return [...byDay.entries()]
      .sort(([a], [b]) => a.localeCompare(b))
      .map(([key, rows]) => ({ key, label: formatDayLong(key), rows }));
  });

  constructor() {
    // Recarga al conocerse la zona del consultorio (la primera ejecución hace la carga inicial).
    effect(() => {
      this.tz();
      untracked(() => this.load());
    });
    // Estado → dirección: reemplaza la entrada del historial para que «Atrás» no recorra cada filtro.
    effect(() => {
      const params = this.params();
      untracked(() => {
        if (!this.sameAsUrl(params)) {
          void this.router.navigate([], { relativeTo: this.route, queryParams: params, queryParamsHandling: 'merge', replaceUrl: true });
        }
      });
    });
    // Dirección → estado: por ejemplo, pulsar «Agenda» en el menú estando ya en ella vuelve al día de hoy.
    effect(() => {
      this.urlParams();
      untracked(() => {
        if (!this.initialized || this.sameAsUrl(this.params())) {
          return;
        }
        const before = JSON.stringify(this.params());
        this.applyUrl();
        if (JSON.stringify(this.params()) !== before) {
          this.load();
        }
      });
    });
  }

  ngOnInit(): void {
    this.clinicTz.load();
    if (typeof window !== 'undefined' && typeof window.matchMedia === 'function') {
      const mq = window.matchMedia('(max-width: 767px)');
      const apply = () => {
        this.compact.set(mq.matches);
        if (mq.matches && this.view() === 'semana') {
          this.setView('dia');
        }
      };
      apply();
      mq.addEventListener('change', apply);
      this.destroyRef.onDestroy(() => mq.removeEventListener('change', apply));
    }
    const timer = setInterval(() => this.now.set(new Date()), 60_000);
    this.destroyRef.onDestroy(() => clearInterval(timer));

    this.applyUrl();
    this.initialized = true;
  }

  private initialized = false;

  private urlParams(): AgendaParams {
    const value = (v: string | undefined) => v || null;
    return {
      vista: value(this.vista()),
      fecha: value(this.fecha()),
      desde: value(this.desde()),
      hasta: value(this.hasta()),
      estado: value(this.estado()),
      respuesta: value(this.respuesta()),
      canceladas: value(this.canceladas()),
      horas: value(this.horas()),
    };
  }

  private sameAsUrl(params: AgendaParams): boolean {
    const url = this.urlParams();
    return (Object.keys(url) as (keyof AgendaParams)[]).every((k) => url[k] === params[k]);
  }

  /** Un valor ausente o no válido equivale al inicial. */
  private applyUrl(): void {
    const url = this.urlParams();
    const today = this.today();
    const day = (value: string | null, fallback: string) => (value && DATE_KEY.test(value) ? value : fallback);
    const view = this.views().find((v) => v.id === url.vista)?.id ?? 'dia';
    this.view.set(view);
    this.date.set(day(url.fecha, today));
    this.listFrom.set(day(url.desde, today));
    this.listTo.set(day(url.hasta, addDays(today, LIST_DAYS)));
    this.statusFilter.set(parseStatus(url.estado ?? undefined));
    this.responseFilter.set(parseResponse(url.respuesta ?? undefined));
    this.releasedChoice.set(url.canceladas === '1' ? true : url.canceladas === '0' ? false : null);
    this.full24.set(url.horas === '24');
  }

  protected onStatus(value: string): void {
    this.statusFilter.set(parseStatus(value));
  }

  protected onResponse(value: string): void {
    this.responseFilter.set(parseResponse(value));
  }

  protected onReleased(show: boolean): void {
    this.releasedChoice.set(show === this.releasedDefault() ? null : show);
  }

  protected clearFilters(): void {
    this.statusFilter.set(null);
    this.responseFilter.set(null);
    this.releasedChoice.set(null);
  }

  protected setView(view: AgendaView): void {
    this.view.set(view);
    this.load();
  }

  protected goToday(): void {
    this.date.set(todayKey(this.tz()));
    this.load();
  }

  protected shift(direction: -1 | 1): void {
    this.date.update((d) => {
      switch (this.view()) {
        case 'semana':
          return addDays(d, direction * 7);
        case 'mes':
          return addMonths(d, direction);
        default:
          return addDays(d, direction);
      }
    });
    this.load();
  }

  protected shiftLabel(direction: -1 | 1): string {
    const unit = { dia: 'Día', semana: 'Semana', mes: 'Mes', lista: 'Día' }[this.view()];
    return direction === -1 ? `${unit} anterior` : `${unit} siguiente`;
  }

  protected onDate(value: string): void {
    if (value) {
      this.date.set(value);
      this.load();
    }
  }

  protected openDay(key: string): void {
    this.date.set(key);
    this.setView('dia');
  }

  protected onListFrom(value: string): void {
    if (value) {
      this.listFrom.set(value);
      this.load();
    }
  }

  protected onListTo(value: string): void {
    if (value) {
      this.listTo.set(value);
      this.load();
    }
  }

  /** Rango [desde, hasta) en días calendario según la vista. */
  private range(): { from: string; toExclusive: string } {
    switch (this.view()) {
      case 'semana': {
        const start = weekStart(this.date());
        return { from: start, toExclusive: addDays(start, 7) };
      }
      case 'mes': {
        const days = monthGridDays(this.date());
        return { from: days[0], toExclusive: addDays(days[41], 1) };
      }
      case 'lista':
        return { from: this.listFrom(), toExclusive: addDays(this.listTo(), 1) };
      default:
        return { from: this.date(), toExclusive: addDays(this.date(), 1) };
    }
  }

  protected load(force = false): void {
    const { from, toExclusive } = this.range();
    this.rangeError.set('');
    if (this.view() === 'lista') {
      const days = daysBetween(from, toExclusive);
      if (days < 1) {
        this.rangeError.set('La fecha final debe ser igual o posterior a la inicial.');
        return;
      }
      if (days > MAX_RANGE_DAYS) {
        this.rangeError.set(`El rango máximo es de ${MAX_RANGE_DAYS} días.`);
        return;
      }
    }
    const key = `${this.view()}|${from}|${toExclusive}|${this.tz()}`;
    if (!force && key === this.loadedFrom && this.status() === 'ready') {
      return; // cambiar de día dentro de la misma semana no recarga
    }
    this.loadedFrom = key;
    const mine = ++this.seq;
    this.status.set('loading');
    const range = utcRange(from, toExclusive, this.tz());
    this.api.list(range).subscribe({
      next: (list) => {
        if (mine !== this.seq) {
          return;
        }
        this.items.set(list);
        this.scrollMin.set(this.isGrid() && this.gridDays().includes(this.today()) ? Math.max(0, this.nowMin() - 60) : null);
        this.status.set('ready');
      },
      error: (e) => {
        if (mine !== this.seq) {
          return;
        }
        this.loadedFrom = '';
        this.loadError.set(errorMessage(e, 'No se pudo cargar la agenda.'));
        this.status.set('error');
      },
    });
  }

  protected retry(): void {
    this.load(true);
  }

  // ---- Crear desde la cuadrícula ----

  protected createAt(slot: SlotSelection): void {
    const queryParams: Record<string, string | number> = { fecha: slot.date, hora: slot.time };
    if (slot.durationMinutes) {
      queryParams['duracion'] = slot.durationMinutes;
    }
    void this.router.navigate(['/agenda/nueva'], { queryParams });
  }

  // ---- Resumen sin salir del calendario ----

  protected openSummary(a: AppointmentResponse): void {
    this.notice.set('');
    this.summary.set({
      a,
      range: formatTimeRange(a.startsAt, a.endsAt, this.tz()),
      day: formatDayLong(dayKey(a.startsAt, this.tz())),
      status: statusLabel(a.status),
      tone: statusTone(a.status),
      response: patientResponse(a),
      reminder: a.reminder ? REMINDER_LABELS[a.reminder.status] : null,
      movable: this.canWrite() && isMovable(a.status),
    });
  }

  protected closeSummary(): void {
    this.summary.set(null);
  }

  // ---- Reprogramación (arrastre, redimensión o formulario del resumen) ----

  /** Propuesta de arrastre/redimensión: abre la confirmación; nada cambia hasta que el backend la acepte. */
  protected proposeMove(m: MoveRequest): void {
    this.openReschedule(m.appointment, m.date, m.time, m.durationMinutes);
  }

  protected openReschedule(a: AppointmentResponse, date?: string, time?: string, duration?: number): void {
    const start = dayKey(a.startsAt, this.tz());
    const startTime = new Intl.DateTimeFormat('es-CO', { hour: '2-digit', minute: '2-digit', hourCycle: 'h23', timeZone: this.tz() }).format(
      new Date(a.startsAt),
    );
    this.reschedError.set('');
    this.reschedForm.reset({
      date: date ?? start,
      time: time ?? startTime,
      duration: duration ?? a.durationMinutes,
      reason: '',
    });
    this.resched.set({ a, fromRange: `${formatDayLong(start)}, ${formatTimeRange(a.startsAt, a.endsAt, this.tz())}` });
    this.summary.set(null);
  }

  protected closeReschedule(): void {
    if (!this.reschedBusy()) {
      this.resched.set(null);
    }
  }

  protected submitReschedule(): void {
    const target = this.resched();
    if (!target || this.reschedBusy()) {
      return;
    }
    if (this.reschedForm.invalid) {
      this.reschedForm.markAllAsTouched();
      return;
    }
    const v = this.reschedForm.getRawValue();
    this.reschedBusy.set(true);
    this.reschedError.set('');
    this.api
      .reschedule(target.a.id, {
        startsAt: zonedToUtcIso(v.date, v.time, this.tz()),
        durationMinutes: v.duration,
        reason: v.reason.trim(),
      })
      .subscribe({
        next: () => {
          this.reschedBusy.set(false);
          this.resched.set(null);
          this.notice.set('Cita reprogramada correctamente.');
          this.load(true);
        },
        error: (e) => {
          this.reschedBusy.set(false);
          this.reschedError.set(
            errorMessage(e, 'No se pudo reprogramar la cita. Se conserva el horario anterior.') +
              ' La cita sigue en su horario anterior.',
          );
        },
      });
  }

  protected reschedInvalid(name: 'date' | 'time' | 'duration' | 'reason'): boolean {
    const c = this.reschedForm.controls[name];
    return c.touched && c.invalid;
  }
}
