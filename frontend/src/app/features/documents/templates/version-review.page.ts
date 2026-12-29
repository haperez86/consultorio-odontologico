import { ChangeDetectionStrategy, Component, OnInit, computed, inject, signal } from '@angular/core';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { SessionService } from '../../../core/auth/session.service';
import { ImportReviewPanelComponent } from './import-review-panel.component';
import { IconComponent } from '../../../shared/ui/icon.component';
import { NoticeComponent } from '../../../shared/ui/notice.component';
import { SheetComponent } from '../../../shared/ui/sheet.component';
import { StateMessageComponent } from '../../../shared/ui/state-message.component';
import { StatusBadgeComponent } from '../../../shared/ui/status-badge.component';
import { StickyActionsComponent } from '../../../shared/ui/sticky-actions.component';
import { formatDate, formatDateTime } from '../../../shared/util/format';
import { errorMessage } from '../../../shared/util/http-errors';
import {
  FidelityCheck,
  FidelityState,
  FieldInput,
  FieldType,
  ImportReviewView,
  ROLE_LABEL,
  SignerInput,
  SignerRole,
  VersionDetail,
} from '../document.models';
import { DocumentsApi } from '../documents-api.service';
import {
  FIELD_SOURCE_LABEL,
  FIELD_TYPE_LABEL,
  shortHash,
  versionStatusLabel,
  versionStatusTone,
} from './template-labels';

export type SignerDecision = '' | 'required' | 'optional';
export type WorkflowDialog = 'submit' | 'return' | 'approve' | 'deactivate' | 'reactivate';

export interface FieldRow {
  key: string;
  label: string;
  type: FieldType;
  required: boolean;
  source: string;
  optionsText: string;
  anchor: string | null;
}

export interface SignerRow {
  role: SignerRole;
  caption: string | null;
  places: number | null;
  /** Vacío = el revisor aún no decidió. Nunca se preselecciona por defecto. */
  decision: SignerDecision;
}

export const FIDELITY_STATE_VIEW: Record<FidelityState, { label: string; icon: string; tone: 'ok' | 'warn' | 'neutral' }> = {
  PERSISTED: { label: 'Persistido en esta versión', icon: 'check', tone: 'ok' },
  LEGACY: { label: 'Solo en directorio transitorio — no es autónomo', icon: 'alert', tone: 'warn' },
  NONE: { label: 'Sin mapa (formato estructurado)', icon: 'dot', tone: 'neutral' },
};

const CHOICE_TYPES: FieldType[] = ['SINGLE_CHOICE', 'MULTI_CHOICE'];

/**
 * Revisión de una versión de plantilla: campos, firmantes y flujo de aprobación.
 * Los editores solo se habilitan en BORRADOR y con `template:manage`; aprobar exige `template:approve`.
 * Qué firmantes son obligatorios es decisión del odontólogo responsable: nada se preselecciona.
 */
@Component({
  selector: 'app-version-review-page',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [IconComponent, RouterLink, ImportReviewPanelComponent, NoticeComponent, SheetComponent, StateMessageComponent, StatusBadgeComponent, StickyActionsComponent],
  templateUrl: './version-review.page.html',
  styleUrl: './version-review.page.scss',
})
export class VersionReviewPage implements OnInit {
  private readonly api = inject(DocumentsApi);
  private readonly session = inject(SessionService);
  private readonly router = inject(Router);
  private readonly params = inject(ActivatedRoute).snapshot.paramMap;
  protected readonly templateId = this.params.get('id') ?? '';
  protected readonly versionId = this.params.get('versionId') ?? '';

  protected readonly roleLabel = ROLE_LABEL;
  protected readonly typeLabel = FIELD_TYPE_LABEL;
  protected readonly sourceLabel = FIELD_SOURCE_LABEL;
  protected readonly fieldTypes = Object.keys(FIELD_TYPE_LABEL) as FieldType[];
  protected readonly sources = Object.keys(FIELD_SOURCE_LABEL);
  protected readonly formatDate = formatDate;
  protected readonly formatDateTime = formatDateTime;
  protected readonly shortHash = shortHash;
  protected readonly statusLabel = versionStatusLabel;
  protected readonly statusTone = versionStatusTone;

  protected readonly canManage = computed(() => {
    this.session.user();
    return this.session.hasPermission('template:manage');
  });
  protected readonly canApprove = computed(() => {
    this.session.user();
    return this.session.hasPermission('template:approve');
  });

