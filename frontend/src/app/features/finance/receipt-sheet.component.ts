import { ChangeDetectionStrategy, Component, DestroyRef, OnInit, ViewEncapsulation, inject, input, output, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { SheetComponent } from '../../shared/ui/sheet.component';
import { BrandingService } from '../../core/branding/branding.service';
import { errorMessage } from '../../shared/util/http-errors';
import { formatDateTime } from '../../shared/util/format';
import { formatMoney } from '../../shared/util/money';
import { FinanceApi } from './finance-api.service';
import { Receipt } from './finance.models';

/** Comprobante interno de pago, NO fiscal (RF-105): sin datos clínicos. Imprimible con el botón «Imprimir». */
@Component({
  selector: 'app-receipt-sheet',
  changeDetection: ChangeDetectionStrategy.OnPush,
  encapsulation: ViewEncapsulation.None,
  imports: [SheetComponent],
  template: `
    <sn-sheet heading="Comprobante de pago" (closed)="closed.emit()">
      @if (error(); as text) {
        <div class="sn-alert" role="alert">{{ text }}</div>
      } @else if (receipt(); as r) {
        <article class="fin-receipt" aria-labelledby="fin-receipt-title">
          <p class="fin-receipt__clinic">{{ clinicName() }}</p>
          <h3 id="fin-receipt-title">Comprobante {{ r.number }}</h3>
          @if (r.status === 'REVERSED') {
            <p class="sn-notice" role="note">Este pago fue revertido.</p>
          }
          <dl class="sn-dl">
            <div><dt>Fecha</dt><dd>{{ formatDateTime(r.paidAt) }}</dd></div>
            <div><dt>Paciente</dt><dd>{{ r.patientName }}</dd></div>
            <div><dt>Documento</dt><dd>{{ r.patientDocument ?? '—' }}</dd></div>
            <div><dt>Valor recibido</dt><dd>{{ formatMoney(r.amount) }}</dd></div>
            <div><dt>Medio de pago</dt><dd>{{ r.method }}</dd></div>
            <div><dt>Referencia</dt><dd>{{ r.reference ?? '—' }}</dd></div>
            <div><dt>Pagado por</dt><dd>{{ r.payerName ?? r.patientName }}</dd></div>
            <div><dt>Recibido por</dt><dd>{{ r.receivedByName ?? '—' }}</dd></div>
          </dl>
          <h4>Aplicado a</h4>
          @if (r.allocations.length === 0) {
            <p>Sin aplicar a órdenes (saldo a favor).</p>
          } @else {
            <ul>
              @for (a of r.allocations; track a.orderNumber) {
                <li>{{ a.orderNumber }}: {{ formatMoney(a.amount) }}</li>
              }
            </ul>
          }
          <p class="sn-hint" data-test="receipt-notice">{{ r.notice || 'Comprobante interno, no es una factura ni un documento tributario.' }}</p>
        </article>
        <div class="sn-row-actions fin-receipt__actions">
          <button type="button" class="sn-btn sn-btn--gold" (click)="print()">Imprimir</button>
          <button type="button" class="sn-btn sn-btn--ghost" (click)="closed.emit()">Cerrar</button>
        </div>
      } @else {
        <p role="status">Cargando comprobante…</p>
      }
    </sn-sheet>
  `,
  styles: `
    .fin-receipt h3 { margin: 0 0 0.75rem; }
    .fin-receipt__clinic { margin: 0; font-weight: 700; }
    @media print {
      body * { visibility: hidden; }
      .fin-receipt, .fin-receipt * { visibility: visible; }
      .fin-receipt { position: absolute; left: 0; top: 0; width: 100%; padding: 1rem; color: #000; }
      app-receipt-sheet sn-sheet { position: static !important; }
      app-receipt-sheet .sheet { height: auto !important; max-height: none !important; }
      app-receipt-sheet .sheet__body { overflow: visible !important; }
    }
  `,
})
export class ReceiptSheetComponent implements OnInit {
  private readonly destroyRef = inject(DestroyRef);
  private readonly api = inject(FinanceApi);
  private readonly branding = inject(BrandingService);

  readonly paymentId = input.required<string>();
  readonly closed = output<void>();

  protected readonly formatMoney = formatMoney;
  protected readonly formatDateTime = formatDateTime;
  protected readonly receipt = signal<Receipt | null>(null);
  protected readonly error = signal<string | null>(null);

  protected clinicName(): string {
    return this.branding.clinicName();
  }

  ngOnInit(): void {
    this.api.receipt(this.paymentId()).pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: (r) => this.receipt.set(r),
      error: (e) => this.error.set(errorMessage(e, 'No se pudo cargar el comprobante.')),
    });
  }

  protected print(): void {
    window.print();
  }
}
