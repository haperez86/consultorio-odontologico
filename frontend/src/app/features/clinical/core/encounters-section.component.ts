import { ChangeDetectionStrategy, Component, DestroyRef, OnChanges, OnInit, SimpleChanges, computed, effect, inject, input, linkedSignal, output, signal, untracked } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { UnsavedChanges } from '../../../core/navigation/unsaved-changes.service';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { PagerComponent } from '../../../shared/ui/pager.component';
import { SheetComponent } from '../../../shared/ui/sheet.component';
import { StateMessageComponent } from '../../../shared/ui/state-message.component';
import { StatusBadgeComponent } from '../../../shared/ui/status-badge.component';
import { StickyActionsComponent } from '../../../shared/ui/sticky-actions.component';
import { UnsavedChangesComponent } from '../../../shared/ui/unsaved-changes.component';
import { formatDateTime } from '../../../shared/util/format';
import { ClinicalRecordApi } from '../clinical-record.api';
import { AppointmentOption, EncounterSummary, PageResponse } from '../clinical-record.models';
import { clinicalError, isUncertain, writeFailure } from './clinical-errors';
import { ClinicalWrite, ClinicalWrites } from './clinical-writes.service';
import { EncounterPanelComponent } from './encounter-panel.component';

const PAGE_SIZE = 10;

