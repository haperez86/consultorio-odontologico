import { ChangeDetectionStrategy, Component, OnInit, computed, inject, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { SessionService } from '../../../core/auth/session.service';
import { SheetComponent } from '../../../shared/ui/sheet.component';
import { StateMessageComponent } from '../../../shared/ui/state-message.component';
import { StatusBadgeComponent } from '../../../shared/ui/status-badge.component';
import { StickyActionsComponent } from '../../../shared/ui/sticky-actions.component';
import { formatDate } from '../../../shared/util/format';
import { errorMessage } from '../../../shared/util/http-errors';
import { CLASS_LABEL, DocClass, TemplateCatalogEntry } from '../document.models';
import { DocumentsApi } from '../documents-api.service';
import { DOC_CLASSES, versionStatusLabel, versionStatusTone } from './template-labels';

type ActiveFilter = 'all' | 'active' | 'inactive';

/** Devuelve true si el nombre del archivo termina en .docx (sin distinguir mayúsculas). */
export function isDocx(name: string): boolean {
  return /\.docx$/i.test(name.trim());
}

/**
 * Catálogo de plantillas documentales. Tarjetas en móvil, tabla desde 768 px.
 * "Subir plantilla" solo con `template:manage` (UX; el backend autoriza).
 */
@Component({
  selector: 'app-catalog-page',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    ReactiveFormsModule,
    RouterLink,
    SheetComponent,
    StateMessageComponent,
    StatusBadgeComponent,
    StickyActionsComponent,
  ],
  templateUrl: './catalog.page.html',
})
export class CatalogPage implements OnInit {
  private readonly api = inject(DocumentsApi);
  private readonly session = inject(SessionService);
  private readonly router = inject(Router);
  private readonly route = inject(ActivatedRoute);
  private readonly fb = inject(FormBuilder);

  protected readonly classLabel = CLASS_LABEL;
  protected readonly classes = DOC_CLASSES;
  protected readonly formatDate = formatDate;
  protected readonly statusLabel = versionStatusLabel;
  protected readonly statusTone = versionStatusTone;

  protected readonly canManage = computed(() => {
    this.session.user();
    return this.session.hasPermission('template:manage');
  });

  protected readonly status = signal<'loading' | 'ready' | 'error'>('loading');
  protected readonly loadError = signal('');
  protected readonly entries = signal<TemplateCatalogEntry[]>([]);
  protected readonly search = signal('');
  protected readonly activeFilter = signal<ActiveFilter>('all');

  protected readonly filtered = computed(() => {
    const text = this.search().trim().toLowerCase();
    const filter = this.activeFilter();
    return this.entries().filter((e) => {
      if (filter === 'active' && !e.active) {
        return false;
      }
      if (filter === 'inactive' && e.active) {
        return false;
      }
      return !text || e.code.toLowerCase().includes(text) || e.name.toLowerCase().includes(text);
    });
  });

  protected readonly uploadOpen = signal(false);
  protected readonly uploading = signal(false);
  protected readonly uploadError = signal<string | null>(null);
  protected readonly file = signal<File | null>(null);
  protected readonly fileError = signal<string | null>(null);

  protected readonly form = this.fb.group({
    code: this.fb.nonNullable.control('', [Validators.required, Validators.maxLength(60)]),
    name: this.fb.nonNullable.control('', [Validators.required, Validators.maxLength(200)]),
    docClass: this.fb.nonNullable.control<DocClass>('PROCEDURE_CONSENT', [Validators.required]),
  });

  ngOnInit(): void {
    this.load();
  }

  protected load(): void {
    this.status.set('loading');
    this.api.catalog().subscribe({
      next: (list) => {
        this.entries.set(list);
        this.status.set('ready');
      },
      error: (e) => {
        this.loadError.set(errorMessage(e, 'No se pudo cargar el catálogo de plantillas.'));
        this.status.set('error');
      },
    });
  }

  /** Quien gestiona plantillas abre el detalle; el resto, la versión vigente en solo lectura. */
  protected link(entry: TemplateCatalogEntry): string[] | null {
    if (this.canManage()) {
      return [entry.id];
    }
    return entry.currentVersionId ? [entry.id, 'versiones', entry.currentVersionId] : null;
  }

  protected openUpload(): void {
    this.form.reset({ code: '', name: '', docClass: 'PROCEDURE_CONSENT' });
    this.file.set(null);
    this.fileError.set(null);
    this.uploadError.set(null);
    this.uploadOpen.set(true);
  }

  protected closeUpload(): void {
    this.uploadOpen.set(false);
  }

  protected onFile(event: Event): void {
    const chosen = (event.target as HTMLInputElement).files?.item(0) ?? null;
    this.file.set(chosen);
    this.fileError.set(this.validateFile(chosen));
  }

  private validateFile(file: File | null): string | null {
    if (!file) {
      return 'Selecciona el archivo de la plantilla.';
    }
    return isDocx(file.name) ? null : 'El archivo debe ser un documento Word (.docx).';
  }

  protected fieldError(name: 'code' | 'name'): string | null {
    const c = this.form.controls[name];
    if (!c.touched || c.valid) {
      return null;
    }
    return c.hasError('required') ? 'Este campo es obligatorio.' : 'El texto es demasiado largo.';
  }

  protected upload(): void {
    this.form.markAllAsTouched();
    const file = this.file();
    this.fileError.set(this.validateFile(file));
    if (this.form.invalid || !file || this.fileError() || this.uploading()) {
      return;
    }
    const v = this.form.getRawValue();
    this.uploading.set(true);
    this.uploadError.set(null);
    this.api.uploadTemplate(v.code.trim(), v.name.trim(), v.docClass, file).subscribe({
      next: (version) => {
        this.uploading.set(false);
        this.uploadOpen.set(false);
        this.load();
        this.router
          .navigate([version.templateId, 'versiones', version.version.id], { relativeTo: this.route })
          .catch(() => undefined);
      },
      error: (e) => {
        this.uploading.set(false);
        this.uploadError.set(errorMessage(e, 'No se pudo subir la plantilla.'));
      },
    });
  }
}