  protected readonly state = signal<'loading' | 'ready' | 'error'>('loading');
  protected readonly loadError = signal('');
  protected readonly detail = signal<VersionDetail | null>(null);
  protected readonly fieldRows = signal<FieldRow[]>([]);
  protected readonly signerRows = signal<SignerRow[]>([]);
  protected readonly dirty = signal(false);
  protected readonly newSignerRole = signal('');
  protected readonly missingRoles = computed(() =>
    (Object.keys(ROLE_LABEL) as SignerRole[]).filter((role) => !this.signerRows().some((r) => r.role === role)),
  );

  protected readonly message = signal<string | null>(null);
  protected readonly actionError = signal<string | null>(null);
  protected readonly busy = signal(false);

  protected readonly dialog = signal<WorkflowDialog | null>(null);
  protected readonly returnReason = signal('');
  protected readonly signersConfirmed = signal(false);
  protected readonly validFrom = signal('');
  protected readonly validUntil = signal('');

  // ---- field map and base PDF panel ----
  protected readonly fidelityView = FIDELITY_STATE_VIEW;
  protected readonly fidelityBusy = signal(false);
  protected readonly fidelityMessage = signal<string | null>(null);
  protected readonly fidelityError = signal<string | null>(null);
  protected readonly fidelityChecks = signal<FidelityCheck[] | null>(null);
  protected readonly fieldMapFile = signal<File | null>(null);
  protected readonly review = signal<ImportReviewView | null>(null);
  protected readonly reviewBusy = signal(false);
  protected readonly reviewError = signal<string | null>(null);
  protected readonly discardedKeys = signal<string[]>([]);
  protected readonly declaredKeys = computed(() => this.fieldRows().map((r) => r.key));
  protected readonly fieldMapLink = computed(() => this.api.fieldMapUrl(this.templateId, this.versionId));
  protected readonly basePdfLink = computed(() => this.api.basePdfUrl(this.templateId, this.versionId));

  protected readonly status = computed(() => this.detail()?.version.status ?? '');
  protected readonly editable = computed(() => this.status() === 'DRAFT' && this.canManage());
  protected readonly undecided = computed(() => this.signerRows().filter((s) => s.decision === '').length);
  protected readonly backLink = computed(() => this.router.url.split('/versiones/')[0] || '/');
  protected readonly originalLink = computed(() => this.api.originalUrl(this.templateId, this.versionId));

  ngOnInit(): void {
    this.load();
  }

  protected load(): void {
    this.state.set('loading');
    this.api.version(this.templateId, this.versionId).subscribe({
      next: (d) => {
        this.apply(d);
        this.state.set('ready');
      },
      error: (e) => {
        this.loadError.set(errorMessage(e, 'No se pudo cargar la versión de la plantilla.'));
        this.state.set('error');
      },
    });
  }

  /** Sincroniza los editores con la respuesta del backend (que es la fuente de verdad). */
  private apply(d: VersionDetail): void {
    this.detail.set(d);
    this.fieldRows.set(
      [...d.fields]
        .sort((a, b) => a.position - b.position)
        .map((f) => ({
          key: f.key,
          label: f.label,
          type: f.type,
          required: f.required,
          source: f.source,
          optionsText: (f.options ?? []).join('\n'),
          anchor: f.anchor,
        })),
    );
    const decided = new Map(d.signers.map((s) => [s.role, s.required] as const));
    const rows: SignerRow[] = [];
    const seen = new Set<SignerRole>();
    for (const s of d.suggestedSigners) {
      if (seen.has(s.role)) {
        continue;
      }
      seen.add(s.role);
      const places = d.suggestedSigners.filter((x) => x.role === s.role).reduce((n, x) => n + x.places, 0);
      rows.push({ role: s.role, caption: s.caption, places, decision: this.decisionOf(decided.get(s.role)) });
    }
    for (const s of [...d.signers].sort((a, b) => a.position - b.position)) {
      if (!seen.has(s.role)) {
        seen.add(s.role);
        rows.push({ role: s.role, caption: null, places: null, decision: this.decisionOf(s.required) });
      }
    }
    this.signerRows.set(rows);
    this.dirty.set(false);
  }

  private decisionOf(required: boolean | undefined): SignerDecision {
    return required === undefined ? '' : required ? 'required' : 'optional';
  }

  // ---- field map and base PDF ----------------------------------------------------------------------------------------

