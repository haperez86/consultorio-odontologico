import { ChangeDetectionStrategy, Component, OnInit, computed, inject, signal } from '@angular/core';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { SessionService } from '../../../core/auth/session.service';
import { SheetComponent } from '../../../shared/ui/sheet.component';
import { StateMessageComponent } from '../../../shared/ui/state-message.component';
import { StatusBadgeComponent } from '../../../shared/ui/status-badge.component';
import { StickyActionsComponent } from '../../../shared/ui/sticky-actions.component';
import { formatDate, formatDateTime } from '../../../shared/util/format';
import { errorMessage } from '../../../shared/util/http-errors';
import { CLASS_LABEL, TemplateDetail } from '../document.models';
import { DocumentsApi } from '../documents-api.service';
import { isDocx } from './catalog.page';
import { shortHash, versionStatusLabel, versionStatusTone } from './template-labels';

/** Detalle de una plantilla: activación y lista de versiones. */
@Component({
  selector: 'app-template-detail-page',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [RouterLink, SheetComponent, StateMessageComponent, StatusBadgeComponent, StickyActionsComponent],
  templateUrl: './template-detail.page.html',
})
export class TemplateDetailPage implements OnInit {
  private readonly api = inject(DocumentsApi);
  private readonly session = inject(SessionService);
  private readonly templateId = inject(ActivatedRoute).snapshot.paramMap.get('id') ?? '';

  protected readonly classLabel = CLASS_LABEL;
  protected readonly formatDate = formatDate;
  protected readonly formatDateTime = formatDateTime;
  protected readonly shortHash = shortHash;
  protected readonly statusLabel = versionStatusLabel;
  protected readonly statusTone = versionStatusTone;

  /** Activar/desactivar la plantilla exige aprobar plantillas. */
  protected readonly canApprove = computed(() => {
    this.session.user();
    return this.session.hasPermission('template:approve');
  });

  protected readonly status = signal<'loading' | 'ready' | 'error'>('loading');
  protected readonly loadError = signal('');
  protected readonly detail = signal<TemplateDetail | null>(null);
  protected readonly message = signal<string | null>(null);
  protected readonly actionError = signal<string | null>(null);
  protected readonly confirmToggle = signal(false);
  protected readonly busy = signal(false);

  protected readonly uploadOpen = signal(false);
  protected readonly file = signal<File | null>(null);
  protected readonly fileError = signal<string | null>(null);
  protected readonly uploadError = signal<string | null>(null);

  ngOnInit(): void {
    this.load();
  }

  protected load(): void {
    this.status.set('loading');
    this.api.template(this.templateId).subscribe({
      next: (d) => {
        this.detail.set(d);
        this.status.set('ready');
      },
      error: (e) => {
        this.loadError.set(errorMessage(e, 'No se pudo cargar la plantilla.'));
        this.status.set('error');
      },
    });
  }

  protected toggleActive(): void {
    const d = this.detail();
    if (!d || this.busy()) {
      return;
    }
    const target = !d.active;
    this.busy.set(true);
    this.actionError.set(null);
    this.api.setTemplateActive(d.id, target).subscribe({
      next: (updated) => {
        this.busy.set(false);
        this.confirmToggle.set(false);
        this.detail.set(updated);
        this.message.set(target ? 'La plantilla quedó activa.' : 'La plantilla quedó inactiva y no se usará en documentos nuevos.');
      },
      error: (e) => {
        this.busy.set(false);
        this.confirmToggle.set(false);
        this.actionError.set(errorMessage(e, 'No se pudo cambiar el estado de la plantilla.'));
      },
    });
  }

  protected openUpload(): void {
    this.file.set(null);
    this.fileError.set(null);
    this.uploadError.set(null);
    this.uploadOpen.set(true);
  }

  protected onFile(event: Event): void {
    const chosen = (event.target as HTMLInputElement).files?.item(0) ?? null;
    this.file.set(chosen);
    this.fileError.set(this.validate(chosen));
  }

  private validate(file: File | null): string | null {
    if (!file) {
      return 'Selecciona el archivo de la nueva versión.';
    }
    return isDocx(file.name) ? null : 'El archivo debe ser un documento Word (.docx).';
  }

  protected uploadVersion(): void {
    const file = this.file();
    this.fileError.set(this.validate(file));
    if (!file || this.fileError() || this.busy()) {
      return;
    }
    this.busy.set(true);
    this.uploadError.set(null);
    this.api.uploadVersion(this.templateId, file).subscribe({
      next: (v) => {
        this.busy.set(false);
        this.uploadOpen.set(false);
        this.message.set(`Se creó la versión ${v.version.versionNo} como borrador.`);
        this.load();
      },
      error: (e) => {
        this.busy.set(false);
        this.uploadError.set(errorMessage(e, 'No se pudo subir la nueva versión.'));
      },
    });
  }
}
