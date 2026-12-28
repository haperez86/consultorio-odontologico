import { HttpClient } from '@angular/common/http';
import { ChangeDetectionStrategy, Component, DestroyRef, OnInit, inject, input, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';

interface ConsentStatus {
  services: { serviceId: string; serviceName: string; state: 'PENDING' | 'SIGNED' | 'NO_FORMAT'; missing: string[] }[];
  unlinkedProcedures: boolean;
}

/** Warns about the consent of the services of an encounter. Informative: it never disables any action. */
@Component({
  selector: 'app-consent-notice',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @if (failed()) {
      <p class="sn-notice" role="status">No se pudo comprobar el consentimiento. Revísalo en los documentos del paciente.</p>
    } @else if (status(); as s) {
      @if (warns(s)) {
        <div class="sn-notice" role="status">
          <ul>
            @for (item of s.services; track item.serviceId) {
              @if (item.state === 'PENDING') {
                <li><strong>Falta el consentimiento firmado de {{ item.serviceName }}: {{ item.missing.join(', ') }}.</strong></li>
              } @else if (item.state === 'NO_FORMAT') {
                <li>{{ item.serviceName }} no tiene un formato de consentimiento configurado.</li>
              }
            }
            @if (s.unlinkedProcedures) {
              <li>Hay procedimientos sin un servicio asociado: no se puede comprobar su consentimiento.</li>
            }
          </ul>
          @if (closing()) { <p>Puedes cerrar la atención de todas formas.</p> }
        </div>
      }
    }
  `,
  styles: `
    ul { margin: 0; padding-inline-start: var(--sn-space-4); overflow-wrap: anywhere; }
    p { margin-block: var(--sn-space-2) 0; }
  `,
})
export class ConsentNoticeComponent implements OnInit {
  private readonly http = inject(HttpClient);
  private readonly destroyRef = inject(DestroyRef);

  readonly patientId = input.required<string>();
  readonly encounterId = input.required<string>();
  /** True inside the close confirmation. */
  readonly closing = input(false);

  protected readonly status = signal<ConsentStatus | null>(null);
  protected readonly failed = signal(false);

  ngOnInit(): void {
    this.http
      .get<ConsentStatus>(`/api/patients/${this.patientId()}/encounters/${this.encounterId()}/consent-status`)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({ next: (s) => this.status.set(s), error: () => this.failed.set(true) });
  }

  protected warns(s: ConsentStatus): boolean {
    return s.unlinkedProcedures || s.services.some((item) => item.state !== 'SIGNED');
  }
}
