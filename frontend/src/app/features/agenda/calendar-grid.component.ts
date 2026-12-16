import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  computed,
  input,
  output,
  effect,
  inject,
  signal,
  viewChildren,
} from '@angular/core';
import { AppointmentResponse, statusLabel, statusTone } from './agenda.models';
import { formatTime, formatWeekday, dayOfMonth, minutesToTime } from './agenda-dates';
import { layoutDay } from './calendar-layout';

/** Granularidad de arrastre y selección (minutos). */
export const SNAP_MINUTES = 15;
/** Duración mínima al redimensionar (el backend admite desde 5 min). */
const MIN_DURATION = 15;
/** Estados que admiten reprogramación (el backend solo la permite desde estos). */
const MOVABLE = new Set(['PENDIENTE_CONFIRMACION', 'CONFIRMADA']);

export interface SlotSelection {
  date: string;
  time: string;
  /** null cuando fue un clic simple: la duración la define el servicio. */
  durationMinutes: number | null;
}

export interface MoveRequest {
  appointment: AppointmentResponse;
  date: string;
  time: string;
  durationMinutes: number;
}

interface DragState {
  kind: 'move' | 'resize';
  appointment: AppointmentResponse;
  originDay: string;
  originStart: number;
  originDuration: number;
  startX: number;
  startY: number;
  active: boolean;
  day: string;
  startMin: number;
  duration: number;
}

interface SelectState {
  day: string;
  anchor: number;
  startMin: number;
  endMin: number;
  moved: boolean;
}

export function isMovable(status: string): boolean {
  return MOVABLE.has(status);
}

/**
 * Cuadrícula horaria estilo calendario para una o varias columnas de día (vista Día y Semana).
 * Presentacional: no llama a la API; emite intenciones (crear, abrir, mover) que resuelve la página.
 * El arrastre y la redimensión solo funcionan con ratón/lápiz (en pantallas táctiles se desplaza la página
 * y la reprogramación se hace desde el resumen de la cita).
 */
