import { ChangeDetectionStrategy, Component, OnInit, computed, inject, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { SessionService } from '../../../core/auth/session.service';
import { IconComponent } from '../../../shared/ui/icon.component';
import { NoticeComponent } from '../../../shared/ui/notice.component';
import { SheetComponent } from '../../../shared/ui/sheet.component';
import { StateMessageComponent } from '../../../shared/ui/state-message.component';
import { StatusBadgeComponent } from '../../../shared/ui/status-badge.component';
import { StickyActionsComponent } from '../../../shared/ui/sticky-actions.component';
import { errorMessage } from '../../../shared/util/http-errors';
import { ServiceResponse } from '../../services/service.models';
import { ServicesApi } from '../../services/services-api.service';
import { RuleCondition, RuleLevel, RuleView, TemplateCatalogEntry } from '../document.models';
import { DocumentsApi } from '../documents-api.service';

export const LEVEL_LABEL: Record<RuleLevel, string> = {
  REQUIRED: 'Obligatorio',
  RECOMMENDED: 'Recomendado',
  OPTIONAL: 'Opcional',
};

export const CONDITION_LABEL: Record<RuleCondition, string> = {
  ANY: 'Siempre',
  MINOR: 'Paciente menor de edad',
  SYSTEMIC_CONDITION: 'Paciente con condición sistémica',
};

/** Reglas por servicio (RF-057/058): qué plantilla corresponde a cada servicio y con qué nivel. */
@Component({
  selector: 'app-rules-page',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [IconComponent, ReactiveFormsModule, RouterLink, NoticeComponent, SheetComponent, StateMessageComponent, StatusBadgeComponent, StickyActionsComponent],
  templateUrl: './rules.page.html',
})
export class RulesPage implements OnInit {
  private readonly api = inject(DocumentsApi);
  private readonly servicesApi = inject(ServicesApi);
  private readonly session = inject(SessionService);
  private readonly fb = inject(FormBuilder);

  protected readonly levels = Object.keys(LEVEL_LABEL) as RuleLevel[];
  protected readonly conditions = Object.keys(CONDITION_LABEL) as RuleCondition[];
  protected readonly levelLabel = LEVEL_LABEL;
  protected readonly conditionLabel = CONDITION_LABEL;

  protected readonly canManage = computed(() => {
    this.session.user();
    return this.session.hasPermission('template:manage');
  });

  protected readonly status = signal<'loading' | 'ready' | 'error'>('loading');
  protected readonly loadError = signal('');
  protected readonly rules = signal<RuleView[]>([]);
  protected readonly message = signal<string | null>(null);
  protected readonly actionError = signal<string | null>(null);
  protected readonly busyId = signal<string | null>(null);

  protected readonly formOpen = signal(false);
  protected readonly saving = signal(false);
  protected readonly formError = signal<string | null>(null);
  protected readonly services = signal<ServiceResponse[]>([]);
  protected readonly templates = signal<TemplateCatalogEntry[]>([]);
  protected readonly optionsLoading = signal(false);

  protected readonly form = this.fb.group({
    serviceId: this.fb.nonNullable.control('ANY'),
    templateId: this.fb.nonNullable.control('', [Validators.required]),
    level: this.fb.nonNullable.control<RuleLevel>('REQUIRED', [Validators.required]),
    condition: this.fb.nonNullable.control<RuleCondition>('ANY', [Validators.required]),
  });

  ngOnInit(): void {
    this.load();
  }

  protected load(): void {
    this.status.set('loading');
    this.api.listRules().subscribe({
      next: (list) => {
        this.rules.set(list);
        this.status.set('ready');
      },
      error: (e) => {
        this.loadError.set(errorMessage(e, 'No se pudieron cargar las reglas por servicio.'));
        this.status.set('error');
      },
    });
  }

  /** Avisos de reglas que hoy no producirían un documento emitible. */
  protected warnings(rule: RuleView): string[] {
    const out: string[] = [];
    if (!rule.templateActive) {
      out.push('La plantilla está inactiva.');
    }
    if (!rule.templateHasCurrentVersion) {
      out.push('La plantilla no tiene versión vigente.');
    }
    return out;
  }

  protected changeLevel(rule: RuleView, level: string): void {
    if (level === rule.level || this.busyId()) {
      return;
    }
    this.act(rule, this.api.updateRule(rule.id, level), 'Nivel actualizado.', 'No se pudo cambiar el nivel de la regla.');
  }

  protected toggle(rule: RuleView): void {
    if (this.busyId()) {
      return;
    }
    this.act(
      rule,
      this.api.setRuleActive(rule.id, !rule.active),
      rule.active ? 'Regla desactivada: ya no se propondrá al emitir documentos.' : 'Regla activada.',
      'No se pudo cambiar el estado de la regla.',
    );
  }

  private act(rule: RuleView, call: ReturnType<DocumentsApi['updateRule']>, ok: string, fail: string): void {
    this.busyId.set(rule.id);
    this.actionError.set(null);
    this.message.set(null);
    call.subscribe({
      next: (updated) => {
        this.busyId.set(null);
        this.rules.update((list) => list.map((r) => (r.id === updated.id ? updated : r)));
        this.message.set(ok);
      },
      error: (e) => {
        this.busyId.set(null);
        this.actionError.set(errorMessage(e, fail));
        // Refresca para que el selector no muestre un valor que el servidor no aceptó.
        this.rules.update((list) => [...list]);
      },
    });
  }

  protected openCreate(): void {
    this.form.reset({ serviceId: 'ANY', templateId: '', level: 'REQUIRED', condition: 'ANY' });
    this.formError.set(null);
    this.formOpen.set(true);
    this.optionsLoading.set(true);
    let pending = 2;
    const done = () => {
      pending -= 1;
      if (pending === 0) {
        this.optionsLoading.set(false);
      }
    };
    this.servicesApi.list(true).subscribe({
      next: (s) => {
        this.services.set(s);
        done();
      },
      error: (e) => {
        this.formError.set(errorMessage(e, 'No se pudo cargar la lista de servicios.'));
        done();
      },
    });
    this.api.catalog().subscribe({
      next: (t) => {
        this.templates.set(t);
        done();
      },
      error: (e) => {
        this.formError.set(errorMessage(e, 'No se pudo cargar el catálogo de plantillas.'));
        done();
      },
    });
  }

  protected closeForm(): void {
    this.formOpen.set(false);
  }

  protected fieldError(name: 'serviceId' | 'templateId'): string | null {
    const c = this.form.controls[name];
    return c.touched && c.invalid ? 'Selecciona una opción.' : null;
  }

  protected create(): void {
    this.form.markAllAsTouched();
    if (this.form.invalid || this.saving()) {
      return;
    }
    const v = this.form.getRawValue();
    this.saving.set(true);
    this.formError.set(null);
    this.api
      .createRule({ serviceId: v.serviceId === 'ANY' ? null : v.serviceId, templateId: v.templateId, level: v.level, condition: v.condition })
      .subscribe({
        next: () => {
          this.saving.set(false);
          this.formOpen.set(false);
          this.message.set('Regla creada.');
          this.load();
        },
        error: (e) => {
          this.saving.set(false);
          this.formError.set(errorMessage(e, 'No se pudo crear la regla.'));
        },
      });
  }
}
