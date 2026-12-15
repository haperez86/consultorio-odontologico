import { ChangeDetectionStrategy, Component, OnDestroy, computed, effect, inject, input, linkedSignal, output, signal, untracked } from '@angular/core';
import { DomSanitizer, SafeResourceUrl, SafeUrl } from '@angular/platform-browser';
import { SheetComponent } from '../../../shared/ui/sheet.component';
import { StatusBadgeComponent } from '../../../shared/ui/status-badge.component';
import { StickyActionsComponent } from '../../../shared/ui/sticky-actions.component';
import { formatDateTime } from '../../../shared/util/format';
import { ApprovalView, PatientDocument, TrailEntry } from '../document.models';
import { APPROVAL_LABEL, TRAIL_LABEL, approvalTone } from './document-status';

const EVIDENCE_LABEL: Record<string, string> = {
  filledPdfSha256: 'Huella SHA-256 del PDF diligenciado',
  fieldmapSha256: 'Huella SHA-256 del mapa de campos',
  basePdfSha256: 'Huella SHA-256 del PDF base',
};

export const MIN_REASON = 5;
export const MAX_REASON = 500;

/**
 * Sección «Revisión y aprobación profesional» (presentacional): el odontólogo revisa el PDF completo, confirma las 12
 * casillas de la lista de revisión y aprueba o devuelve el documento. El contenedor (la página) hace las llamadas.
 * El backend es la autoridad: aquí solo se deshabilitan acciones y se explica por qué.
 */
@Component({
  selector: 'app-document-approval',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [SheetComponent, StatusBadgeComponent, StickyActionsComponent],
  templateUrl: './document-approval.component.html',
  styleUrl: './document-approval.component.scss',
})
export class DocumentApprovalComponent implements OnDestroy {
  private readonly sanitizer = inject(DomSanitizer);

  readonly doc = input.required<PatientDocument>();
  readonly approval = input.required<ApprovalView>();
  /** Issued (filled) PDF fetched by the container through the authenticated HTTP client; shown only as a blob URL. */
  readonly pdf = input<Blob | null>(null);
  readonly pdfError = input<string | null>(null);
  readonly history = input<TrailEntry[] | null>(null);
  /** UX gate only: whoever lacks document:issue never sees the decision actions. */
  readonly canIssue = input(false);
  readonly busy = input(false);
  readonly error = input<string | null>(null);

  readonly approved = output<Record<string, boolean>>();
  readonly returned = output<string>();
  readonly historyRequested = output<void>();

  protected readonly formatDateTime = formatDateTime;
  protected readonly minReason = MIN_REASON;
  protected readonly maxReason = MAX_REASON;
  protected readonly returning = signal(false);
  protected readonly reason = signal('');
  protected readonly showCurrent = signal(false);
  protected readonly showHistory = signal(false);

  /** Every box starts unchecked and is cleared whenever the backend sends a new approval view. */
  protected readonly checked = linkedSignal<ApprovalView, Record<string, boolean>>({ source: this.approval, computation: () => ({}) });

  protected readonly pdfUrl = signal<string | null>(null);
  protected readonly pdfSafe = signal<SafeResourceUrl | null>(null);
  protected readonly pdfLink = signal<SafeUrl | null>(null);

  protected readonly checkedCount = computed(() => this.approval().checklist.filter((i) => this.checked()[i.key]).length);
  protected readonly allChecked = computed(() => this.checkedCount() === this.approval().checklist.length && this.approval().checklist.length > 0);
  protected readonly failedChecks = computed(() => this.approval().automaticChecks.filter((c) => !c.passed));
  protected readonly decidable = computed(() => ['PENDING_REVIEW', 'INVALIDATED'].includes(this.approval().state));
  protected readonly canReturn = computed(() => this.decidable());
  protected readonly approveDisabled = computed(
    () => this.busy() || !this.approval().canDecide || !this.allChecked() || this.failedChecks().length > 0,
  );
  protected readonly reasonValid = computed(() => {
    const n = this.reason().trim().length;
    return n >= MIN_REASON && n <= MAX_REASON;
  });