@Component({
  selector: 'app-calendar-grid',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div
      class="cal"
      role="grid"
      aria-label="Calendario de citas"
      [style.--cols]="days().length"
      [style.--hour-h.px]="hourHeight()"
      [class.cal--week]="days().length > 1"
      (keydown.escape)="cancelInteraction()"
    >
      <div class="cal__head" role="row">
        <div class="cal__corner" aria-hidden="true"></div>
        @for (d of columns(); track d.key) {
          <div class="cal__dayhead" role="columnheader" [class.is-today]="d.today">
            <button type="button" class="cal__daybtn" (click)="dayOpen.emit(d.key)" [attr.aria-label]="d.label">
              <span class="cal__wd">{{ d.weekday }}</span>
              <span class="cal__dom">{{ d.dom }}</span>
            </button>
          </div>
        }
      </div>

      <div class="cal__body" role="row" [style.height.px]="bodyHeight()">
        <div class="cal__times" aria-hidden="true">
          @for (h of hourMarks(); track h.min) {
            <span class="cal__time" [style.top.px]="h.top">{{ h.label }}</span>
          }
        </div>

        @for (d of columns(); track d.key; let i = $index) {
          <div
            #col
            class="cal__col"
            [class.is-today]="d.today"
            [attr.data-day]="d.key"
            role="gridcell"
            [attr.aria-label]="'Espacio libre del ' + d.label"
            (pointerdown)="startSelect($event, d.key, col)"
          >
            @if (selection(); as s) {
              @if (s.day === d.key) {
                <div class="cal__sel" [style.top.px]="top(s.startMin)" [style.height.px]="height(s.endMin - s.startMin)">
                  <span>{{ time(s.startMin) }} – {{ time(s.endMin) }}</span>
                </div>
              }
            }

            @for (b of d.blocks; track b.appointment.id) {
              <div
                class="appt"
                role="button"
                tabindex="0"
                [class]="'appt tone-' + tone(b.appointment) + ' st-' + b.appointment.status + (inactive(b.appointment) ? ' is-inactive' : '')"
                [class.is-dragging]="drag()?.appointment?.id === b.appointment.id && drag()?.active"
                [class.is-movable]="canMove(b.appointment)"
                [class.is-short]="b.endMin - b.startMin <= 30"
                [class.is-mid]="b.endMin - b.startMin > 30 && b.endMin - b.startMin <= 50"
                [style.top.px]="top(b.startMin)"
                [style.height.px]="height(b.endMin - b.startMin)"
                [style.left.%]="(b.lane / b.lanes) * 100"
                [style.width.%]="100 / b.lanes"
                [attr.aria-label]="ariaLabel(b.appointment)"
                (pointerdown)="startMove($event, b.appointment, d.key, b.startMin, b.endMin - b.startMin)"
                (keydown.enter)="open.emit(b.appointment)"
                (keydown.space)="$event.preventDefault(); open.emit(b.appointment)"
              >
                <span class="appt__time">{{ range(b.appointment) }}</span>
                <span class="appt__name">{{ b.appointment.patient.firstName }} {{ b.appointment.patient.lastName }}</span>
                <span class="appt__svc">{{ b.appointment.service?.name ?? b.appointment.reason ?? 'Sin motivo' }}</span>
                <span class="appt__state">{{ statusText(b.appointment) }}</span>
                @if (canMove(b.appointment)) {
                  <span
                    class="appt__grip"
                    aria-hidden="true"
                    (pointerdown)="startResize($event, b.appointment, d.key, b.startMin, b.endMin - b.startMin)"
                  ></span>
                }
              </div>
            }

            @if (ghost(); as g) {
              @if (g.day === d.key) {
                <div class="appt appt--ghost" [class]="'appt appt--ghost tone-' + tone(g.appointment)"
                  [style.top.px]="top(g.startMin)" [style.height.px]="height(g.duration)">
                  <span class="appt__time">{{ time(g.startMin) }} – {{ time(g.startMin + g.duration) }}</span>
                  <span class="appt__name">{{ g.appointment.patient.firstName }} {{ g.appointment.patient.lastName }}</span>
                </div>
              }
            }

            @if (d.today && nowTop() !== null) {
              <div class="cal__now" [style.top.px]="nowTop()" aria-hidden="true"><span></span></div>
            }
          </div>
        }
      </div>
    </div>
  `,
  styleUrl: './calendar-grid.component.scss',
})
export class CalendarGridComponent {
  readonly days = input.required<string[]>();
  readonly items = input.required<AppointmentResponse[]>();
  readonly tz = input.required<string>();
  readonly today = input.required<string>();
  /** Minutos desde la medianoche (zona del consultorio) del instante actual, para la línea de "ahora". */
  readonly nowMin = input.required<number>();
  readonly startHour = input(7);
  readonly endHour = input(20);
  readonly canWrite = input(false);
  readonly showInactive = input(false);
  readonly hourHeight = input(64);
  /** Minutos desde la medianoche a los que desplazar la vista al cambiar (null = no desplazar). */
  readonly scrollToMin = input<number | null>(null);

  readonly create = output<SlotSelection>();
  readonly open = output<AppointmentResponse>();
  readonly move = output<MoveRequest>();
  readonly dayOpen = output<string>();

  private readonly colRefs = viewChildren<ElementRef<HTMLElement>>('col');
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);

  constructor() {
    effect(() => {
      const m = this.scrollToMin();
      if (m !== null) {
        const px = this.top(m);
        setTimeout(() => {
          const el = this.host.nativeElement.querySelector('.cal');
          if (el) {
            el.scrollTop = Math.max(0, px - 8);
          }
        });
      }
    });
  }

  protected readonly drag = signal<DragState | null>(null);
  protected readonly selection = signal<SelectState | null>(null);

  protected readonly bodyHeight = computed(() => (this.endHour() - this.startHour()) * this.hourHeight());

  protected readonly hourMarks = computed(() => {
    const marks: { min: number; top: number; label: string }[] = [];
    for (let h = this.startHour(); h < this.endHour(); h++) {
      marks.push({ min: h * 60, top: (h - this.startHour()) * this.hourHeight(), label: minutesToTime(h * 60) });
    }
    return marks;
  });

  protected readonly columns = computed(() => {
    const visible = this.items().filter((a) => this.showInactive() || !this.inactive(a));
    return this.days().map((key) => ({
      key,
      weekday: formatWeekday(key),
      dom: dayOfMonth(key),
      today: key === this.today(),
      label: new Intl.DateTimeFormat('es-CO', { weekday: 'long', day: 'numeric', month: 'long', timeZone: 'UTC' }).format(
        new Date(Date.UTC(+key.slice(0, 4), +key.slice(5, 7) - 1, +key.slice(8, 10), 12)),
      ),
      blocks: layoutDay(visible, key, this.tz()),
    }));
  });

  protected readonly nowTop = computed(() => {
    const m = this.nowMin();
    return m >= this.startHour() * 60 && m <= this.endHour() * 60 ? this.top(m) : null;
  });

  /** Vista previa durante un arrastre/redimensión activo. */
  protected readonly ghost = computed(() => {
    const d = this.drag();
    return d && d.active ? d : null;
  });

  protected top(min: number): number {
    return ((min - this.startHour() * 60) / 60) * this.hourHeight();
  }

  protected height(durationMin: number): number {
    return Math.max((durationMin / 60) * this.hourHeight(), 18);
  }

  protected time(min: number): string {
    return minutesToTime(Math.max(0, Math.min(min, 24 * 60 - 1)));
  }

  protected tone(a: AppointmentResponse): string {
    return statusTone(a.status);
  }

  protected inactive(a: AppointmentResponse): boolean {
    return a.status === 'CANCELADA' || a.status === 'REPROGRAMADA' || a.status === 'NO_ASISTIO';
  }

  protected canMove(a: AppointmentResponse): boolean {
    return this.canWrite() && isMovable(a.status);
  }

  protected statusText(a: AppointmentResponse): string {
    return statusLabel(a.status);
  }

  protected range(a: AppointmentResponse): string {
    return `${formatTime(a.startsAt, this.tz())} – ${formatTime(a.endsAt, this.tz())}`;
  }

  protected ariaLabel(a: AppointmentResponse): string {
    const what = a.service?.name ?? a.reason ?? 'sin motivo';
    return `${this.range(a)}, ${a.patient.firstName} ${a.patient.lastName}, ${what}, ${statusLabel(a.status)}. Abrir resumen.`;
  }

  // ---- Interacciones de puntero (ratón/lápiz) ----

  private minuteAt(clientY: number, col: HTMLElement): number {
    const rect = col.getBoundingClientRect();
    const raw = this.startHour() * 60 + ((clientY - rect.top) / this.hourHeight()) * 60;
    const snapped = Math.floor(raw / SNAP_MINUTES) * SNAP_MINUTES;
    return Math.max(this.startHour() * 60, Math.min(snapped, this.endHour() * 60 - SNAP_MINUTES));
  }

  private dayAtX(clientX: number): string | null {
    for (const ref of this.colRefs()) {
      const r = ref.nativeElement.getBoundingClientRect();
      if (clientX >= r.left && clientX < r.right) {
        return ref.nativeElement.dataset['day'] ?? null;
      }
    }
    return null;
  }

  private listen(onMove: (e: PointerEvent) => void, onUp: (e: PointerEvent) => void): void {
    const up = (e: PointerEvent) => {
      window.removeEventListener('pointermove', onMove);
      window.removeEventListener('pointerup', up);
      window.removeEventListener('pointercancel', cancel);
      onUp(e);
    };
    const cancel = () => {
      window.removeEventListener('pointermove', onMove);
      window.removeEventListener('pointerup', up);
      window.removeEventListener('pointercancel', cancel);
      this.cancelInteraction();
    };
    window.addEventListener('pointermove', onMove);
    window.addEventListener('pointerup', up);
    window.addEventListener('pointercancel', cancel);
  }

  /** Clic o arrastre sobre un espacio libre: selecciona un intervalo para crear una cita. */
  protected startSelect(e: PointerEvent, day: string, col: HTMLElement): void {
    if (!this.canWrite() || e.button !== 0 || e.target !== col) {
      return;
    }
    const anchor = this.minuteAt(e.clientY, col);
    if (e.pointerType === 'touch') {
      // Toque simple: hora tocada, duración del servicio. Solo cuenta si el dedo no se desplazó (si no, es un scroll).
      const sx = e.clientX;
      const sy = e.clientY;
      this.listen(
        () => undefined,
        (ev) => {
          if (Math.hypot(ev.clientX - sx, ev.clientY - sy) < 8) {
            this.create.emit({ date: day, time: minutesToTime(anchor), durationMinutes: null });
          }
        },
      );
      return;
    }
    e.preventDefault();
    this.selection.set({ day, anchor, startMin: anchor, endMin: anchor + SNAP_MINUTES, moved: false });
    this.listen(
      (ev) => {
        const cur = this.minuteAt(ev.clientY, col);
        const lo = Math.min(anchor, cur);
        const hi = Math.max(anchor, cur) + SNAP_MINUTES;
        this.selection.update((s) => (s ? { ...s, startMin: lo, endMin: hi, moved: hi - lo > SNAP_MINUTES } : s));
      },
      () => {
        const s = this.selection();
        this.selection.set(null);
        if (s) {
          this.create.emit({
            date: s.day,
            time: minutesToTime(s.startMin),
            durationMinutes: s.moved ? s.endMin - s.startMin : null,
          });
        }
      },
    );
  }

  /** Pulsar un bloque: clic abre el resumen; arrastrar (solo estados reprogramables) propone un nuevo horario. */
  protected startMove(e: PointerEvent, a: AppointmentResponse, day: string, startMin: number, duration: number): void {
    if (e.button !== 0) {
      return;
    }
    const movable = this.canMove(a) && e.pointerType !== 'touch';
    const state: DragState = {
      kind: 'move',
      appointment: a,
      originDay: day,
      originStart: startMin,
      originDuration: duration,
      startX: e.clientX,
      startY: e.clientY,
      active: false,
      day,
      startMin,
      duration,
    };
    this.drag.set(state);
    this.listen(
      (ev) => {
        const s = this.drag();
        if (!s) {
          return;
        }
        const dx = ev.clientX - s.startX;
        const dy = ev.clientY - s.startY;
        if (!s.active && (!movable || Math.hypot(dx, dy) < 5)) {
          return;
        }
        const deltaMin = Math.round(((dy / this.hourHeight()) * 60) / SNAP_MINUTES) * SNAP_MINUTES;
        const startMinNew = Math.max(
          this.startHour() * 60,
          Math.min(s.originStart + deltaMin, this.endHour() * 60 - s.originDuration),
        );
        this.drag.set({ ...s, active: true, day: this.dayAtX(ev.clientX) ?? s.day, startMin: startMinNew });
      },
      () => this.finish(),
    );
  }

  protected startResize(e: PointerEvent, a: AppointmentResponse, day: string, startMin: number, duration: number): void {
    if (e.button !== 0 || e.pointerType === 'touch') {
      return;
    }
    e.stopPropagation();
    e.preventDefault();
    this.drag.set({
      kind: 'resize',
      appointment: a,
      originDay: day,
      originStart: startMin,
      originDuration: duration,
      startX: e.clientX,
      startY: e.clientY,
      active: true,
      day,
      startMin,
      duration,
    });
    this.listen(
      (ev) => {
        const s = this.drag();
        if (!s) {
          return;
        }
        const deltaMin = Math.round((((ev.clientY - s.startY) / this.hourHeight()) * 60) / SNAP_MINUTES) * SNAP_MINUTES;
        const max = this.endHour() * 60 - s.originStart;
        this.drag.set({ ...s, duration: Math.max(MIN_DURATION, Math.min(s.originDuration + deltaMin, max)) });
      },
      () => this.finish(),
    );
  }

  private finish(): void {
    const s = this.drag();
    this.drag.set(null);
    if (!s) {
      return;
    }
    if (!s.active) {
      this.open.emit(s.appointment);
      return;
    }
    const changed = s.day !== s.originDay || s.startMin !== s.originStart || s.duration !== s.originDuration;
    if (changed) {
      this.move.emit({ appointment: s.appointment, date: s.day, time: minutesToTime(s.startMin), durationMinutes: s.duration });
    }
  }

  protected cancelInteraction(): void {
    this.drag.set(null);
    this.selection.set(null);
  }
}