/** Encounters list (most recent first), open-encounter flow and the detail/"Atención en curso" panel. */
@Component({
  selector: 'sn-encounters-section',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    ReactiveFormsModule,
    PagerComponent,
    SheetComponent,
    StateMessageComponent,
    StatusBadgeComponent,
    StickyActionsComponent,
    EncounterPanelComponent,
    UnsavedChangesComponent,
  ],
  template: `
    <!-- Cada atención tiene su propio panel: pasar de una a otra no conserva textos ni diálogos. -->
    @for (sel of selection(); track sel) {
      <sn-encounter-panel
        [patientId]="patientId()"
        [encounterId]="sel"
        [canWrite]="canWrite()"
        [canClose]="canClose()"
        [userId]="userId()"
        (changed)="changed.emit()"
        (back)="backToList()"
      />
    } @empty {
      <section class="sn-card sn-card--flat sn-section" aria-labelledby="enc-list-title">
        <div class="sn-page-head">
          <h2 id="enc-list-title">Atenciones</h2>
          @if (canWrite() && !openEncounter()) {
            <button type="button" class="sn-btn sn-btn--gold sn-btn--sm" (click)="openForm()">Abrir atención</button>
          }
        </div>
        @if (openEncounter(); as oe) {
          <div class="sn-notice" role="status">
            <strong>Hay una atención en curso</strong> iniciada {{ formatDateTime(oe.startedAt) }} por {{ oe.professional.displayName }}.
            <button type="button" class="sn-btn sn-btn--ghost sn-btn--sm" (click)="select(oe.id)">Continuar atención</button>
          </div>
        }
        @switch (status()) {
          @case ('loading') { <sn-state kind="loading" message="Cargando atenciones…" /> }
          @case ('error') { <sn-state kind="error" [message]="loadError()" (retry)="load()" /> }
          @default {
            @if (page()?.items?.length) {
              <ul class="list">
                @for (e of page()!.items; track e.id) {
                  <li class="sn-item-card">
                    <h3>{{ formatDateTime(e.startedAt) }}</h3>
                    <p class="sn-prewrap">{{ e.reason }}</p>
                    <p class="sn-hint">{{ e.professional.displayName }}</p>
                    <p>
                      @if (e.status === 'OPEN') { <sn-status-badge label="En curso" tone="warn" /> }
                      @else { <sn-status-badge label="Cerrada" tone="ok" /> }
                    </p>
                    <div class="sn-item-card__actions">
                      <button type="button" class="sn-btn sn-btn--ghost sn-btn--sm" (click)="select(e.id)">
                        {{ e.status === 'OPEN' ? 'Continuar' : 'Ver detalle' }}
                      </button>
                    </div>
                  </li>
                }
              </ul>
              @if (page()!.totalPages > 1) {
                <sn-pager [page]="page()!.page" [totalPages]="page()!.totalPages" (pageChange)="go($event)" />
              }
            } @else {
              <sn-state kind="empty" message="Aún no hay atenciones registradas. Abre una atención para empezar a documentar." />
            }
          }
        }
      </section>
    }

    @if (formOpen()) {
      <sn-sheet heading="Abrir atención" (closed)="closeForm()">
        <p class="sn-hint">Se abrirá una atención a tu nombre; solo puede haber una abierta por paciente.</p>
        @if (formError(); as text) { <div class="sn-alert" role="alert">{{ text }}</div> }
        <form (submit)="$event.preventDefault(); create()" novalidate>
          <div class="sn-field">
            <label for="new-enc-reason">Motivo de la atención (obligatorio)</label>
            <textarea id="new-enc-reason" [formControl]="reason" [readOnly]="busy()" maxlength="500"
              [attr.aria-invalid]="reason.touched && reason.invalid ? 'true' : null"></textarea>
            @if (reason.touched && reason.invalid) { <p class="sn-error">Indica el motivo (hasta 500 caracteres).</p> }
          </div>
          @if (appointments(); as list) {
            @if (list.length === 1) {
              <p class="sn-hint">Se ligará a la cita en atención: {{ appointmentLabel(list[0]) }}.</p>
            } @else if (list.length > 1) {
              <div class="sn-field">
                <label for="new-enc-appointment">Cita que se está atendiendo (obligatorio)</label>
                <select id="new-enc-appointment" [value]="appointmentId() ?? ''" (change)="appointmentId.set($any($event.target).value || null)">
                  <option value="">Elige la cita</option>
                  @for (a of list; track a.id) { <option [value]="a.id">{{ appointmentLabel(a) }}</option> }
                </select>
              </div>
            }
          }
          @if (appointmentsFailed()) {
            <p class="sn-hint">No se pudieron consultar las citas. La atención se abrirá sin ligarla a una cita.</p>
          }
          <sn-sticky-actions>
            <button type="button" class="sn-btn sn-btn--ghost" (click)="closeForm()">Cancelar</button>
            <button type="submit" class="sn-btn sn-btn--gold" [disabled]="busy() || missingAppointment()">{{ busy() ? 'Guardando…' : 'Abrir atención' }}</button>
          </sn-sticky-actions>
        </form>
      </sn-sheet>
    }
    <sn-unsaved-changes [changed]="hasChanges" [saving]="busy()" reported
      message="La atención no se ha abierto. Si sales, se perderá el motivo que escribiste." />
  `,
  styles: `
    .list { display: grid; gap: var(--sn-space-3); list-style: none; margin: 0; padding: 0; }
    @media (min-width: 1024px) { .list { grid-template-columns: repeat(2, minmax(0, 1fr)); } }
  `,
})
export class EncountersSectionComponent implements OnInit, OnChanges {
  private readonly destroyRef = inject(DestroyRef);
  private readonly api = inject(ClinicalRecordApi);
  private readonly unsaved = inject(UnsavedChanges);
  private readonly writes = inject(ClinicalWrites);
  private readonly fb = inject(FormBuilder);

  readonly patientId = input.required<string>();
  readonly canWrite = input(false);
  readonly canClose = input(false);
  readonly userId = input<number | string | null>(null);
  /** The open encounter of the summary (null when none). */
  readonly openEncounter = input<EncounterSummary | null>(null);
  /** Atención abierta según la dirección. */
  readonly encounterId = input<string | null>(null);
  readonly selected = output<string | null>();
  readonly changed = output<void>();

  protected readonly formatDateTime = formatDateTime;
  protected readonly status = signal<'loading' | 'ready' | 'error'>('loading');
  protected readonly loadError = signal('');
  protected readonly page = signal<PageResponse<EncounterSummary> | null>(null);
  private readonly selectedId = linkedSignal(() => this.encounterId());
  protected readonly selection = computed(() => [this.selectedId()].filter((id) => id !== null));
  protected readonly formOpen = signal(false);
  protected readonly formError = signal<string | null>(null);
  protected readonly busy = signal(false);
  protected readonly reason = this.fb.nonNullable.control('', [Validators.required, Validators.maxLength(500)]);
  protected readonly hasChanges = () => this.busy() || (this.formOpen() && this.reason.value.trim() !== '');
  /** Null while they are being read. */
  protected readonly appointments = signal<AppointmentOption[] | null>(null);
  protected readonly appointmentsFailed = signal(false);
  protected readonly appointmentId = signal<string | null>(null);
  /** Still reading them, or several to choose from and none chosen. */
  protected readonly missingAppointment = computed(() => {
    const list = this.appointments();
    return list === null || (list.length > 1 && this.appointmentId() === null);
  });
  private sent: ClinicalWrite<string> | null = null;
  private current = 0;
  private loaded = false;

