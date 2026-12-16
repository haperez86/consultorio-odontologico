import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { signInWith } from '../../../core/auth/testing';
import { METHOD, account, payment } from '../finance-fixtures';
import { PatientAccountPage } from './patient-account.page';

const ALL = ['finance:read', 'finance:order:write', 'finance:payment:write', 'finance:payment:void', 'finance:refund', 'finance:config:manage'];
const PATIENT = { id: 'p1', firstName: 'Paciente', lastName: 'Prueba' };

describe('PatientAccountPage', () => {
  let http: HttpTestingController;

  function setup(permissions: string[], acc: object = account(), methods: object[] = [METHOD]) {
    TestBed.configureTestingModule({ providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
    signInWith(permissions);
    const fixture = TestBed.createComponent(PatientAccountPage);
    fixture.componentRef.setInput('id', 'p1');
    fixture.detectChanges();
    http.expectOne('/api/finance/patients/p1/account').flush(acc);
    http.expectOne('/api/patients/p1').flush(PATIENT);
    if (permissions.includes('finance:payment:write') || permissions.includes('finance:refund')) {
      http.expectOne('/api/finance/payment-methods').flush(methods);
    }
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    const click = (text: string) => {
      const b = Array.from(el.querySelectorAll('button')).find((x) => x.textContent?.trim() === text);
      expect(b, `botón «${text}»`).toBeTruthy();
      b!.click();
      fixture.detectChanges();
    };
    return { fixture, el, click };
  }

  afterEach(() => http.verify());

  it('muestra los seis saldos diferenciando valor acordado de dinero recibido', () => {
    const { el } = setup(['finance:read']);
    const text = (k: string) => el.querySelector(`[data-balance="${k}"]`)?.textContent?.replace(/ /g, ' ') ?? '';
    expect(text('agreed')).toContain('Valor acordado');
    expect(text('agreed')).toContain('$ 300.000');
    expect(text('received')).toContain('Dinero recibido');
    expect(text('received')).toContain('$ 175.000');
    expect(text('applied')).toContain('Aplicado a órdenes');
    expect(text('outstanding')).toContain('Saldo pendiente');
    expect(text('outstanding')).toContain('$ 125.000');
    expect(text('credit')).toContain('Saldo a favor');
    expect(text('refunded')).toContain('Devuelto');
    expect(el.textContent).toContain('Paciente Prueba');
  });

  it('lista órdenes (número, estado, acordado, pendiente) y pagos (número, medio, estado)', () => {
    const reversed = payment({ id: 'pay2', number: 'RC-000002', status: 'REVERSED', applied: '0', unapplied: '0', allocations: [], payer: { type: 'OTHER', name: 'Tercero Prueba', document: '123', relationship: 'Madre' } });
    const { el } = setup(['finance:read'], account({ payments: [payment(), reversed] }));
    const order = el.querySelector('[data-test="order-row"]')!;
    expect(order.textContent).toContain('OT-000001');
    expect(order.textContent).toContain('En laboratorio');
    expect(order.textContent).toContain('Acordado');
    expect(order.textContent).toContain('Pendiente');
    const rows = el.querySelectorAll('[data-test="payment-row"]');
    expect(rows.length).toBe(2);
    expect(rows[0].textContent).toContain('RC-000001');
    expect(rows[0].textContent).toContain('Activo');
    expect(rows[0].textContent).toContain('Medio de prueba');
    expect(rows[1].textContent).toContain('Revertido');
    expect(rows[1].textContent).toContain('Tercero Prueba');
    expect(rows[1].textContent).toContain('Madre');
  });

  it('sin permisos de escritura no muestra ninguna acción', () => {
    const { el } = setup(['finance:read']);
    const labels = Array.from(el.querySelectorAll('button')).map((b) => b.textContent?.trim());
    for (const hidden of ['Registrar abono', 'Nueva orden', 'Revertir pago', 'Liberar asignación', 'Devolución']) {
      expect(labels).not.toContain(hidden);
    }
    expect(labels).toContain('Comprobante');
  });

  it('con todos los permisos muestra las acciones', () => {
    const { el } = setup(ALL, account({ payments: [payment({ unapplied: '5000' })] }));
    const labels = Array.from(el.querySelectorAll('button')).map((b) => b.textContent?.trim());
    for (const shown of ['Registrar abono', 'Nueva orden', 'Revertir pago', 'Liberar asignación', 'Devolución', 'Comprobante']) {
      expect(labels).toContain(shown);
    }
  });

  it('muestra estado vacío sin órdenes ni pagos', () => {
    const { el } = setup(['finance:read'], account({ orders: [], payments: [] }));
    expect(el.textContent).toContain('aún no tiene órdenes');
    expect(el.textContent).toContain('aún no tiene pagos');
  });

  it('revertir pago exige motivo y envía la reversión', () => {
    const { fixture, el, click } = setup(ALL);
    click('Revertir pago');
    (el.querySelector('sn-sheet form') as HTMLFormElement).dispatchEvent(new Event('submit')); // sin motivo
    fixture.detectChanges();
    expect(el.textContent).toContain('Indica un motivo');
    http.expectNone('/api/finance/payments/pay1/reverse');
    const area = el.querySelector('sn-sheet textarea') as HTMLTextAreaElement;
    area.value = 'Error de digitación';
    area.dispatchEvent(new Event('input'));
    (el.querySelector('sn-sheet form') as HTMLFormElement).dispatchEvent(new Event('submit'));
    const req = http.expectOne('/api/finance/payments/pay1/reverse');
    expect(req.request.body).toEqual({ reason: 'Error de digitación' });
    req.flush(payment({ status: 'REVERSED' }));
    http.expectOne('/api/finance/patients/p1/account').flush(account());
    fixture.detectChanges();
  });

  it('liberar asignación envía el motivo a la ruta de la asignación', () => {
    const { fixture, el, click } = setup(ALL);
    click('Liberar asignación');
    expect(el.querySelector('sn-sheet')?.textContent).toContain('queda sin aplicar');
    const area = el.querySelector('sn-sheet textarea') as HTMLTextAreaElement;
    area.value = 'Reasignar a otra orden';
    area.dispatchEvent(new Event('input'));
    (el.querySelector('sn-sheet form') as HTMLFormElement).dispatchEvent(new Event('submit'));
    const req = http.expectOne('/api/finance/payments/pay1/allocations/al1/release');
    expect(req.request.body).toEqual({ reason: 'Reasignar a otra orden' });
    req.flush(payment());
    http.expectOne('/api/finance/patients/p1/account').flush(account());
    fixture.detectChanges();
  });

  it('devolución solo ofrece dinero no aplicado y no supera lo disponible', () => {
    const { fixture, el, click } = setup(ALL, account({ payments: [payment({ unapplied: '5000', applied: '95000' })] }));
    click('Devolución');
    expect(el.querySelector('sn-sheet')?.textContent?.replace(/\u00a0/g, ' ')).toContain('$ 5.000');
    const set = (sel: string, v: string) => {
      const i = el.querySelector(sel) as HTMLInputElement;
      i.value = v;
      i.dispatchEvent(new Event('input'));
      i.dispatchEvent(new Event('change'));
    };
    set('#ref-amount', '6000');
    set('#ref-method', 'm1');
    set('#ref-reason', 'Cobro de más');
    (el.querySelector('sn-sheet form') as HTMLFormElement).dispatchEvent(new Event('submit'));
    fixture.detectChanges();
    expect(el.textContent).toContain('Supera el dinero no aplicado');
    http.expectNone('/api/finance/refunds');
    set('#ref-amount', '5000');
    (el.querySelector('sn-sheet form') as HTMLFormElement).dispatchEvent(new Event('submit'));
    const req = http.expectOne('/api/finance/refunds');
    expect(req.request.body).toEqual({ paymentId: 'pay1', amount: '5000', methodId: 'm1', reference: null, reason: 'Cobro de más' });
    req.flush({});
    http.expectOne('/api/finance/patients/p1/account').flush(account());
  });

  it('el comprobante se muestra como no fiscal', () => {
    const { fixture, el, click } = setup(['finance:read']);
    click('Comprobante');
    http.expectOne('/api/finance/payments/pay1/receipt').flush({
      number: 'RC-000001', paidAt: '2026-03-01T15:00:00Z', patientName: 'Paciente Prueba', patientDocument: 'CC 0001',
      amount: '100000', method: 'Medio de prueba', reference: null, payerName: null,
      allocations: [{ orderNumber: 'OT-000001', amount: '100000' }], receivedByName: 'Auxiliar de Prueba', status: 'ACTIVE',
    });
    fixture.detectChanges();
    expect(el.textContent).toContain('Comprobante RC-000001');
    expect(el.textContent).toContain('no es una factura');
    expect(el.textContent).toContain('OT-000001');
    expect(el.textContent).not.toContain('Sonrisa');
  });

  it('error de carga ofrece reintentar', () => {
    TestBed.configureTestingModule({ providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
    signInWith(['finance:read']);
    const fixture = TestBed.createComponent(PatientAccountPage);
    fixture.componentRef.setInput('id', 'p1');
    fixture.detectChanges();
    http.expectOne('/api/finance/patients/p1/account').flush({ detail: 'Paciente no encontrado.' }, { status: 404, statusText: 'x' });
    http.expectOne('/api/patients/p1').flush({}, { status: 404, statusText: 'x' });
    fixture.detectChanges();
    expect((fixture.nativeElement as HTMLElement).textContent).toContain('Paciente no encontrado.');
    expect((fixture.nativeElement as HTMLElement).textContent).toContain('Reintentar');
  });

  it('revertir un pago con devoluciones muestra el detalle del servidor (HAS_REFUNDS)', () => {
    const { fixture, el, click } = setup(ALL);
    click('Revertir pago');
    const area = el.querySelector('sn-sheet textarea') as HTMLTextAreaElement;
    area.value = 'Error de digitación';
    area.dispatchEvent(new Event('input'));
    (el.querySelector('sn-sheet form') as HTMLFormElement).dispatchEvent(new Event('submit'));
    http
      .expectOne('/api/finance/payments/pay1/reverse')
      .flush({ detail: 'El pago tiene devoluciones registradas y no puede anularse.', code: 'HAS_REFUNDS' }, { status: 409, statusText: 'Conflict' });
    fixture.detectChanges();
    expect(el.querySelector('sn-sheet')?.textContent).toContain('devoluciones registradas');
  });

  it('un pago revertido muestra su motivo y no ofrece acciones de crédito', () => {
    const reversed = payment({ status: 'REVERSED', unapplied: '100000', reversal: { reason: 'Error de digitación', actorName: 'Admin de Prueba', at: '2026-03-02T15:00:00Z' } });
    const { el } = setup(ALL, account({ payments: [reversed] }));
    expect(el.querySelector('[data-test="reversal-info"]')?.textContent).toContain('Error de digitación');
    expect(el.querySelector('[data-test="apply-credit"]')).toBeNull();
  });

  it('aplicar saldo a favor asigna el dinero sin aplicar a una orden con saldo', () => {
    const credit = payment({ applied: '40000', unapplied: '60000' });
    const { fixture, el, click } = setup(ALL, account({ payments: [credit] }));
    click('Aplicar saldo a favor');
    expect(el.querySelector('[data-test="credit-available"]')?.textContent?.replace(/\u00a0/g, ' ')).toContain('$ 60.000');
    const input = el.querySelector('#cr-o1') as HTMLInputElement;
    input.value = '200000'; // supera el saldo y el crédito
    input.dispatchEvent(new Event('input'));
    fixture.detectChanges();
    expect(el.querySelector('[data-test="credit-over"]')).not.toBeNull();
    input.value = '60000';
    input.dispatchEvent(new Event('input'));
    fixture.detectChanges();
    (el.querySelector('sn-sheet form') as HTMLFormElement).dispatchEvent(new Event('submit'));
    const req = http.expectOne('/api/finance/payments/pay1/allocations');
    expect(req.request.body).toEqual({ allocations: [{ orderId: 'o1', amount: '60000' }] });
    req.flush(credit);
    http.expectOne('/api/finance/patients/p1/account').flush(account());
    fixture.detectChanges();
  });

  it('sin finance:payment:write o sin saldo a favor no ofrece aplicar crédito', () => {
    const credit = payment({ unapplied: '60000' });
    const { el } = setup(['finance:read'], account({ payments: [credit] }));
    expect(el.querySelector('[data-test="apply-credit"]')).toBeNull();
  });

  it('el comprobante usa la leyenda no fiscal del servidor', () => {
    const { fixture, el, click } = setup(['finance:read']);
    click('Comprobante');
    http.expectOne('/api/finance/payments/pay1/receipt').flush({
      number: 'RC-000001', paidAt: '2026-03-01T15:00:00Z', patientName: 'Paciente Prueba', patientDocument: null,
      amount: '100000', method: 'Medio de prueba', reference: null, payerName: null, allocations: [], receivedByName: null,
      status: 'ACTIVE', notice: 'Leyenda de prueba del servidor.',
    });
    fixture.detectChanges();
    expect(el.querySelector('[data-test="receipt-notice"]')?.textContent).toContain('Leyenda de prueba del servidor.');
  });
});
