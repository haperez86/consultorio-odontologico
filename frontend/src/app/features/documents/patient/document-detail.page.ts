import { ChangeDetectionStrategy, Component, ElementRef, OnDestroy, OnInit, computed, inject, input, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { Observable } from 'rxjs';
import { SessionService } from '../../../core/auth/session.service';
import { SheetComponent } from '../../../shared/ui/sheet.component';
import { StateMessageComponent } from '../../../shared/ui/state-message.component';
import { StatusBadgeComponent } from '../../../shared/ui/status-badge.component';
import { StickyActionsComponent } from '../../../shared/ui/sticky-actions.component';
import { formatDate, formatDateTime } from '../../../shared/util/format';
import { errorMessage } from '../../../shared/util/http-errors';
import {
  ApprovalView,
  CLINICAL_MISSING_LABEL,
  ClinicalMissingReason,
  ClinicalValuesView,
  DocumentFieldView,
  LinkIssued,
  ParticipantView,
  PatientDocument,
  RepresentationView,
  ROLE_LABEL,
  SelectionConfirm,
  SessionInput,
  SignRequest,
  STATUS_LABEL,
  TrailEntry,
  Verification,
} from '../document.models';
import { DocumentsApi } from '../documents-api.service';
import { DocumentApprovalComponent } from './document-approval.component';
import { DocumentSelectionsComponent } from './document-selections.component';
import { EVENT_LABEL, OPEN_STATUSES, statusTone } from './document-status';
import { DecisionQuestion, SignSheetComponent } from './sign-sheet.component';

type Dialog = 'issue' | 'annul' | 'expire' | 'reject' | 'revoke-decision' | 'session' | null;

/**
 * Documento de un paciente: borrador (campos, vista previa, emisión), firmas (en persona o por enlace simulado),
 * y, ya firmado, descarga, verificación de integridad, decisiones y control por sesión. Nada firmado se edita aquí.
 */
@Component({
  selector: 'app-document-detail-page',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [RouterLink, DocumentApprovalComponent, DocumentSelectionsComponent, SheetComponent, SignSheetComponent, StateMessageComponent, StatusBadgeComponent, StickyActionsComponent],
  templateUrl: './document-detail.page.html',
  styleUrl: './document-detail.page.scss',
})
export class DocumentDetailPage implements OnInit, OnDestroy {
  private readonly api = inject(DocumentsApi);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  protected readonly session = inject(SessionService);

  /** Parámetros de ruta (withComponentInputBinding): paciente y documento. */
  readonly id = input.required<string>();
  readonly docId = input.required<string>();

  protected readonly formatDate = formatDate;
  protected readonly formatDateTime = formatDateTime;
  protected readonly loadStatus = signal<'loading' | 'ready' | 'error'>('loading');
  protected readonly loadError = signal('');
  protected readonly doc = signal<PatientDocument | null>(null);
  protected readonly busy = signal(false);
  protected readonly actionError = signal<string | null>(null);
  protected readonly notice = signal<string | null>(null);
  protected readonly dialog = signal<Dialog>(null);
  protected readonly values = signal<Record<string, unknown>>({});
  protected readonly dirty = signal(false);
  protected readonly signing = signal<ParticipantView | null>(null);
  protected readonly signError = signal<string | null>(null);
  protected readonly link = signal<{ participant: ParticipantView; issued: LinkIssued } | null>(null);
  protected readonly rejecting = signal<ParticipantView | null>(null);
  protected readonly reasonText = signal('');
  protected readonly revokeKey = signal<string | null>(null);
  protected readonly verification = signal<Verification | null>(null);
  protected readonly sessionKind = signal<'TOOTH' | 'WIRE'>('TOOTH');
  protected readonly sessionDraft = signal<{ date: string; procedure: string; tooth: string; wire: string }>({
    date: '',
    procedure: '',
    tooth: '',
    wire: '',
  });
  /** V20: orthodontic clinical data this document incorporates; null until loaded or when the query fails. */
  protected readonly clinical = signal<ClinicalValuesView | null>(null);
  private clinicalRequested = false;
  protected readonly approval = signal<ApprovalView | null>(null);
  protected readonly approvalError = signal<string | null>(null);
  protected readonly approvalHistory = signal<TrailEntry[] | null>(null);
  protected readonly approvalPdf = signal<Blob | null>(null);
  protected readonly approvalPdfError = signal<string | null>(null);
  private previewUrl: string | null = null;

  protected readonly perms = computed(() => {
    this.session.user();
    const has = (p: string) => this.session.hasPermission(p);
    return { issue: has('document:issue'), sign: has('document:sign'), read: has('document:read'), annul: has('document:annul') };
  });

  /** Signing is offered only while the approval allows it (documents issued before V22 are never blocked). */
  protected readonly signingBlocked = computed(() => {
    const a = this.approval();
    return !this.isDraft() && a !== null && !a.signingEnabled;
  });
  protected readonly showApproval = computed(() => !this.isDraft() && !!this.approval() && this.approval()!.state !== 'NOT_REQUIRED');

  protected readonly isDraft = computed(() => this.doc()?.status === 'BORRADOR');
  protected readonly isOpen = computed(() => OPEN_STATUSES.includes(this.doc()?.status ?? ''));
  protected readonly isSigned = computed(() => this.doc()?.status === 'FIRMADO');
  protected readonly canComplete = computed(() => {
    const d = this.doc();
    return (
      d?.status === 'PARCIALMENTE_FIRMADO' &&
      d.participants.filter((p) => p.required).every((p) => p.status === 'SIGNED') &&
      this.perms().sign
    );
  });
  // Fields that come from the verified professional profile are shown read-only and never sent back to the API.
  protected readonly professionalFields = computed(() =>
    (this.doc()?.fields ?? []).filter((f) => f.type !== 'DECISION' && f.source === 'PROFESSIONAL'),
  );
  protected readonly editableFields = computed(() =>
    (this.doc()?.fields ?? []).filter((f) => f.type !== 'DECISION' && f.source !== 'PROFESSIONAL'),
  );
  protected readonly decisionFields = computed(() => (this.doc()?.fields ?? []).filter((f) => f.type === 'DECISION'));
  protected readonly requiredMissing = computed(() =>
    this.editableFields().some((f) => f.required && this.isEmpty(this.values()[f.key])),
  );
  protected readonly selections = computed(() => this.doc()?.selections ?? []);
  protected readonly selectionsPending = computed(() => this.selections().some((g) => g.required && g.confirmed.length === 0));

  /** Quien responde las autorizaciones: el representante si el documento lo tiene, si no el paciente. */
  protected readonly decider = computed(() => {
    const ps = this.doc()?.participants ?? [];
    return ps.some((p) => p.role === 'LEGAL_REPRESENTATIVE') ? 'LEGAL_REPRESENTATIVE' : 'PATIENT';
  });

  protected questionsFor(p: ParticipantView): DecisionQuestion[] {
    return p.role === this.decider() ? this.decisionFields().map((f) => ({ key: f.key, label: f.label })) : [];
  }

  protected readonly decisionsInForce = computed(() => (this.doc()?.decisions ?? []).filter((d) => d.inForce));
  protected readonly signedFilter = computed(() => (this.doc()?.participants ?? []).filter((p) => p.status !== 'PENDING').length);

  ngOnInit(): void {
    this.load();
  }

  ngOnDestroy(): void {
    this.releasePreview();
  }

  protected roleLabel(role: string): string {
    return ROLE_LABEL[role] ?? role;
  }

  protected statusLabel(status: string): string {
    return STATUS_LABEL[status] ?? status;
  }

  protected tone(status: string) {
    return statusTone(status);
  }

  protected labelOf(key: string): string {
    return this.doc()?.fields.find((f) => f.key === key)?.label ?? key;
  }

  protected problemText(code: string): string {
    const base = code.split(':')[0];
    const map: Record<string, string> = {
      FINAL_PDF_BYTES_ALTERED_OR_MISSING: 'El PDF firmado fue alterado o no está en el almacenamiento.',
      ISSUED_PDF_BYTES_ALTERED_OR_MISSING: 'El PDF emitido fue alterado o no está en el almacenamiento.',
      FINAL_PDF_HASH_DIFFERS_FROM_DOCUMENT: 'La huella del PDF firmado no coincide con la registrada en el documento.',
      ISSUED_PDF_HASH_DIFFERS_FROM_DOCUMENT: 'La huella del PDF emitido no coincide con la registrada en el documento.',
      FINAL_PDF_MISSING: 'Falta el PDF firmado.',
      EVIDENCE_DOES_NOT_MATCH_ISSUED_PDF: 'Una evidencia de firma no corresponde al PDF emitido.',
      FILLED_COPY_MISSING_FROM_REGISTRY: 'La copia diligenciada no figura en el registro del documento.',
      FILLED_COPY_HASH_DIFFERS_FROM_DOCUMENT: 'La huella de la copia diligenciada no coincide con la registrada en el documento.',
      FILLED_COPY_BYTES_ALTERED_OR_MISSING: 'La copia diligenciada fue alterada o no está en el almacenamiento.',
      FILLED_COPY_WRONG_TEMPLATE_VERSION: 'La copia diligenciada pertenece a otra versión del formato.',
      FILLED_COPY_NOT_THE_ISSUED_PDF: 'La copia diligenciada no es el mismo PDF que se emitió.',
      FILLED_COPY_ASSETS_DIFFER_FROM_DOCUMENT: 'Los recursos de la copia diligenciada no coinciden con los del documento.',
      EVIDENCE_MISSING_OR_UNEXPECTED: 'Falta la evidencia de una firma o sobra una.',
    };
    return map[base] ?? 'Problema de integridad no reconocido.';
  }

  protected eventLabel(type: string): string {
    return EVENT_LABEL[type] ?? type;
  }

  /**
   * An optional participant who never signed stays PENDING in the backend (no signature is ever invented).
   * The screen only shows «No requerida» once every mandatory signature is in place.
   */
  protected notRequired(p: ParticipantView): boolean {
    const all = this.doc()?.participants ?? [];
    return (
      this.representativeActs(p) ||
      p.status === 'PENDING' && !p.required && all.filter((x) => x.required).every((x) => x.status === 'SIGNED')
    );
  }

  /**
   * A minor's own slot: the legal representative acts and signs for them, so the backend rejects a signature in the
   * patient's name. The screen shows «No requerida» from the start and offers no signing action.
   */
  protected representativeActs(p: ParticipantView): boolean {
    return (
      p.role === 'PATIENT' &&
      p.status === 'PENDING' &&
      (this.doc()?.participants ?? []).some((x) => x.role === 'LEGAL_REPRESENTATIVE')
    );
  }

  /** UX only (the backend stays the authority): a pending representative whose representation is not valid. */
  protected repBlocked(p: ParticipantView): boolean {
    return p.status === 'PENDING' && !!p.representation && !p.representation.valid;
  }

  protected readonly draftBlockedByRep = computed(
    () => this.isDraft() && (this.doc()?.participants ?? []).some((p) => this.repBlocked(p)),
  );

  protected repLabel(r: RepresentationView): string {
    switch (r.state) {
      case 'VIGENTE':
        return 'Representación vigente';
      case 'NO_VIGENTE_AUN':
        return 'Representación aún no vigente';
      case 'VENCIDA':
        return 'Representación vencida';
      default:
        return 'Representación inactiva';
    }
  }

  protected participantLabel(p: ParticipantView): string {
    if (this.notRequired(p)) {
      return 'No requerida';
    }
    return p.status === 'SIGNED' ? 'Firmó' : p.status === 'REJECTED' ? 'No firmó' : 'Pendiente';
  }

  protected participantTone(p: ParticipantView): 'ok' | 'warn' | 'danger' | 'muted' {
    if (this.notRequired(p)) {
      return 'muted';
    }
    return p.status === 'SIGNED' ? 'ok' : p.status === 'REJECTED' ? 'danger' : 'warn';
  }

  protected linkUrl(issued: LinkIssued): string {
    return issued.token ? `${globalThis.location.origin}/firmar#${issued.token}` : '';
  }

  protected load(): void {
    this.loadStatus.set('loading');
    this.api.get(this.docId()).subscribe({
      next: (d) => {
        this.apply(d);
        this.loadStatus.set('ready');
        this.loadApproval();
        if (!this.clinicalRequested) {
          this.clinicalRequested = true;
          this.loadClinicalValues();
        }
      },
      error: (err) => {
        this.loadError.set(errorMessage(err, 'No se pudo cargar el documento.'));
        this.loadStatus.set('error');
      },
    });
  }

  /** Loads the orthodontic data block (V20). A failure hides the block: the backend still validates on issue. */
  protected loadClinicalValues(): void {
    this.api.clinicalValues(this.docId()).subscribe({
      next: (v) => this.clinical.set(v),
      error: () => this.clinical.set(null),
    });
  }

  protected missingLabel(reason: ClinicalMissingReason): string {
    return CLINICAL_MISSING_LABEL[reason];
  }

  protected shortHash(hash: string): string {
    return hash.slice(0, 12);
  }

  private refreshClinicalValues(): void {
    if (this.clinical()?.applies) {
      this.loadClinicalValues();
    }
  }

  /** Loads the professional approval (not applicable to drafts) and, when one applies, the issued PDF to review. */
  protected loadApproval(): void {
    if (this.doc()?.status === 'BORRADOR') {
      this.approval.set(null);
      return;
    }
    this.api.approval(this.docId()).subscribe({
      next: (a) => {
        this.approval.set(a);
        this.approvalError.set(null);
        this.approvalHistory.set(null);
        if (a.state === 'NOT_REQUIRED') {
          this.approvalPdf.set(null);
          return;
        }
        this.api.pdf(this.docId(), 'issued', 'inline').subscribe({
          next: (blob) => {
            this.approvalPdf.set(blob);
            this.approvalPdfError.set(null);
          },
          error: (err) => this.approvalPdfError.set(errorMessage(err, 'No se pudo cargar el PDF para la revisión.')),
        });
      },
      error: (err) => this.approvalError.set(errorMessage(err, 'No se pudo consultar la aprobación del documento.')),
    });
  }

  protected approve(checklist: Record<string, boolean>): void {
    this.run(this.api.approve(this.docId(), checklist), () => {
      this.notice.set('Documento aprobado para firma.');
      this.load();
    }, 'No se pudo aprobar el documento.', false);
  }

  protected returnForCorrection(reason: string): void {
    this.run(this.api.returnForCorrection(this.docId(), reason), () => {
      this.notice.set('Documento devuelto para corrección.');
      this.load();
    }, 'No se pudo devolver el documento.', false);
  }

  protected loadApprovalHistory(): void {
    this.api.approvalHistory(this.docId()).subscribe({
      next: (h) => this.approvalHistory.set(h),
      error: (err) => {
        this.approvalHistory.set([]);
        this.actionError.set(errorMessage(err, 'No se pudo consultar el historial de la aprobación.'));
        this.revealActionError();
      },
    });
  }

  private apply(d: PatientDocument): void {
    this.doc.set(d);
    this.values.set({ ...d.fieldValues });
    this.dirty.set(false);
  }

  // ---- borrador -----------------------------------------------------------------------------------------------------

  protected isEmpty(v: unknown): boolean {
    return v === undefined || v === null || (typeof v === 'string' && v.trim() === '') || (Array.isArray(v) && v.length === 0);
  }

  protected setValue(key: string, value: unknown): void {
    this.values.update((v) => ({ ...v, [key]: value }));
    this.dirty.set(true);
  }

  protected toggleMulti(f: DocumentFieldView, option: string): void {
    const current = (this.values()[f.key] as string[] | undefined) ?? [];
    this.setValue(f.key, current.includes(option) ? current.filter((o) => o !== option) : [...current, option]);
  }

  protected multiHas(f: DocumentFieldView, option: string): boolean {
    return ((this.values()[f.key] as string[] | undefined) ?? []).includes(option);
  }

  protected str(v: unknown): string {
    return typeof v === 'string' ? v : '';
  }

  protected saveFields(after?: () => void): void {
    this.run(
      this.api.saveFieldValues(this.docId(), this.cleanValues()),
      (d) => {
        this.apply(d);
        this.notice.set('Borrador guardado.');
        after?.();
      },
      'No se pudo guardar el borrador.',
    );
  }

  private cleanValues(): Record<string, unknown> {
    const out: Record<string, unknown> = {};
    for (const f of this.editableFields()) {
      const v = this.values()[f.key];
      if (!this.isEmpty(v)) {
        out[f.key] = v;
      }
    }
    return out;
  }

  /** Saves one confirmed group. Only the document is refreshed so unsaved field edits are not lost. */
  protected confirmSelection(c: SelectionConfirm): void {
    this.run(
      this.api.saveSelections(this.docId(), { [c.key]: { codes: c.codes, other: c.other } }),
      (d) => {
        this.doc.set(d);
        this.notice.set('Selección confirmada.');
      },
      'No se pudo confirmar la selección.',
    );
  }

  protected openPreview(): void {
    const show = () =>
      this.run(this.api.preview(this.docId()), (blob) => this.openBlob(blob), 'No se pudo generar la vista previa.', false);
    if (this.dirty()) {
      this.saveFields(show);
    } else {
      show();
    }
  }

  protected issue(): void {
    this.dialog.set(null);
    const doIssue = () =>
      this.run(
        this.api.issue(this.docId()),
        (d) => {
          this.done(d, 'Documento emitido. Ya no se puede modificar.');
          this.refreshClinicalValues();
        },
        'No se pudo emitir el documento.',
        false,
        () => this.refreshClinicalValues(),
      );
    if (this.dirty()) {
      this.saveFields(doIssue);
    } else {
      doIssue();
    }
  }

  // ---- firmas -------------------------------------------------------------------------------------------------------

  protected startSigning(p: ParticipantView): void {
    this.signError.set(null);
    this.signing.set(p);
  }

  protected sign(req: SignRequest): void {
    const p = this.signing();
    if (!p) {
      return;
    }
    this.busy.set(true);
    this.signError.set(null);
    this.api.signInPerson(this.docId(), p.id, req).subscribe({
      next: () => {
        this.signing.set(null);
        this.busy.set(false);
        this.notice.set(`Firma de ${p.fullName} registrada.`);
        this.load();
      },
      error: (err) => {
        this.busy.set(false);
        this.signError.set(errorMessage(err, 'No se pudo registrar la firma.'));
      },
    });
  }

  protected createLink(p: ParticipantView): void {
    this.run(
      this.api.createLink(this.docId(), p.id),
      (issued) => {
        this.link.set({ participant: p, issued });
        this.load();
      },
      'No se pudo crear el enlace de firma.',
    );
  }

  protected revokeLink(p: ParticipantView): void {
    this.run(
      this.api.revokeLink(this.docId(), p.id),
      () => {
        this.link.set(null);
        this.notice.set('Enlace revocado.');
        this.load();
      },
      'No se pudo revocar el enlace.',
    );
  }

  protected copy(text: string): void {
    void globalThis.navigator?.clipboard?.writeText(text).then(() => this.notice.set('Copiado.'));
  }

  protected askReject(p: ParticipantView): void {
    this.rejecting.set(p);
    this.reasonText.set('');
    this.dialog.set('reject');
  }

  protected reject(): void {
    const p = this.rejecting();
    if (!p) {
      return;
    }
    this.dialog.set(null);
    this.run(
      this.api.rejectInPerson(this.docId(), p.id, this.reasonText().trim() || null),
      () => {
        this.notice.set(`Se registró que ${p.fullName} no firma.`);
        this.load();
      },
      'No se pudo registrar el rechazo.',
    );
  }

  protected complete(): void {
    this.run(this.api.complete(this.docId()), (d) => this.done(d, 'Documento cerrado como firmado.'), 'No se pudo cerrar el documento.');
  }

  // ---- ciclo de vida ------------------------------------------------------------------------------------------------

  protected annul(): void {
    this.dialog.set(null);
    this.run(this.api.annul(this.docId(), this.reasonText().trim()), (d) => this.done(d, 'Documento anulado. Sus archivos y evidencias se conservan.'), 'No se pudo anular el documento.');
  }

  protected expire(): void {
    this.dialog.set(null);
    this.run(this.api.expire(this.docId()), (d) => this.done(d, 'Documento marcado como expirado.'), 'No se pudo marcar como expirado.');
  }

  protected askReason(kind: 'annul' | 'revoke-decision', key?: string): void {
    this.reasonText.set('');
    this.revokeKey.set(key ?? null);
    this.dialog.set(kind);
  }

  protected revokeDecision(): void {
    const key = this.revokeKey();
    if (!key) {
      return;
    }
    this.dialog.set(null);
    this.run(
      this.api.revokeDecision(this.docId(), key, this.reasonText().trim()),
      (d) => this.done(d, 'Autorización revocada: queda un registro nuevo y el anterior se conserva.'),
      'No se pudo revocar la autorización.',
    );
  }

  // ---- PDF, verificación, sesiones ------------------------------------------------------------------------------------

  protected download(file: 'final' | 'issued' | 'filled'): void {
    const label = { final: 'firmado', issued: 'emitido', filled: 'copia-diligenciada' }[file];
    this.run(this.api.pdf(this.docId(), file), (blob) => this.saveBlob(blob, `documento-${label}.pdf`), 'No se pudo descargar el PDF.', false);
  }

  protected verify(): void {
    this.run(this.api.verify(this.docId()), (v) => {
      this.verification.set(v);
      this.load();
    }, 'No se pudo verificar el documento.', false);
  }

  protected setSessionDraft(patch: Partial<{ date: string; procedure: string; tooth: string; wire: string }>): void {
    this.sessionDraft.update((d) => ({ ...d, ...patch }));
  }

  protected sessionValid(): boolean {
    const d = this.sessionDraft();
    if (!d.date || !d.procedure.trim()) {
      return false;
    }
    return this.sessionKind() === 'TOOTH' ? /^\d{2}$/.test(d.tooth.trim()) : d.wire.trim().length > 0;
  }

  protected saveSession(): void {
    const d = this.sessionDraft();
    const input: SessionInput = {
      sessionDate: d.date,
      procedureText: d.procedure.trim(),
      toothCode: this.sessionKind() === 'TOOTH' ? Number(d.tooth) : null,
      wireText: this.sessionKind() === 'WIRE' ? d.wire.trim() : null,
    };
    this.dialog.set(null);
    this.run(
      this.api.addSessionControl(this.docId(), input),
      (doc) => {
        this.done(doc, 'Control de sesión registrado.');
        this.sessionDraft.set({ date: '', procedure: '', tooth: '', wire: '' });
      },
      'No se pudo registrar el control de sesión.',
    );
  }

  // ---- utilidades ---------------------------------------------------------------------------------------------------

  private done(d: PatientDocument, message: string): void {
    this.apply(d);
    this.notice.set(message);
    this.loadApproval();
  }

  private run<T>(call: Observable<T>, ok: (value: T) => void, fallback: string, reload = false, onError?: () => void): void {
    this.busy.set(true);
    this.actionError.set(null);
    this.notice.set(null);
    call.subscribe({
      next: (value) => {
        this.busy.set(false);
        ok(value);
        if (reload) {
          this.load();
        }
      },
      error: (err) => {
        this.busy.set(false);
        this.actionError.set(errorMessage(err, fallback));
        this.revealActionError();
        onError?.();
      },
    });
  }

  /** The alert sits at the top of a long page: bring it into view so a refusal is never missed (WCAG: status must be perceivable). */
  private revealActionError(): void {
    setTimeout(() => {
      const alert = this.host.nativeElement.querySelector('.sn-page-head ~ .sn-alert[role="alert"]') as HTMLElement | null;
      alert?.setAttribute('tabindex', '-1');
      alert?.scrollIntoView?.({ block: 'center', behavior: 'smooth' });
      alert?.focus?.({ preventScroll: true });
    });
  }

  private openBlob(blob: Blob): void {
    this.releasePreview();
    this.previewUrl = URL.createObjectURL(blob);
    globalThis.open(this.previewUrl, '_blank', 'noopener');
  }

  private saveBlob(blob: Blob, name: string): void {
    const url = URL.createObjectURL(blob);
    const a = document.createElement('a');
    a.href = url;
    a.download = name;
    a.click();
    setTimeout(() => URL.revokeObjectURL(url), 10_000);
  }

  private releasePreview(): void {
    if (this.previewUrl) {
      URL.revokeObjectURL(this.previewUrl);
      this.previewUrl = null;
    }
  }
}