  constructor() {
    // Back from a notice: the same reason and why the encounter was not opened.
    effect(() => {
      const notice = this.writes.takeResume('encounter', this.patientId());
      if (notice) {
        untracked(() => {
          this.writes.dismiss(notice);
          this.openForm();
          this.reason.setValue(notice.write.context as string);
          this.formError.set(notice.state === 'uncertain' ? writeFailure(null, '') : notice.reason);
        });
      }
    });
    this.writes.settledLate(this.patientId).subscribe(({ write, state }) => {
      if (write.form === 'encounter') {
        if (write === this.sent && state === 'saved') {
          this.formOpen.set(false); // it had been left as unconfirmed
        }
        this.load(true);
      }
    });
  }

  ngOnInit(): void {
    this.loaded = true;
    this.load();
  }

  ngOnChanges(changes: SimpleChanges): void {
    // A change in the summary's open encounter (opened/closed) refreshes the list.
    if (this.loaded && changes['openEncounter'] && !changes['openEncounter'].firstChange) {
      this.load(true);
    }
  }

  protected load(silent = false): void {
    if (!silent) {
      this.status.set('loading');
    }
    this.api.encounters(this.patientId(), this.current, PAGE_SIZE).pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: (p) => {
        this.page.set(p);
        this.status.set('ready');
      },
      error: (e) => {
        this.loadError.set(clinicalError(e, 'No se pudieron cargar las atenciones.'));
        this.status.set('error');
      },
    });
  }

  protected go(page: number): void {
    this.current = page;
    this.load();
  }

  protected select(id: string | null): void {
    this.selectedId.set(id);
    this.selected.emit(id);
  }

  protected backToList(): void {
    this.select(null);
    this.load(true);
  }

  protected openForm(): void {
    this.reason.reset('');
    this.formError.set(null);
    this.formOpen.set(true);
    this.loadAppointments();
  }

  protected appointmentLabel(a: AppointmentOption): string {
    return `${formatDateTime(a.startsAt)}${a.serviceName ? ' · ' + a.serviceName : ''}`;
  }

  private loadAppointments(): void {
    this.appointments.set(null);
    this.appointmentsFailed.set(false);
    this.appointmentId.set(null);
    this.api.appointmentOptions(this.patientId()).pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: (list) => {
        this.appointments.set(list);
        this.appointmentId.set(list.length === 1 ? list[0].id : null);
      },
      error: () => {
        this.appointments.set([]);
        this.appointmentsFailed.set(true);
      },
    });
  }

  protected closeForm(): void {
    this.unsaved.whenCanClose(() => {
      this.writes.detach(this.sent);
      this.sent = null;
      this.busy.set(false);
      this.formOpen.set(false);
    });
  }

  protected create(): void {
    this.reason.markAsTouched();
    if (this.reason.invalid || this.busy() || this.missingAppointment()) {
      return;
    }
    this.busy.set(true);
    this.formError.set(null);
    this.sent = {
      patientId: this.patientId(), section: 'atenciones', form: 'encounter', what: 'apertura de una atención', context: this.reason.value,
    };
    this.api.openEncounter(this.patientId(), this.reason.value.trim(), this.appointmentId()).pipe(this.writes.track(this.sent, this.destroyRef)).subscribe({
      next: (e) => {
        this.busy.set(false);
        this.formOpen.set(false);
        this.select(e.id);
        this.changed.emit();
      },
      error: (err) => {
        this.busy.set(false);
        this.formError.set(writeFailure(err, clinicalError(err, 'No se pudo abrir la atención.')));
        if (isUncertain(err)) {
          this.load(true); // reads only: shows whether it is already there
        }
      },
    });
  }
}
