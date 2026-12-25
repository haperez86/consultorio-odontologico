import { ChangeDetectionStrategy, Component, DestroyRef, computed, effect, inject, input, signal, untracked } from '@angular/core';
import { NgTemplateOutlet } from '@angular/common';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { RouterLink } from '@angular/router';
import { PdfFrameComponent } from '../../../shared/ui/pdf-frame.component';
import { SheetComponent } from '../../../shared/ui/sheet.component';
import { StateMessageComponent } from '../../../shared/ui/state-message.component';
import { StatusBadgeComponent } from '../../../shared/ui/status-badge.component';
import { formatDateTime } from '../../../shared/util/format';
import { errorMessage } from '../../../shared/util/http-errors';
import { DocumentSummary, ROLE_LABEL, STATUS_LABEL, Verification } from '../document.models';
import { DocumentsApi } from '../documents-api.service';
import { CLASSIFICATION_LABEL, LINK_SCOPE_LABEL, participantStatusLabel, statusTone } from './document-status';

export type LinkedMode = 'history' | 'item';
export type LinkedFilter = 'ALL' | 'PATIENT' | 'HISTORY' | 'TREATMENT_ITEM' | 'UNLINKED';

interface FileState {
  busy: boolean;
  error: string | null;
  verification: Verification | null;
}

/**
 * Documentos vinculados (V23): lista de metadatos del MISMO documento oficial, tanto en la historia clínica como en un
 * procedimiento del plan. Nunca copia archivos: ver, descargar y verificar usan el único PDF oficial del documento.
 * Los históricos sin asociación se muestran aparte y no se pueden editar ni mover desde aquí.
 */
@Component({
  selector: 'sn-linked-documents',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [NgTemplateOutlet, PdfFrameComponent, RouterLink, SheetComponent, StateMessageComponent, StatusBadgeComponent],
  templateUrl: './linked-documents.component.html',
  styleUrl: './linked-documents.component.scss',
})
export class LinkedDocumentsComponent {
  private readonly api = inject(DocumentsApi);
  private readonly destroyRef = inject(DestroyRef);

  readonly patientId = input.required<string>();
  readonly treatmentItemId = input<string | null>(null);
  readonly mode = input<LinkedMode>('history');

  protected readonly state = signal<'loading' | 'ready' | 'error'>('loading');
  protected readonly loadError = signal('');
  protected readonly documents = signal<DocumentSummary[]>([]);
  protected readonly filter = signal<LinkedFilter>('ALL');
  protected readonly files = signal<Record<string, FileState>>({});

  /** PDF abierto en el visor de la aplicación. */
  protected readonly viewing = signal<{ doc: DocumentSummary; blob: Blob } | null>(null);

  protected readonly filters: { id: LinkedFilter; label: string }[] = [
    { id: 'ALL', label: 'Todos' },
    { id: 'PATIENT', label: 'Generales del paciente' },
    { id: 'HISTORY', label: 'De la historia' },
    { id: 'TREATMENT_ITEM', label: 'De un procedimiento' },
    { id: 'UNLINKED', label: 'Sin asociación' },
  ];

  /** Histórico sin asociación: se conserva sin cambios y nunca se ofrece asociarlo. */
  private isHistoric(d: DocumentSummary): boolean {
    return d.classification === 'UNLINKED' && d.linkScope !== 'PATIENT';
  }

  protected readonly historic = computed(() => (this.mode() === 'history' ? this.documents().filter((d) => this.isHistoric(d)) : []));

  protected readonly visible = computed(() => {
    const f = this.filter();
    const list = this.mode() === 'history' ? this.documents().filter((d) => !this.isHistoric(d)) : this.documents();
    if (this.mode() === 'item' || f === 'ALL') {
      return list;
    }
    if (f === 'UNLINKED') {
      return [];
    }
    if (f === 'PATIENT') {
      return list.filter((d) => d.linkScope === 'PATIENT');
    }
    return list.filter((d) => d.classification === f);
  });

