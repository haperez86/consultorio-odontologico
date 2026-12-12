import { ChangeDetectionStrategy, Component, OnInit, computed, inject, input, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { SessionService } from '../../../core/auth/session.service';
import { StateMessageComponent } from '../../../shared/ui/state-message.component';
import { StatusBadgeComponent } from '../../../shared/ui/status-badge.component';
import { formatDateTime } from '../../../shared/util/format';
import { errorMessage } from '../../../shared/util/http-errors';
import { DocumentSummary, STATUS_LABEL } from '../document.models';
import { DocumentsApi } from '../documents-api.service';
import { statusTone } from './document-status';

/** Documentos del paciente (consentimientos y autorizaciones): lista con estado y acceso al detalle. */
@Component({
  selector: 'app-patient-documents-page',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [RouterLink, StateMessageComponent, StatusBadgeComponent],
  template: `
    <p><a [routerLink]="['/pacientes', id()]">← Volver a la ficha del paciente</a></p>

    <div class="sn-page-head">
      <h1 id="docs-title">Documentos del paciente</h1>
      @if (canIssue()) {
        <a class="sn-btn sn-btn--gold" [routerLink]="['/pacientes', id(), 'documentos', 'nuevo']">Nuevo documento</a>
      }
    </div>

    @switch (status()) {
      @case ('loading') {
        <sn-state kind="loading" message="Cargando documentos…" />
      }
      @case ('error') {
        <sn-state kind="error" [message]="loadError()" (retry)="load()" />
      }
      @default {
        @if (items().length === 0) {
          <sn-state kind="empty" message="Aún no hay documentos para este paciente." />
          @if (canIssue()) {
            <p class="sn-hint">Crea el primero con «Nuevo documento»: elegirás el formato y quiénes deben firmarlo.</p>
          }
        } @else {
          <p class="sn-hint" aria-live="polite">{{ items().length }} documento(s).</p>

          <ul class="sn-cards" aria-labelledby="docs-title">
            @for (d of items(); track d.id) {
              <li class="sn-item-card">
                <h2>
                  <a [routerLink]="['/pacientes', id(), 'documentos', d.id]">{{ d.templateName }}</a>
                </h2>
                <p>Versión {{ d.versionNo }} · creado {{ formatDateTime(d.createdAt) }}</p>
                <p><sn-status-badge [label]="label(d.status)" [tone]="tone(d.status)" /></p>
              </li>
            }
          </ul>

          <div class="sn-table-wrap">
            <table class="sn-table">
              <caption class="sn-visually-hidden">
                Documentos del paciente
              </caption>
              <thead>
                <tr>
                  <th scope="col">Documento</th>
                  <th scope="col">Versión</th>
                  <th scope="col">Creado</th>
                  <th scope="col">Firmado</th>
                  <th scope="col">Estado</th>
                </tr>
              </thead>
              <tbody>
                @for (d of items(); track d.id) {
                  <tr>
                    <th scope="row">
                      <a [routerLink]="['/pacientes', id(), 'documentos', d.id]">{{ d.templateName }}</a>
                    </th>
                    <td>{{ d.versionNo }}</td>
                    <td>{{ formatDateTime(d.createdAt) }}</td>
                    <td>{{ d.completedAt ? formatDateTime(d.completedAt) : '—' }}</td>
                    <td><sn-status-badge [label]="label(d.status)" [tone]="tone(d.status)" /></td>
                  </tr>
                }
              </tbody>
            </table>
          </div>
        }
      }
    }
  `,
})
export class PatientDocumentsPage implements OnInit {
  private readonly api = inject(DocumentsApi);
  private readonly session = inject(SessionService);

  /** Parámetro de ruta :id (paciente). */
  readonly id = input.required<string>();

  protected readonly formatDateTime = formatDateTime;
  protected readonly status = signal<'loading' | 'ready' | 'error'>('loading');
  protected readonly loadError = signal('');
  protected readonly items = signal<DocumentSummary[]>([]);
  protected readonly canIssue = computed(() => {
    this.session.user();
    return this.session.hasPermission('document:issue');
  });

  protected label(status: string): string {
    return STATUS_LABEL[status] ?? status;
  }

  protected tone(status: string) {
    return statusTone(status);
  }

  ngOnInit(): void {
    this.load();
  }

  protected load(): void {
    this.status.set('loading');
    this.api.listForPatient(this.id()).subscribe({
      next: (list) => {
        this.items.set(list);
        this.status.set('ready');
      },
      error: (err) => {
        this.loadError.set(errorMessage(err, 'No se pudieron cargar los documentos.'));
        this.status.set('error');
      },
    });
  }
}
