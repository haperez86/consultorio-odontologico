import { DestroyRef, ChangeDetectionStrategy, Component, OnInit, computed, effect, inject, input, signal, untracked } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { Router, RouterLink } from '@angular/router';
import { SessionService } from '../../core/auth/session.service';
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
import { AppointmentCardComponent } from './appointment-card.component';
import { AppointmentResponse, REMINDER_LABELS, statusLabel, statusTone } from './agenda.models';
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
  items: AppointmentResponse[];
}

interface Summary {
  a: AppointmentResponse;
  range: string;
  day: string;
  status: string;
  tone: ReturnType<typeof statusTone>;
  reminder: string | null;
  movable: boolean;
}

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
    AppointmentCardComponent,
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
  private readonly fb = inject(FormBuilder);
  private readonly destroyRef = inject(DestroyRef);

  /** Query params opcionales (?vista=dia|semana|mes|lista&fecha=yyyy-MM-dd), enlazados por la ruta. */
  readonly vista = input<string | undefined>(undefined);
  readonly fecha = input<string | undefined>(undefined);

  protected readonly tz = this.clinicTz.zone;
  protected readonly view = signal<AgendaView>('dia');
  protected readonly date = signal(todayKey(this.clinicTz.zone()));
  protected readonly listFrom = signal(todayKey(this.clinicTz.zone()));
  protected readonly listTo = signal(addDays(todayKey(this.clinicTz.zone()), 13));
  protected readonly status = signal<'loading' | 'ready' | 'error'>('loading');
  protected readonly loadError = signal('');
  protected readonly rangeError = signal('');
  protected readonly items = signal<AppointmentResponse[]>([]);
  protected readonly notice = signal('');
  protected readonly showInactive = signal(false);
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
    for (const a of this.items()) {
      if (!this.showInactive() && (a.status === 'CANCELADA' || a.status === 'REPROGRAMADA' || a.status === 'NO_ASISTIO')) {
        continue;
      }
      start = Math.min(start, Math.floor(minutesOfDay(a.startsAt, this.tz()) / 60));
      const endMin = minutesOfDay(new Date(new Date(a.endsAt).getTime() - 1), this.tz()) + 1;
      end = Math.max(end, Math.min(24, Math.ceil(endMin / 60)));
    }
    return { start, end };
  });

  protected readonly groups = computed<DayGroup[]>(() => {
    const byDay = new Map<string, AppointmentResponse[]>();
    for (const a of this.items()) {
      const key = dayKey(a.startsAt, this.tz());
      byDay.set(key, [...(byDay.get(key) ?? []), a]);
    }
    return [...byDay.entries()]
      .sort(([a], [b]) => a.localeCompare(b))
      .map(([key, items]) => ({ key, label: formatDayLong(key), items }));
  });

  constructor() {
    // Recarga al conocerse la zona del consultorio (la primera ejecución hace la carga inicial).
    effect(() => {
      this.tz();
      untracked(() => this.load());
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

    const v = this.vista();
    if (v === 'dia' || v === 'semana' || v === 'mes' || v === 'lista') {
      this.view.set(v === 'semana' && this.compact() ? 'dia' : v);
    }
    const f = this.fecha();
    if (f && /^\d{4}-\d{2}-\d{2}$/.test(f)) {
      this.date.set(f);
    }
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
    const fem = this.view() === 'semana';
    return direction === -1 ? `${unit} ${fem ? 'anterior' : 'anterior'}` : `${unit} ${fem ? 'siguiente' : 'siguiente'}`;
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
