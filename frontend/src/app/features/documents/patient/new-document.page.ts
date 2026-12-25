import { ChangeDetectionStrategy, Component, DestroyRef, OnInit, computed, inject, input, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { whileOpen } from '../../../core/navigation/while-open';
import { Router, RouterLink } from '@angular/router';
import { catchError, forkJoin, of } from 'rxjs';
import { SessionService } from '../../../core/auth/session.service';
import { IconComponent } from '../../../shared/ui/icon.component';
import { NoticeComponent } from '../../../shared/ui/notice.component';
import { StateMessageComponent } from '../../../shared/ui/state-message.component';
import { StatusBadgeComponent } from '../../../shared/ui/status-badge.component';
import { StickyActionsComponent } from '../../../shared/ui/sticky-actions.component';
import { formatDate } from '../../../shared/util/format';
import { errorMessage } from '../../../shared/util/http-errors';
import { ClinicalRecordApi } from '../../clinical/clinical-record.api';
import { LinkableItem, PlanDetailRef } from '../../clinical/clinical-record.models';
import { writeErrorMessage } from '../../clinical/diagnoses/clinical-errors';
import { PlanItemFormComponent, PlanItemFormValue } from '../../clinical/plans/plan-item-form.component';
import { PlansApi } from '../../clinical/plans/plans.api';
import { PatientResponse, RepresentativeResponse } from '../../patients/patient.models';
import { PatientsApi } from '../../patients/patients-api.service';
import { ServiceResponse } from '../../services/service.models';
import { ServicesApi } from '../../services/services-api.service';
import {
  CLASS_LABEL,
  DocumentSet,
  ParticipantInput,
  ProfessionalStatus,
  ROLE_LABEL,
  SetItem,
  TemplateCatalogEntry,
  TemplateSignerView,
} from '../document.models';
import { DocumentsApi } from '../documents-api.service';
import { DocumentPatientComponent } from './document-patient.component';

const LEVEL_LABEL: Record<string, string> = {
  REQUIRED: 'Requerido',
  RECOMMENDED: 'Recomendado',
  OPTIONAL: 'Opcional',
};

/**
 * Nuevo documento (FL-12): se elige el formato vigente, opcionalmente los servicios (RF-057/058) y los participantes.
 * Los firmantes salen de la plantilla aprobada; la obligatoriedad de un testigo la decide la plantilla, no esta pantalla.
 */
@Component({
  selector: 'app-new-document-page',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [DocumentPatientComponent, IconComponent, NoticeComponent, RouterLink, PlanItemFormComponent, StateMessageComponent, StatusBadgeComponent, StickyActionsComponent],
  template: `
    <p class="back"><a [routerLink]="['/pacientes', id(), 'documentos']"><sn-icon name="arrow-left" /> Volver a los documentos</a></p>
    <div class="sn-page-head">
      <div class="sn-page-head__title">
        <h1>Nuevo documento</h1>
        @if (patient(); as p) {
          <app-document-patient [patientId]="p.id" [patient]="p" />
          @if (p.minor) { <p class="sn-hint">Menor de edad: necesita un representante legal registrado.</p> }
        }
      </div>
    </div>

    @switch (status()) {
      @case ('loading') {
        <sn-state kind="loading" message="Cargando formatos y datos del paciente…" />
      }
      @case ('error') {
        <sn-state kind="error" [message]="loadError()" (retry)="load()" />
      }
      @default {
        @if (formError(); as text) {
          <div class="sn-feedback">
            <sn-notice tone="danger" class="sn-alert" role="alert"><p>{{ text }}</p><button snAction type="button" class="sn-btn sn-btn--text sn-btn--sm" (click)="formError.set(null)">Cerrar aviso</button></sn-notice>
          </div>
        }

        <form class="sn-form-page" (submit)="$event.preventDefault(); submit()" novalidate>
          @if (services().length > 0) {
            <section class="sn-card sn-card--flat sn-section" aria-labelledby="svc-title">
              <h2 id="svc-title">Servicios (opcional)</h2>
              <p class="sn-hint">
                Si indicas los servicios, solo podrás emitir los formatos que les corresponden según las reglas del consultorio.
              </p>
              <div class="sn-chips" role="group" aria-labelledby="svc-title">
                @for (s of services(); track s.id) {
                  <label class="sn-chip">
                    <input type="checkbox" [checked]="serviceIds().includes(s.id)" (change)="toggleService(s.id)" />
                    {{ s.name }}
                  </label>
                }
              </div>
              @if (set(); as ds) {
                @if (ds.systemicCondition) {
                  <p class="sn-notice">Condición sistémica registrada: {{ ds.systemicCondition }}.</p>
                }
              }
            </section>
          }

          @if (planItems().length > 0 || itemRequired() || canRegister()) {
            <section class="sn-card sn-card--flat sn-section" aria-labelledby="item-title">
              <h2 id="item-title">Procedimiento del plan de tratamiento{{ itemRequired() ? '' : ' (opcional)' }}</h2>
              @if (itemRequired()) {
                <p class="sn-notice" role="status" data-testid="item-required">Este formato requiere un procedimiento del plan de tratamiento.</p>
              } @else {
                <p class="sn-hint">
                  Si lo vinculas, el formato podrá sugerir la arcada según el diente del procedimiento. La sugerencia nunca se marca sola:
                  el odontólogo debe confirmarla.
                </p>
              }
              @if (planItems().length > 0) {
                <label class="sn-field">
                  <span>Procedimiento{{ itemRequired() ? ' (obligatorio)' : '' }}</span>
                  <select
                    data-testid="plan-item"
                    [attr.aria-required]="itemRequired()"
                    [value]="selectedItemId() ?? ''"
                    (change)="selectItem($any($event.target).value)"
                  >
                    <option value="">{{ itemRequired() ? 'Selecciona un procedimiento…' : 'Sin vincular' }}</option>
                    @for (i of planItems(); track i.id) {
                      <option [value]="i.id" [selected]="i.id === selectedItemId()">{{ i.label }}</option>
                    }
                  </select>
                </label>
              } @else if (plansLoaded()) {
                <p class="sn-hint" data-testid="no-items">El paciente no tiene procedimientos abiertos en un plan de tratamiento.</p>
              }
              @if (canRegister()) {
                <button type="button" class="sn-btn sn-btn--ghost" data-testid="register-item" (click)="openRegister()">Registrar procedimiento</button>
              } @else if (itemRequired() && planItems().length === 0) {
                <p class="sn-hint">Solo un odontólogo con acceso clínico puede registrar el procedimiento en el plan.</p>
              }
            </section>
          }

          <section class="sn-card sn-card--flat sn-section" aria-labelledby="tpl-title">
            <fieldset class="sn-fieldset">
              <legend id="tpl-title"><h2>Formato</h2></legend>
              @if (offered().length === 0) {
                <sn-state kind="empty" message="No hay formatos vigentes para emitir con esos servicios." />
              }
              @for (t of offered(); track t.templateId) {
                <label class="tpl" [class.tpl--on]="templateId() === t.templateId" [class.tpl--off]="!t.issuable">
                  <input
                    type="radio"
                    name="template"
                    [value]="t.templateId"
                    [checked]="templateId() === t.templateId"
                    [disabled]="!t.issuable"
                    (change)="selectTemplate(t.templateId)"
                  />
                  <span class="tpl__body">
                    <strong>{{ t.name }}</strong>
                    <span class="sn-hint">{{ classLabel(t.docClass) }}@if (t.currentVersionNo) { · versión {{ t.currentVersionNo }} }</span>
                    @if (t.level) {
                      <sn-status-badge [label]="levelLabel(t.level)" [tone]="t.level === 'REQUIRED' ? 'warn' : 'muted'" />
                    }
                    @if (t.blockedReason) {
                      <span class="sn-error">{{ t.blockedReason }}</span>
                    }
                    @if (t.needsConfirmation) {
                      <span class="sn-hint">Este formato aplica por una condición sistémica que aún no consta en la anamnesis: confirma con el paciente.</span>
                    }
                  </span>
                </label>
              }
            </fieldset>
          </section>

          @if (templateId()) {
            <section class="sn-card sn-card--flat sn-section" aria-labelledby="part-title">
              <h2 id="part-title">Quién firma</h2>
              @if (signersStatus() === 'loading') {
                <sn-state kind="loading" message="Cargando los firmantes del formato…" />
              } @else if (signersStatus() === 'error') {
                <sn-state kind="error" [message]="signersError()" (retry)="selectTemplate(templateId()!)" />
              } @else {
                <ul class="plain">
                  @for (s of signers(); track s.role) {
                    <li>
                      <strong>{{ roleLabel(s.role) }}</strong>
                      <sn-status-badge [label]="s.required ? 'Obligatorio' : 'Opcional'" [tone]="s.required ? 'warn' : 'muted'" />
                      @switch (s.role) {
                        @case ('PATIENT') {
                          <span class="sn-hint"> {{ patient()?.firstName }} {{ patient()?.lastName }}</span>
                        }
                        @case ('WITNESS') {
                          @if (!s.required) {
                            <label class="sn-check">
                              <input type="checkbox" [checked]="includeWitness()" (change)="includeWitness.set(!includeWitness())" />
                              Incluir testigo
                            </label>
                          }
                          @if (s.required || includeWitness()) {
                            <div class="sn-field">
                              <label for="w-name">Nombre completo del testigo</label>
                              <input id="w-name" type="text" autocomplete="off" [value]="witnessName()" (input)="witnessName.set($any($event.target).value)" />
                            </div>
                            <div class="sn-form-grid">
                              <div class="sn-field">
                                <label for="w-type">Tipo de documento</label>
                                <input id="w-type" type="text" autocomplete="off" [value]="witnessDocType()" (input)="witnessDocType.set($any($event.target).value)" />
                              </div>
                              <div class="sn-field">
                                <label for="w-num">Número de documento</label>
                                <input id="w-num" type="text" autocomplete="off" [value]="witnessDocNumber()" (input)="witnessDocNumber.set($any($event.target).value)" />
                              </div>
                            </div>
                          }
                        }
                        @default {
                          <span class="sn-hint"> {{ userName() }}</span>
                          @if (!canSign()) {
                            <span class="sn-error"> Tu usuario no puede firmar como profesional.</span>
                          }
                          @if (professional(); as pro) {
                            @if (!pro.verified) {
                              <p class="sn-notice" role="alert">
                                <strong>Falta el perfil profesional.</strong> {{ pro.message }}
                                No se puede crear el documento hasta que esté verificado.
                              </p>
                            }
                          }
                        }
                      }
                    </li>
                  }
                  @if (patient()?.minor) {
                    <li>
                      <strong>{{ roleLabel('LEGAL_REPRESENTATIVE') }}</strong>
                      <sn-status-badge label="Obligatorio" tone="warn" />
                      @if (representatives().length === 0) {
                        <p class="sn-notice" role="alert">
                          El paciente es menor y no tiene representante activo.
                          <a class="sn-link" [routerLink]="['/pacientes', id()]">Registrarlo en la ficha</a>
                        </p>
                      } @else {
                        @if (!hasValidRepresentative()) {
                          <p class="sn-notice" role="alert" data-testid="no-valid-rep">
                            Ningún representante tiene la representación vigente. No se puede crear el documento.
                            <a class="sn-link" [routerLink]="['/pacientes', id()]">Actualizar su vigencia o registrar otro representante en la ficha</a>
                          </p>
                        }
                        <div class="sn-field">
                          <label for="rep">Representante que firma</label>
                          <select id="rep" [value]="representativeId() ?? ''" (change)="representativeId.set($any($event.target).value || null)">
                            <option value="">Selecciona…</option>
                            @for (r of representatives(); track r.id) {
                              <option [value]="r.id" [disabled]="repReason(r) !== null">
                                {{ r.fullName }} ({{ r.relationship }}){{ repReason(r) ? ' — ' + repReason(r) : '' }}
                              </option>
                            }
                          </select>
                        </div>
                        <ul class="reps" aria-label="Vigencia de los representantes">
                          @for (r of representatives(); track r.id) {
                            <li>
                              <span>{{ r.fullName }}:</span>
                              <sn-status-badge [label]="repReason(r) ?? 'Vigente'" [tone]="repReason(r) ? 'danger' : 'ok'" />
                              @if (r.validFrom || r.validUntil) {
                                <span class="sn-hint">{{ formatDate(r.validFrom) }} a {{ r.validUntil ? formatDate(r.validUntil) : 'sin fecha de fin' }}</span>
                              }
                            </li>
                          }
                        </ul>
                      }
                    </li>
                  }
                </ul>
              }
            </section>
          }

          <sn-sticky-actions>
            <a class="sn-btn sn-btn--ghost" [routerLink]="['/pacientes', id(), 'documentos']">Cancelar</a>
            <button type="submit" class="sn-btn sn-btn--gold" [disabled]="!canSubmit() || busy()">
              {{ busy() ? 'Creando…' : 'Crear borrador' }}
            </button>
          </sn-sticky-actions>
        </form>

        @if (registering()) {
          <sn-plan-item-form
            heading="Registrar procedimiento"
            submitLabel="Guardar procedimiento"
            [planTitleRequired]="!openPlanId()"
            [saving]="registerBusy()"
            [error]="registerError()"
            (save)="registerItem($event)"
            (closed)="registering.set(false)"
          />
        }
      }
    }
  `,
  styles: `
    .back { margin: 0 0 var(--sn-space-1); }
    .tpl { display: flex; gap: var(--sn-space-3); align-items: flex-start; min-height: 3.25rem; padding: var(--sn-space-3); cursor: pointer; }
    .tpl + .tpl { border-top: 1px solid var(--sn-border); }
    .tpl--on { background: var(--sn-gold-soft); box-shadow: inset 3px 0 0 var(--sn-gold); }
    .tpl--off { opacity: 0.65; cursor: not-allowed; }
    .tpl input { margin-top: 0.3rem; inline-size: 1.25rem; block-size: 1.25rem; flex-shrink: 0; }
    .tpl__body { display: grid; justify-items: start; gap: var(--sn-space-1); min-width: 0; overflow-wrap: anywhere; }
    .plain { list-style: none; margin: 0; padding: 0; display: grid; gap: var(--sn-space-4); }
    .plain > li > sn-status-badge { margin-inline: var(--sn-space-2); }
    .reps { list-style: none; margin: var(--sn-space-2) 0 0; padding: 0; display: grid; gap: var(--sn-space-1); }
    .reps li { display: flex; flex-wrap: wrap; gap: var(--sn-space-1); align-items: center; }
    .sn-fieldset { border: 0; padding: 0; margin: 0; min-width: 0; }
    /* Service filter chips are tappable controls: keep the 44 px touch target outside desktop-with-pointer. */
    .sn-chips .sn-chip { min-height: 44px; }
    @media (min-width: 1024px) and (pointer: fine) {
      .sn-chips .sn-chip { min-height: 2rem; }
    }
  `,
})
export class NewDocumentPage implements OnInit {
  private readonly destroyRef = inject(DestroyRef);
  private readonly api = inject(DocumentsApi);
  private readonly patientsApi = inject(PatientsApi);
  private readonly servicesApi = inject(ServicesApi);
  private readonly session = inject(SessionService);
  private readonly router = inject(Router);
  private readonly clinicalApi = inject(ClinicalRecordApi);
  private readonly plansApi = inject(PlansApi);

  readonly id = input.required<string>();
  /** Query param opcional: procedimiento del plan a preseleccionar (desde el bloque «Documentos» del Plan). */
  readonly treatmentItemId = input<string | undefined>(undefined);

  protected readonly status = signal<'loading' | 'ready' | 'error'>('loading');
  protected readonly loadError = signal('');
  protected readonly formError = signal<string | null>(null);
  protected readonly busy = signal(false);

  protected readonly patient = signal<PatientResponse | null>(null);
  protected readonly catalog = signal<TemplateCatalogEntry[]>([]);
  protected readonly services = signal<ServiceResponse[]>([]);
  protected readonly representatives = signal<RepresentativeResponse[]>([]);
  protected readonly serviceIds = signal<string[]>([]);
  /** Open plan items of the patient (empty when the user cannot read the clinical record). */
  protected readonly planItems = signal<LinkableItem[]>([]);
  protected readonly selectedItemId = signal<string | null>(null);
  /** True once the patient's plans were read; without it we cannot know whether a plan already exists. */
  protected readonly plansLoaded = signal(false);
  /** Plan PROPUESTO/EN_CURSO donde se agrega el procedimiento nuevo; null = habrá que crear uno. */
  protected readonly openPlanId = signal<string | null>(null);
  protected readonly registering = signal(false);
  protected readonly registerBusy = signal(false);
  protected readonly registerError = signal<string | null>(null);
  protected readonly set = signal<DocumentSet | null>(null);
  protected readonly templateId = signal<string | null>(null);
  protected readonly signers = signal<TemplateSignerView[]>([]);
  protected readonly signersStatus = signal<'idle' | 'loading' | 'ready' | 'error'>('idle');
  protected readonly signersError = signal('');
  protected readonly includeWitness = signal(false);
  protected readonly witnessName = signal('');
  protected readonly witnessDocType = signal('');
  protected readonly witnessDocNumber = signal('');
  protected readonly representativeId = signal<string | null>(null);

  protected readonly formatDate = formatDate;

  /**
   * Visual aid only (the backend decides): why a representative cannot sign today, using the browser's local date.
   * Returns null when the representative looks valid.
   */
  protected repReason(r: RepresentativeResponse): string | null {
    if (!r.active) {
      return 'Inactiva';
    }
    const now = new Date();
    const today = `${now.getFullYear()}-${String(now.getMonth() + 1).padStart(2, '0')}-${String(now.getDate()).padStart(2, '0')}`;
    if (r.validFrom && r.validFrom.slice(0, 10) > today) {
      return `Aún no vigente (desde ${formatDate(r.validFrom)})`;
    }
    if (r.validUntil && r.validUntil.slice(0, 10) < today) {
      return `Vencida el ${formatDate(r.validUntil)}`;
    }
    return null;
  }

  protected readonly hasValidRepresentative = computed(() => this.representatives().some((r) => this.repReason(r) === null));

  protected readonly userName = computed(() => this.session.user()?.displayName ?? '');
  protected readonly canSign = computed(() => {
    this.session.user();
    return this.session.hasPermission('document:sign');
  });

  /** Formatos que se ofrecen: el conjunto resuelto por servicios, o todo el catálogo vigente. */
  protected readonly offered = computed<
    (Pick<SetItem, 'templateId' | 'name' | 'docClass' | 'currentVersionNo' | 'issuable' | 'blockedReason' | 'needsConfirmation'> & {
      level: string | null;
      itemRequired?: boolean;
    })[]
  >(() => {
    const ds = this.set();
    if (this.serviceIds().length > 0 && ds) {
      return ds.items.map((i) => ({ ...i }));
    }
    return this.catalog()
      .filter((t) => t.active && t.currentVersionId)
      .map((t) => ({
        templateId: t.id,
        name: t.name,
        docClass: t.docClass,
        currentVersionNo: t.currentVersionNo,
        issuable: true,
        blockedReason: null,
        needsConfirmation: false,
        level: null,
        linkScope: t.linkScope,
        itemRequired: t.itemRequired === true,
      }));
  });

  protected readonly professional = signal<ProfessionalStatus | null>(null);

  /** The chosen template type requires a treatment plan item (the backend decides and validates it again). */
  protected readonly itemRequired = computed(() => {
    const id = this.templateId();
    return !!id && this.offered().some((t) => t.templateId === id && t.itemRequired === true);
  });

  /** UX only: registering a procedure is a plan write (dentist); the backend enforces it. */
  protected readonly canRegister = computed(() => {
    this.session.user();
    return this.plansLoaded() && this.session.hasPermission('clinical:write');
  });

  protected readonly canSubmit = computed(() => {
    if (!this.templateId() || this.signersStatus() !== 'ready') {
      return false;
    }
    if (this.itemRequired() && !this.selectedItemId()) {
      return false;
    }
    const needsWitness = this.signers().find((s) => s.role === 'WITNESS');
    if (needsWitness && (needsWitness.required || this.includeWitness()) && !this.witnessName().trim()) {
      return false;
    }
    if (this.patient()?.minor) {
      const rep = this.representatives().find((r) => r.id === this.representativeId());
      if (!rep || this.repReason(rep) !== null) {
        return false;
      }
    }
    const professional = this.signers().some((s) => s.role === 'DENTIST' || s.role === 'ORTHODONTIST');
    return !professional || (this.canSign() && this.professional()?.verified !== false);
  });

  protected roleLabel(role: string): string {
    return ROLE_LABEL[role] ?? role;
  }

  protected classLabel(c: string): string {
    return CLASS_LABEL[c] ?? c;
  }

  protected levelLabel(level: string): string {
    return LEVEL_LABEL[level] ?? level;
  }

  ngOnInit(): void {
    this.load();
  }

  protected load(): void {
    this.status.set('loading');
    forkJoin({
      patient: this.patientsApi.get(this.id()),
      catalog: this.api.catalog(),
      services: this.servicesApi.list(true),
      representatives: this.patientsApi.representatives(this.id()),
    }).pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: ({ patient, catalog, services, representatives }) => {
        this.patient.set(patient);
        this.catalog.set(catalog);
        this.services.set(services);
        this.representatives.set(representatives);
        this.status.set('ready');
        this.loadPlanItems();
      },
      error: (err) => {
        this.loadError.set(errorMessage(err, 'No se pudo preparar el nuevo documento.'));
        this.status.set('error');
      },
    });
  }

  /** Plans where a new procedure can be added or linked: PROPUESTO or EN_CURSO (same rule as the backend). */
  private static readonly PLAN_OPEN = ['PROPUESTO', 'EN_CURSO'];
  private static readonly ITEM_OPEN = ['PENDIENTE', 'EN_CURSO'];

  /**
   * Optional: a user without clinical access simply gets no selector; the backend validates the item belongs to the patient.
   * Eligible items need an open item (PENDIENTE/EN_CURSO) AND an open plan (PROPUESTO/EN_CURSO).
   */
  private loadPlanItems(done?: (items: LinkableItem[]) => void): void {
    this.clinicalApi.plans(this.id()).pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      error: () => {
        this.plansLoaded.set(false);
        done?.([]);
      },
      next: (plans) => {
        const open = plans.filter((p) => NewDocumentPage.PLAN_OPEN.includes(p.status));
        this.plansLoaded.set(true);
        this.openPlanId.set((open.find((p) => p.status === 'EN_CURSO') ?? open[0])?.id ?? null);
        if (open.length === 0) {
          this.planItems.set([]);
          this.applyPreselection();
          done?.([]);
          return;
        }
        forkJoin(open.map((p) => this.clinicalApi.plan(this.id(), p.id).pipe(catchError(() => of(null))))).pipe(takeUntilDestroyed(this.destroyRef)).subscribe((details) => {
          const items: LinkableItem[] = [];
          for (const plan of details.filter((d): d is PlanDetailRef => d !== null)) {
            if (!NewDocumentPage.PLAN_OPEN.includes(plan.status)) {
              continue;
            }
            for (const item of plan.items) {
              if (NewDocumentPage.ITEM_OPEN.includes(item.status)) {
                const tooth = item.toothCode ? ` (diente ${item.toothCode})` : '';
                items.push({ id: item.id, label: `${plan.title} · ${item.seq}. ${item.description}${tooth}` });
              }
            }
          }
          this.planItems.set(items);
          this.applyPreselection();
          done?.(items);
        });
      },
    });
  }

  /** Preselects the item from the query param only when it is still eligible; never invents a link. */
  private applyPreselection(): void {
    const wanted = this.treatmentItemId();
    if (wanted && this.selectedItemId() === null && this.planItems().some((i) => i.id === wanted)) {
      this.selectedItemId.set(wanted);
    }
  }

  protected selectItem(itemId: string): void {
    this.selectedItemId.set(itemId || null);
  }

  protected openRegister(): void {
    this.registerError.set(null);
    this.registering.set(true);
  }

  /**
   * Registers a procedure using the plan's own form and API. With an open plan the item is added to it; otherwise the user's
   * plan name creates the plan together with the item. Nothing is created automatically.
   */
  protected registerItem(value: PlanItemFormValue): void {
    if (this.registerBusy()) {
      return;
    }
    const before = new Set(this.planItems().map((i) => i.id));
    const planId = this.openPlanId();
    const request = planId
      ? this.plansApi.addItem(this.id(), planId, value.body)
      : this.plansApi.create(this.id(), { title: value.planTitle ?? '', items: [value.body] });
    this.registerBusy.set(true);
    this.registerError.set(null);
    request.pipe(whileOpen(this.destroyRef)).subscribe({
      next: () => {
        this.registerBusy.set(false);
        this.registering.set(false);
        this.loadPlanItems((items) => {
          const added = items.find((i) => !before.has(i.id));
          if (added) {
            this.selectedItemId.set(added.id);
          }
        });
      },
      error: (err) => {
        this.registerBusy.set(false);
        this.registerError.set(writeErrorMessage(err, 'No se pudo registrar el procedimiento. Inténtalo de nuevo.'));
      },
    });
  }

  protected toggleService(serviceId: string): void {
    const current = this.serviceIds();
    this.serviceIds.set(current.includes(serviceId) ? current.filter((s) => s !== serviceId) : [...current, serviceId]);
    this.templateId.set(null);
    this.signers.set([]);
    this.signersStatus.set('idle');
    this.formError.set(null);
    if (this.serviceIds().length === 0) {
      this.set.set(null);
      return;
    }
    this.api.resolveSet(this.id(), this.serviceIds()).pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: (ds) => this.set.set(ds),
      error: (err) => this.formError.set(errorMessage(err, 'No se pudo calcular el conjunto documental.')),
    });
  }

  /** The official professional profile is needed only when a dentist signs; the backend enforces it again on create/issue. */
  private checkProfessional(needed: boolean): void {
    this.professional.set(null);
    if (!needed) {
      return;
    }
    this.api.professionalStatus().pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: (status) => this.professional.set(status),
      error: () => this.professional.set(null), // unknown: the server still refuses to issue without a verified profile
    });
  }

  protected selectTemplate(templateId: string): void {
    this.templateId.set(templateId);
    this.formError.set(null);
    const entry = this.catalog().find((t) => t.id === templateId);
    const versionId = entry?.currentVersionId ?? this.set()?.items.find((i) => i.templateId === templateId)?.currentVersionId;
    if (!versionId) {
      this.signersStatus.set('error');
      this.signersError.set('El formato no tiene una versión vigente.');
      return;
    }
    this.signersStatus.set('loading');
    this.api.version(templateId, versionId).pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: (detail) => {
        this.signers.set(detail.signers);
        this.signersStatus.set('ready');
        this.checkProfessional(detail.signers.some((s) => s.role === 'DENTIST' || s.role === 'ORTHODONTIST'));
      },
      error: (err) => {
        this.signersError.set(errorMessage(err, 'No se pudieron cargar los firmantes del formato.'));
        this.signersStatus.set('error');
      },
    });
  }

  protected submit(): void {
    const tpl = this.templateId();
    if (!tpl || !this.canSubmit() || this.busy()) {
      return;
    }
    const participants: ParticipantInput[] = [];
    for (const s of this.signers()) {
      if (s.role === 'PATIENT') {
        participants.push({ role: 'PATIENT' });
      } else if (s.role === 'DENTIST' || s.role === 'ORTHODONTIST') {
        participants.push({ role: s.role, userId: String(this.session.user()?.id) });
      } else if (s.role === 'WITNESS' && (s.required || this.includeWitness())) {
        participants.push({
          role: 'WITNESS',
          fullName: this.witnessName().trim(),
          documentType: this.witnessDocType().trim() || null,
          documentNumber: this.witnessDocNumber().trim() || null,
        });
      }
    }
    if (this.patient()?.minor && this.representativeId()) {
      participants.push({ role: 'LEGAL_REPRESENTATIVE', representativeId: this.representativeId() });
    }
    this.busy.set(true);
    this.formError.set(null);
    this.api
      .create({
        patientId: this.id(),
        templateId: tpl,
        serviceIds: this.serviceIds().length > 0 ? this.serviceIds() : null,
        treatmentItemId: this.selectedItemId(),
        documentSetId: null,
        participants,
      })
      .pipe(whileOpen(this.destroyRef))
      .subscribe({
        next: (doc) => {
          this.busy.set(false);
          void this.router.navigate(['/pacientes', this.id(), 'documentos', doc.id], { info: { documentCreated: true } });
        },
        error: (err) => {
          this.busy.set(false);
          this.formError.set(errorMessage(err, 'No se pudo crear el documento.'));
        },
      });
  }
}
