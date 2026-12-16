import { HttpErrorResponse, provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { FinanceApi, errorCode } from './finance-api.service';

describe('FinanceApi (contrato F1 + F2)', () => {
  let api: FinanceApi;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    api = TestBed.inject(FinanceApi);
    http = TestBed.inject(HttpTestingController);
  });
  afterEach(() => http.verify());

  function expectCall(method: string, url: string, body?: unknown) {
    const req = http.expectOne((r) => r.url === url && r.method === method);
    if (body !== undefined) {
      expect(req.request.body).toEqual(body);
    }
    req.flush({});
    return req;
  }

  it('consulta la cuenta del paciente', () => {
    api.account('p1').subscribe();
    expectCall('GET', '/api/finance/patients/p1/account');
  });

  it('lista órdenes con filtros y obtiene una', () => {
    api.listOrders({ patientId: 'p1', status: 'CREADA' }).subscribe();
    const req = http.expectOne((r) => r.url === '/api/finance/orders');
    expect(req.request.params.get('patientId')).toBe('p1');
    expect(req.request.params.get('status')).toBe('CREADA');
    req.flush([]);
    api.order('o1').subscribe();
    expectCall('GET', '/api/finance/orders/o1');
  });

  it('crea orden, transición, ajuste y cancelación con los cuerpos del contrato', () => {
    const items = [{ serviceId: 's1', description: 'x', quantity: 1, unitAmount: '700000' }];
    api.createOrder({ patientId: 'p1', description: 'd', items, idempotencyKey: 'k' }).subscribe();
    expectCall('POST', '/api/finance/orders', { patientId: 'p1', description: 'd', items, idempotencyKey: 'k' });
    api.transition('o1', { toStatus: 'ENTREGADA', receivedByName: 'N', confirmDeliveryWithBalance: true }).subscribe();
    expectCall('POST', '/api/finance/orders/o1/transition', { toStatus: 'ENTREGADA', receivedByName: 'N', confirmDeliveryWithBalance: true });
    api.adjust('o1', { kind: 'DECREASE', amount: '1250.50', reason: 'motivo' }).subscribe();
    expectCall('POST', '/api/finance/orders/o1/adjustments', { kind: 'DECREASE', amount: '1250.50', reason: 'motivo' });
    api.cancel('o1', { reason: 'motivo', paymentsDisposition: 'CREDIT' }).subscribe();
    expectCall('POST', '/api/finance/orders/o1/cancel', { reason: 'motivo', paymentsDisposition: 'CREDIT' });
  });

  it('registra pago, revierte, libera asignación, devuelve y pide comprobante', () => {
    const body = {
      patientId: 'p1', amount: '100', methodId: 'm1', payer: { type: 'PATIENT' as const },
      allocations: [{ orderId: 'o1', amount: '100' }], idempotencyKey: 'k',
    };
    api.createPayment(body).subscribe();
    expectCall('POST', '/api/finance/payments', body);
    api.payment('pay1').subscribe();
    expectCall('GET', '/api/finance/payments/pay1');
    api.applyCredit('pay1', [{ orderId: 'o1', amount: '5' }]).subscribe();
    expectCall('POST', '/api/finance/payments/pay1/allocations', { allocations: [{ orderId: 'o1', amount: '5' }] });
    api.reversePayment('pay1', 'motivo').subscribe();
    expectCall('POST', '/api/finance/payments/pay1/reverse', { reason: 'motivo' });
    api.releaseAllocation('pay1', 'al1', 'motivo').subscribe();
    expectCall('POST', '/api/finance/payments/pay1/allocations/al1/release', { reason: 'motivo' });
    api.refund({ paymentId: 'pay1', amount: '10', methodId: 'm1', reason: 'motivo' }).subscribe();
    expectCall('POST', '/api/finance/refunds', { paymentId: 'pay1', amount: '10', methodId: 'm1', reason: 'motivo' });
    api.receipt('pay1').subscribe();
    expectCall('GET', '/api/finance/payments/pay1/receipt');
  });

  it('administra medios de pago y categorías', () => {
    api.paymentMethods().subscribe();
    expectCall('GET', '/api/finance/payment-methods');
    api.createPaymentMethod({ code: 'X', label: 'X' }).subscribe();
    expectCall('POST', '/api/finance/payment-methods', { code: 'X', label: 'X' });
    api.updatePaymentMethod('m1', { label: 'Y', active: false }).subscribe();
    expectCall('PUT', '/api/finance/payment-methods/m1', { label: 'Y', active: false });
    api.serviceCategories().subscribe();
    expectCall('GET', '/api/finance/service-categories');
    api.createServiceCategory({ code: 'C', label: 'C' }).subscribe();
    expectCall('POST', '/api/finance/service-categories', { code: 'C', label: 'C' });
    api.updateServiceCategory('c1', { label: 'D', active: true }).subscribe();
    expectCall('PUT', '/api/finance/service-categories/c1', { label: 'D', active: true });
  });

  it('extrae el código de negocio de un ProblemDetail', () => {
    const err = new HttpErrorResponse({ status: 409, error: { code: 'POSSIBLE_DUPLICATE', detail: 'x' } });
    expect(errorCode(err)).toBe('POSSIBLE_DUPLICATE');
    expect(errorCode(new HttpErrorResponse({ status: 500 }))).toBeNull();
    expect(errorCode('otro')).toBeNull();
  });
});
