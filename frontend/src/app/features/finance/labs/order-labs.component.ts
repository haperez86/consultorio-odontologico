import { ChangeDetectionStrategy, Component, DestroyRef, OnInit, computed, inject, input, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { whileOpen } from '../../../core/navigation/while-open';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { SessionService } from '../../../core/auth/session.service';
import { SheetComponent } from '../../../shared/ui/sheet.component';
import { StateMessageComponent } from '../../../shared/ui/state-message.component';
import { StickyActionsComponent } from '../../../shared/ui/sticky-actions.component';
import { formatDate } from '../../../shared/util/format';
import { errorMessage } from '../../../shared/util/http-errors';
import { formatMoney, isPositiveAmount, toApiAmount } from '../../../shared/util/money';
import { FinanceApi } from '../finance-api.service';
import { LabOrderView, Laboratory } from '../finance-costs.models';
import { OrderItemView } from '../finance.models';

/**
 * Trabajos de laboratorio de una orden. Los costos de laboratorio NUNCA se muestran a quien no tenga `finance:lab:read`
 * (CA-44, CA-54): sin ese permiso el componente no consulta ni pinta cifras. «Asociar laboratorio» exige `finance:lab:write`.
 */
@Component({
  selector: 'app-order-labs',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [ReactiveFormsModule, RouterLink, SheetComponent, StateMessageComponent, StickyActionsComponent],
  styleUrls: ['../account/patient-account.page.scss', '../finance.shared.scss'],
  template: `
    @if (canRead() || canWrite()) {
      <section class="sn-card sn-card--flat sn-section" aria-labelledby="ord-labs-title" data-test="order-labs">
        <h2 id="ord-labs-title">Laboratorio</h2>
        @if (canRead()) {
          @switch (status()) {
            @case ('loading') { <sn-state kind="loading" message="Cargando trabajos de laboratorio…" /> }
            @case ('error') { <sn-state kind="error" [message]="loadError()" (retry)="load()" /> }
            @default {
              @if (jobs().length === 0) {
                <p class="sn-hint">Esta orden no tiene trabajos de laboratorio asociados.</p>
              } @else {
                <ul class="fin-list">
                  @for (j of jobs(); track j.id) {
                    <li class="fin-row" data-test="order-lab-row">
                      <div class="fin-row__main">
                        <a [routerLink]="['/finanzas/laboratorios', j.laboratory.id]"><strong>{{ j.laboratory.label }}</strong></a>
                      </div>
                      <dl class="fin-row__nums">
                        <div><dt>Solicitado</dt><dd>{{ formatDate(j.dates.requestedOn) }}</dd></div>
                        <div><dt>Recibido</dt><dd>{{ formatDate(j.dates.receivedOn) }}</dd></div>
                        <div><dt>Entregado</dt><dd>{{ formatDate(j.dates.deliveredOn) }}</dd></div>
                        <div><dt>Costo vigente</dt><dd>{{ formatMoney(j.cost) }}</dd></div>
                        <div><dt>Pagado</dt><dd>{{ formatMoney(j.paid) }}</dd></div>
                      </dl>
                    </li>
                  }
                </ul>
              }
            }
          }
        } @else {
          <p class="sn-hint">Los costos de laboratorio solo los ve quien tiene permiso para ello.</p>
        }
        @if (canWrite()) {
          <div class="sn-row-actions"><button type="button" class="sn-btn sn-btn--ghost" (click)="openLink()">Asociar laboratorio</button></div>
        }
      </section>
    }

    @if (linkOpen()) {
      <sn-sheet heading="Asociar laboratorio" (closed)="linkOpen.set(false)">
        @if (linkError(); as text) { <div class="sn-alert" role="alert">{{ text }}</div> }
        <form [formGroup]="form" (ngSubmit)="save()" novalidate>
          <div class="sn-field">
            <label for="ol-lab">Laboratorio</label>
            <select id="ol-lab" formControlName="laboratoryId" [attr.aria-invalid]="submitted() && form.controls.laboratoryId.invalid ? 'true' : null">
              <option value="">Selecciona…</option>
              @for (l of activeLabs(); track l.id) { <option [value]="l.id">{{ l.name }}</option> }
            </select>
            @if (submitted() && form.controls.laboratoryId.invalid) { <p class="sn-error">Selecciona un laboratorio.</p> }
            @if (labsLoaded() && activeLabs().length === 0) { <p class="sn-hint">No hay laboratorios activos registrados.</p> }
          </div>
          @if (items().length > 1) {
            <div class="sn-field">
              <label for="ol-item">Ítem de la orden (opcional)</label>
              <select id="ol-item" formControlName="workOrderItemId">
                <option value="">Toda la orden</option>
                @for (i of items(); track i.id) { <option [value]="i.id">{{ i.description }}</option> }
              </select>
            </div>
          }
          <div class="sn-field">
            <label for="ol-date">Fecha de solicitud (opcional)</label>
            <input id="ol-date" type="date" formControlName="requestedOn" />
          </div>
          @if (canRead()) {
            <div class="sn-field">
              <label for="ol-cost">Costo acordado (opcional, COP)</label>
              <input id="ol-cost" type="text" inputmode="decimal" autocomplete="off" formControlName="agreedCost"
                [attr.aria-invalid]="costInvalid() ? 'true' : null" />
              @if (costInvalid()) { <p class="sn-error">Indica un valor mayor que cero, con hasta 2 decimales.</p> }
            </div>
          }
          <div class="sn-field">
            <label for="ol-note">Nota (opcional)</label>
            <textarea id="ol-note" formControlName="note" maxlength="300" rows="2"></textarea>
          </div>
          <sn-sticky-actions>
            <button type="button" class="sn-btn sn-btn--ghost" (click)="linkOpen.set(false)">Cancelar</button>
            <button type="submit" class="sn-btn sn-btn--gold" [disabled]="saving()">{{ saving() ? 'Guardando…' : 'Asociar' }}</button>
          </sn-sticky-actions>
        </form>
      </sn-sheet>
    }
  `,
})
export class OrderLabsComponent implements OnInit {
  private readonly destroyRef = inject(DestroyRef);
  private readonly api = inject(FinanceApi);
  private readonly session = inject(SessionService);
  private readonly fb = inject(FormBuilder);

  readonly orderId = input.required<string>();
  readonly items = input<OrderItemView[]>([]);

  protected readonly formatMoney = formatMoney;
  protected readonly formatDate = formatDate;
  protected readonly canRead = computed(() => {
    this.session.user();
    return this.session.hasPermission('finance:lab:read');
  });
  protected readonly canWrite = computed(() => {
    this.session.user();
    return this.session.hasPermission('finance:lab:write');
  });

  protected readonly status = signal<'loading' | 'ready' | 'error'>('loading');
  protected readonly loadError = signal('');
  protected readonly jobs = signal<LabOrderView[]>([]);

  protected readonly linkOpen = signal(false);
  protected readonly labs = signal<Laboratory[]>([]);
  protected readonly labsLoaded = signal(false);
  protected readonly activeLabs = computed(() => this.labs().filter((l) => l.active));
  protected readonly saving = signal(false);
  protected readonly submitted = signal(false);
  protected readonly linkError = signal<string | null>(null);
  protected readonly form = this.fb.nonNullable.group({
    laboratoryId: ['', [Validators.required]],
    workOrderItemId: '',
    requestedOn: '',
    agreedCost: '',
    note: ['', [Validators.maxLength(300)]],
  });

  ngOnInit(): void {
    if (this.canRead()) {
      this.load();
    }
  }

  protected load(): void {
    this.status.set('loading');
    this.api.labOrders({ workOrderId: this.orderId() }).pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: (jobs) => {
        this.jobs.set(jobs);
        this.status.set('ready');
      },
      error: (e) => {
        this.loadError.set(errorMessage(e, 'No se pudieron cargar los trabajos de laboratorio.'));
        this.status.set('error');
      },
    });
  }

  protected openLink(): void {
    this.form.reset({ laboratoryId: '', workOrderItemId: '', requestedOn: '', agreedCost: '', note: '' });
    this.submitted.set(false);
    this.linkError.set(null);
    this.linkOpen.set(true);
    this.api.laboratories().subscribe({
      next: (l) => {
        this.labs.set(l);
        this.labsLoaded.set(true);
      },
      error: (e) => this.linkError.set(errorMessage(e, 'No se pudieron cargar los laboratorios.')),
    });
  }

  protected costInvalid(): boolean {
    const v = this.form.controls.agreedCost.value.trim();
    return this.submitted() && v !== '' && !isPositiveAmount(v);
  }

  protected save(): void {
    this.submitted.set(true);
    const v = this.form.getRawValue();
    if (this.form.controls.laboratoryId.invalid || this.costInvalid() || this.saving()) {
      return;
    }
    this.saving.set(true);
    this.linkError.set(null);
    this.api
      .createLabOrder({
        workOrderId: this.orderId(),
        laboratoryId: v.laboratoryId,
        workOrderItemId: v.workOrderItemId || null,
        requestedOn: v.requestedOn || null,
        // El costo solo se captura (y por tanto se envía) si la persona puede ver costos.
        agreedCost: this.canRead() && v.agreedCost.trim() ? toApiAmount(v.agreedCost) : null,
        note: v.note.trim() || null,
      })
      .pipe(whileOpen(this.destroyRef))
      .subscribe({
        next: () => {
          this.saving.set(false);
          this.linkOpen.set(false);
          if (this.canRead()) {
            this.load();
          }
        },
        error: (e) => {
          this.saving.set(false);
          this.linkError.set(errorMessage(e, 'No se pudo asociar el laboratorio.'));
        },
      });
  }
}
