import { HttpClient } from '@angular/common/http';
import { ChangeDetectionStrategy, Component, OnInit, inject, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule } from '@angular/forms';
import { StateMessageComponent } from '../../shared/ui/state-message.component';
import { errorMessage } from '../../shared/util/http-errors';
import { OpeningHours, OpeningRange } from '../agenda/opening-hours';

const DAYS = ['Lunes', 'Martes', 'Miércoles', 'Jueves', 'Viernes', 'Sábado', 'Domingo'];
const INCOMPLETE = 'Completa la hora de inicio y la de cierre de cada franja.';

/** Weekly opening hours (RF-004): up to two ranges per day. A day left empty is closed. */
@Component({
  selector: 'sn-clinic-hours',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [ReactiveFormsModule, StateMessageComponent],
  template: `
    <section aria-labelledby="hours-title">
      <h2 id="hours-title">Horario de atención</h2>
      <p class="sn-hint">Un día sin horas queda como cerrado. La agenda avisa cuando una cita queda fuera de este horario.</p>
      @switch (status()) {
        @case ('loading') { <sn-state kind="loading" message="Cargando el horario…" /> }
        @case ('error') { <sn-state kind="error" [message]="loadError()" (retry)="load()" /> }
        @default {
          @if (saved()) { <div class="sn-alert sn-alert--ok" role="status">Horario guardado.</div> }
          @if (saveError(); as text) { <div class="sn-alert" role="alert">{{ text }}</div> }
          <form class="hours" [formGroup]="form" (ngSubmit)="save()" novalidate>
            <div formArrayName="days" class="hours">
            @for (day of days; track day; let i = $index) {
              <fieldset class="sn-fieldset" [formGroupName]="i">
                <legend>{{ day }}</legend>
                <div class="hours__row">
                  @for (f of inputs; track f.name) {
                    <div class="sn-field">
                      <label [for]="'hours-' + i + '-' + f.name">{{ f.label }}</label>
                      <input type="time" [id]="'hours-' + i + '-' + f.name" [formControlName]="f.name" />
                    </div>
                  }
                </div>
              </fieldset>
            }
            </div>
            <button type="submit" class="sn-btn sn-btn--ghost" [disabled]="saving()">{{ saving() ? 'Guardando…' : 'Guardar horario' }}</button>
          </form>
        }
      }
    </section>
  `,
  styles: `
    .hours { display: grid; gap: var(--sn-space-3); max-width: 40rem; }
    .hours__row { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: var(--sn-space-2); }
    @media (min-width: 768px) { .hours__row { grid-template-columns: repeat(4, minmax(0, 1fr)); } }
  `,
})
export class ClinicHoursComponent implements OnInit {
  private readonly http = inject(HttpClient);
  private readonly fb = inject(FormBuilder).nonNullable;

  protected readonly days = DAYS;
  protected readonly inputs = [
    { name: 'from1', label: 'Desde' },
    { name: 'to1', label: 'Hasta' },
    { name: 'from2', label: 'Segunda franja, desde' },
    { name: 'to2', label: 'Segunda franja, hasta' },
  ] as const;

  protected readonly form = this.fb.group({
    days: this.fb.array(DAYS.map(() => this.fb.group({ from1: '', to1: '', from2: '', to2: '' }))),
  });
  protected readonly status = signal<'loading' | 'ready' | 'error'>('loading');
  protected readonly loadError = signal('');
  protected readonly saving = signal(false);
  protected readonly saved = signal(false);
  protected readonly saveError = signal<string | null>(null);

  /** Read by the page to warn before leaving with unsaved hours. */
  readonly dirty = () => this.form.dirty;

  ngOnInit(): void {
    this.load();
  }

  protected load(): void {
    this.status.set('loading');
    this.http.get<OpeningHours>('/api/clinic/hours').subscribe({
      next: (hours) => {
        this.show(hours.ranges);
        this.status.set('ready');
      },
      error: (e) => {
        this.loadError.set(errorMessage(e, 'No se pudo cargar el horario.'));
        this.status.set('error');
      },
    });
  }

  protected save(): void {
    if (this.saving()) return;
    this.saved.set(false);
    this.saveError.set(null);
    const ranges: OpeningRange[] = [];
    for (const [i, day] of this.form.getRawValue().days.entries()) {
      for (const [opensAt, closesAt] of [[day.from1, day.to1], [day.from2, day.to2]]) {
        if (!opensAt && !closesAt) continue;
        if (!opensAt || !closesAt) {
          this.saveError.set(INCOMPLETE);
          return;
        }
        ranges.push({ weekday: i + 1, opensAt, closesAt });
      }
    }
    this.saving.set(true);
    this.http.put<OpeningHours>('/api/clinic/hours', { ranges }).subscribe({
      next: (hours) => {
        this.show(hours.ranges);
        this.saving.set(false);
        this.saved.set(true);
      },
      error: (e) => {
        this.saving.set(false);
        this.saveError.set(errorMessage(e, 'No se pudo guardar el horario.'));
      },
    });
  }

  private show(ranges: OpeningRange[]): void {
    this.form.reset({
      days: DAYS.map((_, i) => {
        const [first, second] = ranges.filter((r) => r.weekday === i + 1);
        return { from1: first?.opensAt ?? '', to1: first?.closesAt ?? '', from2: second?.opensAt ?? '', to2: second?.closesAt ?? '' };
      }),
    });
  }
}