  protected pickFieldMap(event: Event): void {
    const input = event.target as HTMLInputElement;
    this.fieldMapFile.set(input.files?.item(0) ?? null);
    this.fidelityError.set(null);
    this.fidelityMessage.set(null);
  }

  protected async attachFieldMap(): Promise<void> {
    const file = this.fieldMapFile();
    if (!file || this.fidelityBusy() || this.detail()?.fidelity?.frozen || !this.canManage()) {
      return;
    }
    this.fidelityError.set(null);
    this.fidelityMessage.set(null);
    let parsed: unknown;
    try {
      parsed = JSON.parse(await this.readText(file));
    } catch {
      this.fidelityError.set('El archivo no es un JSON válido.');
      return;
    }
    this.fidelityBusy.set(true);
    this.api.attachFieldMap(this.templateId, this.versionId, parsed).subscribe({
      next: (d) => {
        this.fidelityBusy.set(false);
        this.apply(d);
        this.fieldMapFile.set(null);
        this.fidelityChecks.set(null);
        this.fidelityMessage.set('Mapa y PDF base guardados en esta versión.');
      },
      error: (e) => {
        this.fidelityBusy.set(false);
        this.fidelityError.set(errorMessage(e, 'No se pudo adjuntar el mapa de campos.'));
      },
    });
  }

  protected verifyFidelity(): void {
    if (this.fidelityBusy()) {
      return;
    }
    this.fidelityBusy.set(true);
    this.fidelityError.set(null);
    this.fidelityMessage.set(null);
    this.api.verifyFidelity(this.templateId, this.versionId).subscribe({
      next: (r) => {
        this.fidelityBusy.set(false);
        this.fidelityChecks.set(r.checks);
        if (!r.ok) {
          this.fidelityError.set('La verificación de integridad encontró diferencias. Revisa los controles marcados.');
        }
      },
      error: (e) => {
        this.fidelityBusy.set(false);
        this.fidelityError.set(errorMessage(e, 'No se pudo verificar la integridad.'));
      },
    });
  }

  private readText(file: File): Promise<string> {
    return new Promise((resolve, reject) => {
      const reader = new FileReader();
      reader.onload = () => resolve(String(reader.result ?? ''));
      reader.onerror = () => reject(reader.error);
      reader.readAsText(file);
    });
  }

  // ---- editores -----------------------------------------------------------------------------------------------------

  protected isChoice(row: FieldRow): boolean {
    return CHOICE_TYPES.includes(row.type);
  }

  protected updateField(index: number, patch: Partial<FieldRow>): void {
    this.fieldRows.update((rows) => rows.map((r, i) => (i === index ? { ...r, ...patch } : r)));
    this.dirty.set(true);
  }

  /** Lee la revisión del importador (solo lectura, derivada del original). */
  protected loadReview(): void {
    if (this.reviewBusy()) {
      return;
    }
    this.reviewBusy.set(true);
    this.reviewError.set(null);
    this.api.importReview(this.templateId, this.versionId).subscribe({
      next: (r) => {
        this.review.set(r);
        this.reviewBusy.set(false);
      },
      error: (e) => {
        this.reviewError.set(errorMessage(e, 'No se pudo leer la revisión del importador.'));
        this.reviewBusy.set(false);
      },
    });
  }

  /** Quita un campo sugerido del borrador; solo se guarda al pulsar «Guardar campos». El texto del documento no cambia. */
  protected discardField(key: string): void {
    this.fieldRows.update((rows) => rows.filter((r) => r.key !== key));
    this.discardedKeys.update((keys) => [...keys, key]);
    this.dirty.set(true);
    this.message.set('Campo descartado del borrador. Pulsa «Guardar campos» para conservar el cambio.');
  }

  /** For formats where the importer found no signing place: the dentist adds who signs; nothing is preselected. */
  protected addSigner(): void {
    const role = this.newSignerRole() as SignerRole;
    if (!this.missingRoles().includes(role)) {
      return;
    }
    this.signerRows.update((rows) => [...rows, { role, caption: null, places: null, decision: '' }]);
    this.newSignerRole.set('');
    this.dirty.set(true);
  }

  protected removeSigner(index: number): void {
    this.signerRows.update((rows) => rows.filter((_, i) => i !== index));
    this.dirty.set(true);
  }

  protected updateSigner(index: number, decision: string): void {
    this.signerRows.update((rows) => rows.map((r, i) => (i === index ? { ...r, decision: decision as SignerDecision } : r)));
    this.dirty.set(true);
  }

