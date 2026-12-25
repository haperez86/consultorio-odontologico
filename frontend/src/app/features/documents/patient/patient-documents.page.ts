import { ChangeDetectionStrategy, Component, DestroyRef, computed, effect, inject, input, signal, untracked } from '@angular/core';
import { RouterLink } from '@angular/router';
import { Subscription } from 'rxjs';
import { SessionService } from '../../../core/auth/session.service';
import { FilterBarComponent } from '../../../shared/ui/filter-bar.component';
import { IconComponent } from '../../../shared/ui/icon.component';
import { StateMessageComponent } from '../../../shared/ui/state-message.component';
import { StatusBadgeComponent } from '../../../shared/ui/status-badge.component';
import { errorMessage } from '../../../shared/util/http-errors';
import { CLASS_LABEL, DocClass, DocumentSummary, ROLE_LABEL, STATUS_LABEL } from '../document.models';
import { DocumentsApi } from '../documents-api.service';
import { DocumentPatientComponent } from './document-patient.component';
import { DOCUMENT_GROUPS, OPEN_STATUSES, documentDate, statusTone } from './document-status';

/** Sin distinguir mayúsculas ni tildes. */
const plain = (text: string) => text.normalize('NFD').replace(/\p{M}/gu, '').toLowerCase().trim();

/**
 * Documentos de un paciente, agrupados por lo que falta hacer. La búsqueda y los filtros actúan sobre la lista ya recibida
 * (el servidor la entrega completa) y no se guardan en la dirección ni en el navegador.
 */
@Component({
  selector: 'app-patient-documents-page',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [DocumentPatientComponent, FilterBarComponent, IconComponent, RouterLink, StateMessageComponent, StatusBadgeComponent],
  templateUrl: './patient-documents.page.html',
  styleUrl: './patient-documents.page.scss',
})
export class PatientDocumentsPage {
  private readonly api = inject(DocumentsApi);
  private readonly session = inject(SessionService);

  /** Parámetro de ruta :id (paciente). */
  readonly id = input.required<string>();

  protected readonly classLabel = CLASS_LABEL;
  protected readonly date = documentDate;
  protected readonly status = signal<'loading' | 'ready' | 'error'>('loading');
  protected readonly loadError = signal('');
  protected readonly items = signal<DocumentSummary[]>([]);
  /** Tipo de cada formato, por código. Sale del catálogo: la lista del servidor no lo incluye. */
  private readonly classes = signal<Record<string, DocClass>>({});
  protected readonly search = signal('');
  protected readonly statusFilter = signal('');
  protected readonly typeFilter = signal('');
  private requests = new Subscription();

  protected readonly canIssue = computed(() => {
    this.session.user();
    return this.session.hasPermission('document:issue');
  });

  protected readonly fallbackName = computed(
    () => this.items().flatMap((d) => d.participants ?? []).find((p) => p.role === 'PATIENT')?.fullName ?? null,
  );
  protected readonly statuses = computed(() => Object.keys(STATUS_LABEL).filter((s) => this.items().some((d) => d.status === s)));
  protected readonly types = computed(() => (Object.keys(CLASS_LABEL) as DocClass[]).filter((t) => this.items().some((d) => this.typeOf(d) === t)));
  protected readonly activeCount = computed(() => [this.statusFilter(), this.typeFilter()].filter(Boolean).length);
  protected readonly filtered = computed(() => this.activeCount() > 0 || !!plain(this.search()));

  protected readonly groups = computed(() => {
    const text = plain(this.search());
    const visible = this.items().filter(
      (d) =>
        (!this.statusFilter() || d.status === this.statusFilter()) &&
        (!this.typeFilter() || this.typeOf(d) === this.typeFilter()) &&
        plain(d.templateName).includes(text),
    );
    return DOCUMENT_GROUPS.map((g) => ({ ...g, items: visible.filter((d) => g.statuses.includes(d.status)) })).filter((g) => g.items.length > 0);
  });
  protected readonly visibleCount = computed(() => this.groups().reduce((n, g) => n + g.items.length, 0));

  protected readonly summary = computed(() => {
    const total = this.items().length;
    const noun = total === 1 ? 'documento' : 'documentos';
    if (!this.filtered()) {
      return `${total} ${noun}`;
    }
    const applied = [this.statusFilter() && this.label(this.statusFilter()), this.typeFilter() && CLASS_LABEL[this.typeFilter()]].filter(Boolean);
    return [`${this.visibleCount()} de ${total} ${noun}`, ...applied].join(' · ');
  });

  constructor() {
    // El historial puede pasar de un paciente a otro sin salir de esta pantalla: nada del anterior debe quedar a la vista.
    effect(() => {
      this.id();
      untracked(() => {
        this.clearFilters();
        this.load();
      });
    });
    inject(DestroyRef).onDestroy(() => this.requests.unsubscribe());
  }

  protected label(status: string): string {
    return STATUS_LABEL[status] ?? status;
  }

  protected tone(status: string) {
    return statusTone(status);
  }

  private typeOf(d: DocumentSummary): DocClass | undefined {
    return this.classes()[d.templateCode];
  }

  /** Tipo y, si espera firmas, los firmantes obligatorios que faltan. */
  protected detailText(d: DocumentSummary): string {
    const type = this.typeOf(d);
    const missing = OPEN_STATUSES.includes(d.status)
      ? (d.participants ?? []).filter((p) => p.required && p.status === 'PENDING' && !this.representativeActs(d, p.role)).map((p) => (ROLE_LABEL[p.role] ?? p.role).toLowerCase())
      : [];
    return [type ? `${CLASS_LABEL[type]}, versión ${d.versionNo}` : `Versión ${d.versionNo}`, missing.length > 0 ? `Falta la firma: ${missing.join(', ')}` : ''].filter(Boolean).join(' · ');
  }

  /** Por un menor firma su representante: el espacio del paciente no está pendiente (igual que en el detalle). */
  private representativeActs(d: DocumentSummary, role: string): boolean {
    return role === 'PATIENT' && (d.participants ?? []).some((p) => p.role === 'LEGAL_REPRESENTATIVE');
  }

  protected clearFilters(): void {
    this.search.set('');
    this.statusFilter.set('');
    this.typeFilter.set('');
  }

  protected load(): void {
    this.requests.unsubscribe();
    this.requests = new Subscription();
    this.status.set('loading');
    this.items.set([]);
    this.requests.add(
      this.api.listForPatient(this.id()).subscribe({
        next: (list) => {
          this.items.set(list);
          this.status.set('ready');
        },
        error: (err) => {
          this.loadError.set(errorMessage(err, 'No se pudieron cargar los documentos.'));
          this.status.set('error');
        },
      }),
    );
    if (this.canIssue() || this.session.hasPermission('template:manage')) {
      // Sin el catálogo la lista sigue sirviendo: solo faltan el tipo y su filtro.
      this.requests.add(
        this.api.catalog().subscribe({
          next: (list) => this.classes.set(Object.fromEntries(list.map((t) => [t.code, t.docClass]))),
          error: () => this.classes.set({}),
        }),
      );
    }
  }
}
