import { HttpErrorResponse } from '@angular/common/http';
import { ChangeDetectionStrategy, Component, DestroyRef, computed, effect, inject, input, signal, untracked } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { whileOpen } from '../../../core/navigation/while-open';
import { SheetComponent } from '../../../shared/ui/sheet.component';
import { StateMessageComponent } from '../../../shared/ui/state-message.component';
import { BadgeTone, StatusBadgeComponent } from '../../../shared/ui/status-badge.component';
import { StickyActionsComponent } from '../../../shared/ui/sticky-actions.component';
import { formatDateTime } from '../../../shared/util/format';
import { writeErrorMessage } from '../diagnoses/clinical-errors';
import { ALL_TEETH } from '../odontogram/odontogram.models';
import { OrthodonticsApi } from './orthodontics-api.service';
import {
  ACTION_LABELS,
  FieldState,
  FieldWriteRequest,
  OrthodonticsView,
  SOURCE_LABELS,
  Suggestion,
  ValueAction,
  ValueKind,
  Version,
  versionText,
} from './orthodontics.models';

type LoadStatus = 'loading' | 'ready' | 'error';
type Overlay = { kind: 'edit'; field: FieldState; suggestion: Suggestion | null } | { kind: 'history'; field: FieldState } | null;

interface Draft {
  mode: ValueKind;
  valueText: string;
  teethText: string;
  scopeCode: string;
  justification: string;
  printedJustification: string;
}

const EMPTY_DRAFT: Draft = { mode: 'VALUE', valueText: '', teethText: '', scopeCode: '', justification: '', printedJustification: '' };

/**
 * Orthodontic clinical data (V20): five required data points, each with its own value, origin, status and history.
 * Suggestions never confirm anything; confirmation is individual (there is no «confirm all»). The clinic's lists
 * (classification, scope) and limits come from the API; the screen never invents clinical options or rewrites text.
 */
@Component({
  selector: 'sn-orthodontics-section',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [SheetComponent, StateMessageComponent, StatusBadgeComponent, StickyActionsComponent],
  templateUrl: './orthodontics-section.component.html',
  styleUrl: './orthodontics-section.component.scss',
})
export class OrthodonticsSectionComponent {
  private readonly destroyRef = inject(DestroyRef);
  private readonly api = inject(OrthodonticsApi);

  readonly patientId = input.required<string>();
  /** Host-side permission (clinical:write and active patient); the API `canWrite` must also be true. */
  readonly canWrite = input(false);

  protected readonly status = signal<LoadStatus>('loading');
  protected readonly view = signal<OrthodonticsView | null>(null);
  protected readonly overlay = signal<Overlay>(null);
  protected readonly draft = signal<Draft>({ ...EMPTY_DRAFT });
  protected readonly saving = signal(false);
  protected readonly formError = signal<string | null>(null);
  protected readonly conflict = signal(false);
  protected readonly notice = signal<string | null>(null);
  protected readonly cardError = signal<{ key: string; text: string } | null>(null);
  protected readonly busyKey = signal<string | null>(null);
  protected readonly history = signal<{ status: LoadStatus; items: Version[] }>({ status: 'loading', items: [] });
  protected readonly formatDateTime = formatDateTime;
  protected readonly versionText = versionText;

  protected readonly editable = computed(() => this.canWrite() && !!this.view()?.canWrite);
  protected readonly config = computed(() => this.view()?.config ?? null);
  protected readonly fields = computed(() => this.view()?.fields ?? []);
  protected readonly confirmed = computed(() => this.fields().filter((f) => f.status === 'CONFIRMED').length);
  protected readonly pendingLabels = computed(() => this.fields().filter((f) => f.status !== 'CONFIRMED').map((f) => f.label));

  protected readonly editing = computed(() => {
    const o = this.overlay();
    return o?.kind === 'edit' ? o : null;
  });
  protected readonly historyOf = computed(() => {
    const o = this.overlay();
    return o?.kind === 'history' ? o.field : null;
  });

  protected readonly draftErrors = computed<string[]>(() => this.validate());
  protected readonly printedLength = computed(() => this.draft().printedJustification.length);

  constructor() {
    effect(() => {
      this.patientId();
      untracked(() => this.load());
    });
  }

