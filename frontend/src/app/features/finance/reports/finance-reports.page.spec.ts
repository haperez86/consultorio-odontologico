import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { signInWith } from '../../../core/auth/testing';
import { exportFileName, reportParams } from './finance-reports-api.service';
import { FinanceReportsPage } from './finance-reports.page';
import { ReportSummary } from './finance-reports.models';

const SUMMARY: ReportSummary = {
  period: { from: '2026-12-01', to: '2026-12-15' },
  accrued: { agreedValue: '900000', adjustments: '0', ordersCount: 2 },
  cash: { received: '300000', reversals: '0', refunds: '0', netReceived: '300000', expenses: '50000', labPayments: '80000', cashResult: '170000' },
  balances: { receivable: '600000', credit: '0', labPayable: '20000' },
  completeness: { missingLabCosts: 1, netProfitAvailable: false },
  labSection: true,
};

describe('FinanceReportsPage', () => {
  let http: HttpTestingController;

  function render(permissions: string[], summary: ReportSummary = SUMMARY) {
    TestBed.configureTestingModule({ providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
    signInWith(permissions);
    const fixture = TestBed.createComponent(FinanceReportsPage);
    fixture.detectChanges();
    http.expectOne((r) => r.url === '/api/finance/reports/summary').flush(summary);
    fixture.detectChanges();
    return { fixture, el: fixture.nativeElement as HTMLElement };
  }
  afterEach(() => http.verify());

  it('rotula acordado y movimientos de dinero por separado y nunca habla de utilidad como cifra', () => {
    const { el } = render(['finance:report:read', 'finance:lab:read']);
    const text = el.textContent ?? '';
    expect(text).toContain('Acordado (acumulado, no es dinero recibido)');
    expect(text).toContain('Movimientos de dinero del período');
    expect(text).toContain('Saldos al cierre del período');
    expect(text).toContain('Resultado de caja');
    expect(el.querySelector('[data-test="cash-result"]')?.textContent).toContain('170.000');
    expect(el.querySelector('[data-test="agreed"]')?.textContent).toContain('900.000');
    expect(text).toContain('Utilidad neta no disponible');
    expect(text).toContain('sin costo de laboratorio');
    // «utilidad» solo aparece en el aviso de no disponibilidad.
    expect(text.match(/utilidad/gi)?.length).toBe(1);
  });

  it('con labSection=false no muestra cifras de laboratorio', () => {
    const noLab: ReportSummary = { ...SUMMARY, labSection: false, cash: { ...SUMMARY.cash, labPayments: undefined }, balances: { receivable: '1', credit: '0' }, completeness: { netProfitAvailable: false } };
    const { el } = render(['finance:report:read'], noLab);
    expect(el.querySelector('[data-test="lab-payments"]')).toBeNull();
    expect(el.querySelector('[data-test="lab-payable"]')).toBeNull();
    expect(el.textContent).not.toContain('sin costo de laboratorio');
  });

  it('oculta exportar y cartera sin permiso', () => {
    const { el } = render(['finance:report:read']);
    expect(el.querySelector('[data-test="export"]')).toBeNull();
    expect(el.textContent).not.toContain('Cartera');
    expect(el.textContent).not.toContain('Laboratorios');
  });

  it('con permisos muestra exportar y cartera', () => {
    const { el } = render(['finance:report:read', 'finance:report:export', 'finance:report:receivables']);
    expect(el.querySelector('[data-test="export"]')).not.toBeNull();
    expect(el.textContent).toContain('Cartera');
  });

  it('descarga el xlsx con los filtros y nombre descriptivo', () => {
    const create = vi.fn(() => 'blob:x');
    const revoke = vi.fn();
    (URL as unknown as { createObjectURL: unknown }).createObjectURL = create;
    (URL as unknown as { revokeObjectURL: unknown }).revokeObjectURL = revoke;
    const click = vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(() => undefined);
    const { fixture, el } = render(['finance:report:read', 'finance:report:export']);
    (el.querySelector('[data-test="export"]') as HTMLButtonElement).click();
    const req = http.expectOne((r) => r.url === '/api/finance/reports/summary/export');
    expect(req.request.params.get('from')).toMatch(/^\d{4}-\d{2}-01$/);
    expect(req.request.responseType).toBe('blob');
    req.flush(new Blob(['x']));
    fixture.detectChanges();
    expect(click).toHaveBeenCalled();
    expect(el.textContent).toContain('reporte-resumen_');
    click.mockRestore();
  });

  it('muestra mensaje propio en 403 y 422 al exportar', () => {
    const { fixture, el } = render(['finance:report:read', 'finance:report:export']);
    (el.querySelector('[data-test="export"]') as HTMLButtonElement).click();
    http.expectOne((r) => r.url.endsWith('/export')).flush(new Blob([]), { status: 403, statusText: 'Forbidden' });
    fixture.detectChanges();
    expect(el.querySelector('[data-test="export-error"]')?.textContent).toContain('No tienes permiso');
    (el.querySelector('[data-test="export"]') as HTMLButtonElement).click();
    http.expectOne((r) => r.url.endsWith('/export')).flush(new Blob([]), { status: 422, statusText: 'Unprocessable' });
    fixture.detectChanges();
    expect(el.querySelector('[data-test="export-error"]')?.textContent).toContain('revisa los filtros');
  });

  it('carga el libro de caja y la cartera con sus rutas', () => {
    const { fixture, el } = render(['finance:report:read', 'finance:report:receivables']);
    const tabs = Array.from(el.querySelectorAll<HTMLButtonElement>('[role="tab"]'));
    tabs.find((b) => b.textContent?.includes('Libro de caja'))!.click();
    http.expectOne('/api/finance/payment-methods').flush([]);
    http.expectOne((r) => r.url === '/api/finance/reports/cash-movements').flush({
      rows: [
        { date: '2026-12-02', method: 'Efectivo de prueba', in: '100000', out: '0', net: '100000' },
        { date: '2026-12-03', method: 'Transferencia', in: '0', out: '20000', net: '-20000' },
      ],
      totals: { in: '100000', out: '20000', net: '80000' },
    });
    fixture.detectChanges();
    expect(el.querySelectorAll('[data-test="row"]').length).toBe(2);
    // Estructura apilable en móvil: tabla única con data-label en cada celda y en los totales.
    const table = el.querySelector('table.rep-stack')!;
    expect(table.querySelectorAll('tbody td[data-label]').length).toBe(10);
    expect(Array.from(table.querySelectorAll('tbody tr:first-child td')).map((c) => c.getAttribute('data-label'))).toEqual(['Fecha', 'Medio', 'Entradas', 'Salidas', 'Neto']);
    expect(table.querySelectorAll('tfoot td[data-label]').length).toBe(3);
    expect(table.querySelector('tfoot')?.textContent).toContain('Totales');
    expect(table.textContent).toContain('Efectivo de prueba');
    tabs.find((b) => b.textContent?.includes('Cartera'))!.click();
    const req = http.expectOne((r) => r.url === '/api/finance/reports/receivables');
    expect(req.request.params.get('asOf')).toBeTruthy();
    expect(req.request.params.has('from')).toBe(false);
    req.flush({ rows: [] });
    fixture.detectChanges();
    expect(el.textContent).toContain('No hay saldos por cobrar');
  });

  it('muestra error con reintento', () => {
    TestBed.configureTestingModule({ providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
    signInWith(['finance:report:read']);
    const fixture = TestBed.createComponent(FinanceReportsPage);
    fixture.detectChanges();
    http.expectOne((r) => r.url.endsWith('/summary')).flush({}, { status: 500, statusText: 'x' });
    fixture.detectChanges();
    expect((fixture.nativeElement as HTMLElement).querySelector('[role="alert"]')).not.toBeNull();
  });
});

describe('filtros de reportes', () => {
  const PID = '11111111-1111-4111-8111-111111111111';
  const OID = '22222222-2222-4222-8222-222222222222';
  const MID = '33333333-3333-4333-8333-333333333333';

  function setup(perms: string[]) {
    TestBed.configureTestingModule({ providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
    signInWith(perms);
    const fixture = TestBed.createComponent(FinanceReportsPage);
    fixture.detectChanges();
    http.expectOne((r) => r.url.endsWith('/summary')).flush(SUMMARY);
    fixture.detectChanges();
    return { fixture, el: fixture.nativeElement as HTMLElement };
  }
  let http: HttpTestingController;
  afterEach(() => http.verify());

  it('busca paciente, lo selecciona y envía patientId y orderId como UUID; se puede quitar', () => {
    const { fixture, el } = setup(['finance:report:read']);
    const order = el.querySelector('[data-test="order-filter"]') as HTMLSelectElement;
    expect(order.disabled).toBe(true);
    const input = el.querySelector('#rep-patient') as HTMLInputElement;
    input.value = 'ana';
    input.dispatchEvent(new Event('input'));
    (el.querySelector('[data-test="patient-search"]') as HTMLButtonElement).click();
    const search = http.expectOne((r) => r.url === '/api/patients');
    expect(search.request.params.get('q')).toBe('ana');
    search.flush({ items: [{ id: PID, firstName: 'Ana', lastName: 'Prueba', documentNumber: '123' }], page: 0, size: 8, totalElements: 1, totalPages: 1 });
    fixture.detectChanges();
    (el.querySelector('[data-test="patient-option"]') as HTMLButtonElement).click();
    http.expectOne((r) => r.url === '/api/finance/orders' && r.params.get('patientId') === PID).flush([{ id: OID, number: 'OT-000001', status: 'CREADA' }]);
    fixture.detectChanges();
    expect(el.querySelector('[data-test="patient-selected"]')?.textContent).toContain('Ana Prueba');
    const sel = el.querySelector('[data-test="order-filter"]') as HTMLSelectElement;
    expect(sel.disabled).toBe(false);
    sel.value = OID;
    sel.dispatchEvent(new Event('change'));
    (el.querySelector('form') as HTMLFormElement).dispatchEvent(new Event('submit'));
    const req = http.expectOne((r) => r.url === '/api/finance/reports/summary');
    expect(req.request.params.get('patientId')).toBe(PID);
    expect(req.request.params.get('orderId')).toBe(OID);
    req.flush(SUMMARY);
    fixture.detectChanges();
    (el.querySelector('[data-test="patient-clear"]') as HTMLButtonElement).click();
    fixture.detectChanges();
    expect(el.querySelector('[data-test="patient-selected"]')).toBeNull();
    expect((el.querySelector('[data-test="order-filter"]') as HTMLSelectElement).disabled).toBe(true);
  });

  it('el libro de caja filtra por medio de pago con UUID', () => {
    const { fixture, el } = setup(['finance:report:read']);
    Array.from(el.querySelectorAll<HTMLButtonElement>('[role="tab"]')).find((b) => b.textContent?.includes('Libro de caja'))!.click();
    http.expectOne('/api/finance/payment-methods').flush([{ id: MID, code: 'X', label: 'Efectivo de prueba', active: true, requiresReference: false }]);
    http.expectOne((r) => r.url === '/api/finance/reports/cash-movements').flush({ rows: [], totals: { in: '0', out: '0', net: '0' } });
    fixture.detectChanges();
    const sel = el.querySelector('[data-test="method-filter"]') as HTMLSelectElement;
    expect(sel.textContent).toContain('Efectivo de prueba');
    sel.value = MID;
    sel.dispatchEvent(new Event('change'));
    (el.querySelector('form') as HTMLFormElement).dispatchEvent(new Event('submit'));
    const req = http.expectOne((r) => r.url === '/api/finance/reports/cash-movements');
    expect(req.request.params.get('method')).toBe(MID);
    req.flush({ rows: [], totals: { in: '0', out: '0', net: '0' } });
  });

  it('un identificador inválido no llama al backend y avisa en español', () => {
    const { fixture, el } = setup(['finance:report:read', 'finance:report:export']);
    Array.from(el.querySelectorAll<HTMLButtonElement>('[role="tab"]')).find((b) => b.textContent?.includes('Libro de caja'))!.click();
    http.expectOne('/api/finance/payment-methods').flush([{ id: 'no-uuid', code: 'X', label: 'Malo', active: true, requiresReference: false }]);
    http.expectOne((r) => r.url === '/api/finance/reports/cash-movements').flush({ rows: [], totals: { in: '0', out: '0', net: '0' } });
    fixture.detectChanges();
    const sel = el.querySelector('[data-test="method-filter"]') as HTMLSelectElement;
    sel.value = 'no-uuid';
    sel.dispatchEvent(new Event('change'));
    (el.querySelector('form') as HTMLFormElement).dispatchEvent(new Event('submit'));
    (el.querySelector('[data-test="export"]') as HTMLButtonElement).click();
    fixture.detectChanges();
    http.expectNone((r) => r.url.includes('/reports/'));
    expect(el.querySelector('[data-test="filter-error"]')?.textContent).toContain('Medio de pago no válido');
  });
});

describe('helpers de reportes', () => {
  it('reportParams omite vacíos', () => {
    expect(reportParams({ from: '2026-12-01', to: '', patientId: ' ' }).toString()).toBe('from=2026-12-01');
  });
  it('exportFileName incluye fechas', () => {
    expect(exportFileName('cash-movements', { from: '2026-12-01', to: '2026-12-15' })).toBe('reporte-libro-de-caja_2026-12-01_2026-12-15.xlsx');
    expect(exportFileName('receivables', { asOf: '2026-12-15' })).toBe('reporte-cartera_2026-12-15.xlsx');
  });
});