  constructor() {
    effect(() => {
      this.patientId();
      this.treatmentItemId();
      this.mode();
      untracked(() => this.load());
    });
  }

  protected load(): void {
    this.state.set('loading');
    const item = this.mode() === 'item' ? this.treatmentItemId() : null;
    this.api.listForPatient(this.patientId(), item ?? undefined).pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: (list) => {
        this.documents.set(list);
        this.state.set('ready');
      },
      error: (err) => {
        this.loadError.set(errorMessage(err, 'No se pudieron cargar los documentos.'));
        this.state.set('error');
      },
    });
  }

  // ---- presentación ----
  protected statusLabel(s: string): string {
    return STATUS_LABEL[s] ?? s;
  }
  protected tone(s: string) {
    return statusTone(s);
  }
  protected when(iso: string | null | undefined): string {
    return formatDateTime(iso);
  }
  protected roleLabel(r: string): string {
    return ROLE_LABEL[r] ?? r;
  }
  protected readonly participantLabel = participantStatusLabel;
  protected classification(d: DocumentSummary): string {
    return CLASSIFICATION_LABEL[d.classification ?? 'UNLINKED'];
  }
  protected scope(d: DocumentSummary): string | null {
    return d.linkScope ? LINK_SCOPE_LABEL[d.linkScope] : null;
  }

  /** Archivo oficial: el final firmado cuando existe; si no, el emitido. Sin ninguno (borrador) no hay PDF que ver. */
  protected officialFile(d: DocumentSummary): 'final' | 'issued' | null {
    if (d.finalPdfSha256) {
      return 'final';
    }
    return d.unsignedPdfSha256 ? 'issued' : null;
  }
  protected sha(d: DocumentSummary): string | null {
    return d.finalPdfSha256 ?? d.unsignedPdfSha256 ?? null;
  }
  protected shortSha(sha: string): string {
    return sha.slice(0, 12) + '…';
  }

  protected fileState(id: string): FileState {
    return this.files()[id] ?? { busy: false, error: null, verification: null };
  }

  private patchFile(id: string, patch: Partial<FileState>): void {
    this.files.update((m) => ({ ...m, [id]: { ...this.fileState(id), ...patch } }));
  }

  protected setFilter(f: LinkedFilter): void {
    this.filter.set(f);
  }

  // ---- PDF oficial ----
  protected view(d: DocumentSummary): void {
    this.fetchPdf(d, 'inline', (blob) => {
      this.viewing.set({ doc: d, blob });
    });
  }

  protected download(d: DocumentSummary): void {
    const label = this.officialFile(d) === 'final' ? 'firmado' : 'emitido';
    this.fetchPdf(d, 'attachment', (blob) => {
      const url = URL.createObjectURL(blob);
      const a = document.createElement('a');
      a.href = url;
      a.download = `documento-${label}.pdf`;
      a.click();
      setTimeout(() => URL.revokeObjectURL(url), 10_000);
    });
  }

  private fetchPdf(d: DocumentSummary, disposition: 'inline' | 'attachment', then: (blob: Blob) => void): void {
    const file = this.officialFile(d);
    if (!file || this.fileState(d.id).busy) {
      return;
    }
    this.patchFile(d.id, { busy: true, error: null });
    this.api.pdf(d.id, file, disposition).pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: (blob) => {
        this.patchFile(d.id, { busy: false });
        then(blob);
      },
      error: (err) => this.patchFile(d.id, { busy: false, error: errorMessage(err, 'No se pudo obtener el PDF.') }),
    });
  }

  protected verify(d: DocumentSummary): void {
    if (this.fileState(d.id).busy) {
      return;
    }
    this.patchFile(d.id, { busy: true, error: null });
    this.api.verify(d.id).pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: (v) => this.patchFile(d.id, { busy: false, verification: v }),
      error: (err) => this.patchFile(d.id, { busy: false, error: errorMessage(err, 'No se pudo verificar el documento.') }),
    });
  }
}