  protected load(): void {
    this.status.set('loading');
    this.api.get(this.patientId()).pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: (v) => {
        this.view.set(v);
        this.status.set('ready');
      },
      error: () => this.status.set('error'),
    });
  }

  // ---- display helpers ----------------------------------------------------------------------------------------------

  protected statusLabel(f: FieldState): string {
    const na = f.current?.valueKind === 'NOT_APPLICABLE';
    switch (f.status) {
      case 'CONFIRMED':
        return na ? 'No aplica (confirmado)' : 'Confirmado';
      case 'ENTERED':
        return na ? 'No aplica (sin confirmar)' : 'Sin confirmar';
      default:
        return 'Sin dato';
    }
  }

  protected tone(f: FieldState): BadgeTone {
    return f.status === 'CONFIRMED' ? 'ok' : f.status === 'ENTERED' ? 'warn' : 'muted';
  }

  protected sourceLabel(v: Version | Suggestion): string {
    return SOURCE_LABELS[v.source];
  }

  protected actionLabel(a: ValueAction): string {
    return ACTION_LABELS[a];
  }

  protected suggestionText(s: Suggestion): string {
    return versionText({ valueKind: 'VALUE', valueText: s.valueText, teeth: s.teeth, scopeCode: null });
  }

  protected isSkeletalOrMolar(f: FieldState): boolean {
    return f.fieldKey === 'skeletal_class' || f.fieldKey === 'molar_class';
  }

  protected isTeeth(f: FieldState): boolean {
    return f.fieldKey === 'involved_teeth';
  }

  /** Classification list defined by the clinic; null means free text. */
  protected classOptions(f: FieldState): string[] | null {
    return this.isSkeletalOrMolar(f) ? (this.config()?.classOptions ?? null) : null;
  }

  protected scopeAvailable(): boolean {
    return (this.config()?.scopeOptions.length ?? 0) > 0;
  }

  protected canUseSuggestion(s: Suggestion): boolean {
    return !!(s.valueText || (s.teeth && s.teeth.length > 0));
  }

  // ---- editing ------------------------------------------------------------------------------------------------------

  protected openEdit(field: FieldState, suggestion: Suggestion | null = null): void {
    this.formError.set(null);
    this.conflict.set(false);
    const cur = suggestion ? null : field.current;
    this.draft.set({
      mode: cur?.valueKind ?? 'VALUE',
      valueText: suggestion?.valueText ?? cur?.valueText ?? '',
      teethText: (suggestion?.teeth ?? cur?.teeth ?? []).join(', '),
      scopeCode: cur?.scopeCode ?? '',
      justification: cur?.justification ?? '',
      printedJustification: cur?.printedJustification ?? '',
    });
    this.overlay.set({ kind: 'edit', field, suggestion });
  }

  protected closeOverlay(): void {
    this.overlay.set(null);
  }

  protected patch(partial: Partial<Draft>): void {
    this.draft.update((d) => ({ ...d, ...partial }));
  }

  protected onInput(key: keyof Draft, event: Event): void {
    this.patch({ [key]: (event.target as HTMLInputElement).value } as Partial<Draft>);
  }

  protected parseTeeth(text: string): number[] {
    return text
      .split(/[\s,;]+/)
      .filter((t) => t.length > 0)
      .map((t) => Number(t));
  }

  private validate(): string[] {
    const o = this.editing();
    const cfg = this.config();
    if (!o || !cfg) {
      return [];
    }
    const d = this.draft();
    const errors: string[] = [];
    if (d.mode === 'NOT_APPLICABLE') {
      const min = Math.max(1, cfg.minJustificationChars);
      if (d.justification.trim().length < min) {
        errors.push('Escribe la justificación clínica completa.');
      }
      if (d.printedJustification.trim().length < Math.max(1, cfg.minPrintedChars)) {
        errors.push('Escribe la explicación breve que se imprime en el consentimiento.');
      }
      if (d.printedJustification.length > cfg.printedMaxChars) {
        errors.push(`La explicación breve supera el máximo de ${cfg.printedMaxChars} caracteres; redáctala de nuevo más corta.`);
      }
    } else if (d.mode === 'SCOPE_GENERALIZED') {
      if (!d.scopeCode) {
        errors.push('Elige el alcance.');
      }
    } else if (this.isTeeth(o.field)) {
      const teeth = this.parseTeeth(d.teethText);
      if (teeth.length === 0) {
        errors.push('Indica al menos una pieza dental (numeración FDI).');
      } else if (teeth.some((t) => !ALL_TEETH.includes(t))) {
        errors.push('Hay piezas que no son válidas en la numeración FDI.');
      } else if (new Set(teeth).size !== teeth.length) {
        errors.push('Hay piezas repetidas.');
      }
    } else if (d.valueText.trim().length === 0) {
      errors.push('Escribe el valor.');
    }
    return errors;
  }

  protected submit(): void {
    const o = this.editing();
    if (!o || this.saving() || this.draftErrors().length > 0) {
      return;
    }
    const d = this.draft();
    const f = o.field;
    const body: FieldWriteRequest = {
      expectedVersionNo: f.current?.versionNo ?? 0,
      valueKind: d.mode,
      valueText: null,
      teeth: null,
      scopeCode: null,
      justification: null,
      printedJustification: null,
      action: 'TYPED',
    };
    if (d.mode === 'NOT_APPLICABLE') {
      body.justification = d.justification;
      body.printedJustification = d.printedJustification;
    } else if (d.mode === 'SCOPE_GENERALIZED') {
      body.scopeCode = d.scopeCode;
    } else if (this.isTeeth(f)) {
      body.teeth = this.parseTeeth(d.teethText);
    } else {
      body.valueText = d.valueText;
    }
    if (o.suggestion) {
      const same = d.mode === 'VALUE' && (this.isTeeth(f)
        ? body.teeth?.join(',') === (o.suggestion.teeth ?? []).join(',')
        : body.valueText === (o.suggestion.valueText ?? ''));
      body.action = same ? 'SUGGESTION_COPIED' : 'SUGGESTION_EDITED';
      body.sourceRefId = o.suggestion.refId;
    }
    this.saving.set(true);
    this.formError.set(null);
    this.conflict.set(false);
    this.api.save(this.patientId(), f.fieldKey, body).pipe(whileOpen(this.destroyRef)).subscribe({
      next: (state) => {
        this.saving.set(false);
        this.replace(state);
        this.overlay.set(null);
        this.notice.set(`${f.label}: se guardó la versión ${state.current?.versionNo ?? ''} sin confirmar. Revísala y confírmala.`);
      },
      error: (err) => {
        this.saving.set(false);
        this.conflict.set(err instanceof HttpErrorResponse && err.status === 409);
        this.formError.set(
          err instanceof HttpErrorResponse && err.status === 409 && !this.hasDetail(err)
            ? 'El registro cambió mientras lo editabas. Recarga los datos e inténtalo de nuevo.'
            : writeErrorMessage(err, 'No se pudo guardar el dato.'),
        );
      },
    });
  }

  /** A suggestion creates an UNCONFIRMED version as-is; it never confirms anything. */
  protected useSuggestion(f: FieldState, s: Suggestion): void {
    if (this.busyKey()) {
      return;
    }
    this.busyKey.set(f.fieldKey);
    this.cardError.set(null);
    this.notice.set(null);
    const body: FieldWriteRequest = {
      expectedVersionNo: f.current?.versionNo ?? 0,
      valueKind: 'VALUE',
      valueText: this.isTeeth(f) ? null : s.valueText,
      teeth: this.isTeeth(f) ? s.teeth : null,
      scopeCode: null,
      justification: null,
      printedJustification: null,
      action: 'SUGGESTION_COPIED',
      sourceRefId: s.refId,
    };
    this.api.save(this.patientId(), f.fieldKey, body).pipe(whileOpen(this.destroyRef)).subscribe({
      next: (state) => {
        this.busyKey.set(null);
        this.replace(state);
        this.notice.set(`${f.label}: se creó la versión ${state.current?.versionNo ?? ''} desde la sugerencia, sin confirmar.`);
      },
      error: (err) => this.fail(f, err, 'No se pudo usar la sugerencia.'),
    });
  }

  protected confirm(f: FieldState): void {
    if (!f.current || this.busyKey()) {
      return;
    }
    this.busyKey.set(f.fieldKey);
    this.cardError.set(null);
    this.notice.set(null);
    this.api.confirm(this.patientId(), f.fieldKey, f.current.versionNo).pipe(whileOpen(this.destroyRef)).subscribe({
      next: (state) => {
        this.busyKey.set(null);
        this.replace(state);
        this.notice.set(`${f.label}: versión ${state.current?.versionNo ?? ''} confirmada.`);
      },
      error: (err) => this.fail(f, err, 'No se pudo confirmar el dato.'),
    });
  }

  private fail(f: FieldState, err: unknown, fallback: string): void {
    this.busyKey.set(null);
    const stale = err instanceof HttpErrorResponse && err.status === 409 && !this.hasDetail(err);
    this.cardError.set({
      key: f.fieldKey,
      text: stale ? 'El registro cambió; recarga los datos e inténtalo de nuevo.' : writeErrorMessage(err, fallback),
    });
  }

  private hasDetail(err: HttpErrorResponse): boolean {
    const detail = (err.error as { detail?: unknown } | null)?.detail;
    return typeof detail === 'string' && detail.trim().length > 0;
  }

  private replace(state: FieldState): void {
    this.view.update((v) => (v ? { ...v, fields: v.fields.map((x) => (x.fieldKey === state.fieldKey ? state : x)) } : v));
  }

  protected reload(): void {
    this.overlay.set(null);
    this.cardError.set(null);
    this.notice.set(null);
    this.load();
  }

  // ---- history ------------------------------------------------------------------------------------------------------

  protected openHistory(field: FieldState): void {
    this.history.set({ status: 'loading', items: [] });
    this.overlay.set({ kind: 'history', field });
    this.loadHistory(field);
  }

  protected loadHistory(field: FieldState): void {
    this.history.set({ status: 'loading', items: [] });
    this.api.history(this.patientId(), field.fieldKey).pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: (items) => this.history.set({ status: 'ready', items }),
      error: () => this.history.set({ status: 'error', items: [] }),
    });
  }
}