  protected fieldProblem(row: FieldRow): string | null {
    if (!row.label.trim()) {
      return 'Escribe la etiqueta del campo.';
    }
    if (this.isChoice(row) && this.parseOptions(row).length < 2) {
      return 'Indica al menos dos opciones, una por línea.';
    }
    return null;
  }

  private parseOptions(row: FieldRow): string[] {
    return row.optionsText
      .split('\n')
      .map((o) => o.trim())
      .filter((o) => o.length > 0);
  }

  protected saveFields(): void {
    if (!this.editable() || this.busy()) {
      return;
    }
    if (this.fieldRows().some((r) => this.fieldProblem(r))) {
      this.actionError.set('Revisa los campos marcados antes de guardar.');
      return;
    }
    const body: FieldInput[] = this.fieldRows().map((r) => ({
      key: r.key,
      label: r.label.trim(),
      type: r.type,
      required: r.required,
      source: r.source,
      options: this.isChoice(r) ? this.parseOptions(r) : null,
      anchor: r.anchor,
    }));
    this.run(this.api.saveFields(this.templateId, this.versionId, body), 'Campos guardados.', 'No se pudieron guardar los campos.');
  }

  protected saveSigners(): void {
    if (!this.editable() || this.busy()) {
      return;
    }
    const body: SignerInput[] = this.signerRows()
      .filter((s) => s.decision !== '')
      .map((s) => ({ role: s.role, required: s.decision === 'required' }));
    this.run(
      this.api.saveSigners(this.templateId, this.versionId, body),
      'Firmantes guardados.',
      'No se pudieron guardar los firmantes.',
    );
  }

  // ---- flujo de aprobación --------------------------------------------------------------------------------------------

  protected openDialog(kind: WorkflowDialog): void {
    this.actionError.set(null);
    this.returnReason.set('');
    this.signersConfirmed.set(false);
    this.validFrom.set('');
    this.validUntil.set('');
    this.dialog.set(kind);
  }

  protected closeDialog(): void {
    this.dialog.set(null);
  }

  protected readonly canSubmitReview = computed(() => !this.dirty() && this.signerRows().length > 0 && this.undecided() === 0);
  protected readonly canConfirmApprove = computed(() => this.signersConfirmed() && this.detail()?.contentIntact === true);
  protected readonly canConfirmReturn = computed(() => this.returnReason().trim().length > 0);

  protected confirm(): void {
    const kind = this.dialog();
    if (!kind || this.busy()) {
      return;
    }
    const t = this.templateId;
    const v = this.versionId;
    switch (kind) {
      case 'submit':
        this.workflow(this.api.versionAction(t, v, 'submit'), 'La versión se envió a revisión.', 'No se pudo enviar la versión a revisión.');
        break;
      case 'return':
        if (this.canConfirmReturn()) {
          this.workflow(
            this.api.versionAction(t, v, 'return', { reason: this.returnReason().trim() }),
            'La versión volvió a borrador con el motivo indicado.',
            'No se pudo devolver la versión.',
          );
        }
        break;
      case 'approve':
        if (this.canConfirmApprove()) {
          this.workflow(
            this.api.versionAction(t, v, 'approve', {
              signersConfirmed: true,
              validFrom: this.validFrom() || null,
              validUntil: this.validUntil() || null,
            }),
            'Versión aprobada: es la que se usará en los documentos nuevos.',
            'No se pudo aprobar la versión.',
          );
        }
        break;
      case 'deactivate':
        this.workflow(this.api.versionAction(t, v, 'deactivate'), 'La versión quedó inactiva.', 'No se pudo desactivar la versión.');
        break;
      case 'reactivate':
        this.workflow(
          this.api.versionAction(t, v, 'reactivate'),
          'La versión volvió a ser la vigente para documentos nuevos.',
          'No se pudo reactivar la versión.',
        );
        break;
    }
  }

  private workflow(call: ReturnType<DocumentsApi['saveFields']>, ok: string, fail: string): void {
    this.run(call, ok, fail, () => this.dialog.set(null));
  }

  private run(call: ReturnType<DocumentsApi['saveFields']>, ok: string, fail: string, done?: () => void): void {
    this.busy.set(true);
    this.actionError.set(null);
    this.message.set(null);
    call.subscribe({
      next: (d) => {
        this.busy.set(false);
        this.apply(d);
        this.message.set(ok);
        done?.();
      },
      error: (e) => {
        this.busy.set(false);
        this.actionError.set(errorMessage(e, fail));
        done?.();
      },
    });
  }
}