  /** Plain-language reasons why «Aprobar para firma» is disabled (the backend's blockers plus the local ones). */
  protected readonly whyDisabled = computed(() => {
    const a = this.approval();
    const out = [...a.blockers];
    if (!this.allChecked()) {
      out.push(`Marca las ${a.checklist.length} confirmaciones de la lista de revisión (${this.checkedCount()} de ${a.checklist.length}).`);
    }
    if (this.failedChecks().length > 0) {
      out.push('Hay validaciones automáticas que no se cumplen.');
    }
    return out;
  });

  protected readonly patientName = computed(() => this.doc().participants.find((p) => p.role === 'PATIENT')?.fullName ?? null);
  protected readonly dentists = computed(() =>
    this.doc().participants.filter((p) => p.role === 'DENTIST' || p.role === 'ORTHODONTIST').map((p) => p.fullName),
  );
  protected readonly sortedHistory = computed(() =>
    [...(this.history() ?? [])].sort((a, b) => b.occurredAt.localeCompare(a.occurredAt) || b.id - a.id),
  );
  protected readonly evidence = computed(() => {
    const ev = this.approval().current?.evidence ?? {};
    return Object.keys(EVIDENCE_LABEL)
      .filter((k) => ev[k] !== undefined && ev[k] !== null)
      .map((k) => ({ label: EVIDENCE_LABEL[k], value: String(ev[k]) }));
  });

  constructor() {
    effect(() => {
      const blob = this.pdf();
      untracked(() => this.release());
      if (blob) {
        const url = URL.createObjectURL(blob);
        this.pdfUrl.set(url);
        // Only this self-created blob URL is trusted; nothing from the backend reaches the sanitizer bypass.
        this.pdfSafe.set(this.sanitizer.bypassSecurityTrustResourceUrl(url));
        this.pdfLink.set(this.sanitizer.bypassSecurityTrustUrl(url));
      }
    });
  }

  ngOnDestroy(): void {
    this.release();
  }

  protected stateLabel(): string {
    return APPROVAL_LABEL[this.approval().state];
  }

  protected tone() {
    return approvalTone(this.approval().state);
  }

  protected trailLabel(type: string): string {
    return TRAIL_LABEL[type] ?? type;
  }

  protected when(value: string): string {
    return formatDateTime(value, this.approval().clinicTimeZone);
  }

  protected toggle(key: string, value: boolean): void {
    this.checked.update((c) => ({ ...c, [key]: value }));
  }

  protected approve(): void {
    if (this.approveDisabled()) {
      return;
    }
    const answers: Record<string, boolean> = {};
    for (const item of this.approval().checklist) {
      answers[item.key] = true;
    }
    this.approved.emit(answers);
  }

  protected openReturn(): void {
    this.reason.set('');
    this.returning.set(true);
  }

  protected confirmReturn(): void {
    if (!this.reasonValid() || this.busy()) {
      return;
    }
    const text = this.reason().trim();
    this.returning.set(false);
    this.returned.emit(text);
  }

  protected toggleHistory(): void {
    const next = !this.showHistory();
    this.showHistory.set(next);
    if (next) {
      this.historyRequested.emit();
    }
  }

  protected checklistLabel(key: string): string {
    return this.approval().checklist.find((i) => i.key === key)?.label ?? key;
  }

  protected checkedKeys(entry: TrailEntry): string[] {
    return Object.keys(entry.checklist ?? {}).filter((k) => entry.checklist[k]);
  }

  private release(): void {
    const url = this.pdfUrl();
    if (url) {
      URL.revokeObjectURL(url);
    }
    this.pdfUrl.set(null);
    this.pdfSafe.set(null);
    this.pdfLink.set(null);
  }
}
