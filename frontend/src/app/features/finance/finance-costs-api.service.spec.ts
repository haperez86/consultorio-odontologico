import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { FinanceApi } from './finance-api.service';

describe('FinanceApi (contrato F3 gastos + F4 laboratorios + verificación)', () => {
  let api: FinanceApi;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    api = TestBed.inject(FinanceApi);
    http = TestBed.inject(HttpTestingController);
  });
  afterEach(() => http.verify());

  function call(method: string, url: string, body?: unknown) {
    const req = http.expectOne((r) => r.url === url && r.method === method);
    if (body !== undefined) {
      expect(req.request.body).toEqual(body);
    }
    req.flush({});
    return req;
  }

  it('verify-balances acepta un filtro opcional por paciente', () => {
    api.verifyBalances().subscribe();
    const all = http.expectOne((r) => r.url === '/api/finance/verify-balances');
    expect(all.request.params.has('patientId')).toBe(false);
    all.flush([]);
    api.verifyBalances('p1').subscribe();
    const one = http.expectOne((r) => r.url === '/api/finance/verify-balances');
    expect(one.request.params.get('patientId')).toBe('p1');
    one.flush([]);
  });

  it('categorías y gastos usan las rutas y cuerpos del contrato', () => {
    api.expenseCategories().subscribe();
    call('GET', '/api/finance/expense-categories');
    api.createExpenseCategory({ code: 'C', label: 'L' }).subscribe();
    call('POST', '/api/finance/expense-categories', { code: 'C', label: 'L' });
    api.updateExpenseCategory('c1', { label: 'L', active: false }).subscribe();
    call('PUT', '/api/finance/expense-categories/c1', { label: 'L', active: false });
    const body = { expenseDate: '2026-03-10', concept: 'c', categoryId: 'c1', amount: '10.50', methodId: 'm1', responsibleName: 'r', idempotencyKey: 'k' };
    api.createExpense(body).subscribe();
    call('POST', '/api/finance/expenses', body);
    api.voidExpense('e1', 'motivo').subscribe();
    call('POST', '/api/finance/expenses/e1/void', { reason: 'motivo' });
    api.expenses({ from: '2026-03-01', to: '2026-03-31', categoryId: 'c1', includeVoided: false }).subscribe();
    const list = http.expectOne((r) => r.url === '/api/finance/expenses' && r.method === 'GET');
    expect(list.request.params.get('includeVoided')).toBe('false');
    expect(list.request.params.get('categoryId')).toBe('c1');
    list.flush([]);
  });

  it('el adjunto se sube como multipart y se descarga como blob', () => {
    const file = new File(['x'], 'recibo.pdf', { type: 'application/pdf' });
    api.uploadExpenseAttachment('e1', file).subscribe();
    const up = http.expectOne('/api/finance/expenses/e1/attachment');
    expect(up.request.method).toBe('POST');
    expect(up.request.body instanceof FormData).toBe(true);
    up.flush({});
    api.expenseAttachment('e1').subscribe();
    const down = http.expectOne('/api/finance/expenses/e1/attachment');
    expect(down.request.method).toBe('GET');
    expect(down.request.responseType).toBe('blob');
    down.flush(new Blob(['x']));
  });

  it('laboratorios, trabajos, costos, fechas y pagos usan las rutas y cuerpos del contrato', () => {
    api.laboratories().subscribe();
    call('GET', '/api/finance/laboratories');
    api.createLaboratory({ name: 'n' }).subscribe();
    call('POST', '/api/finance/laboratories', { name: 'n' });
    api.updateLaboratory('l1', { name: 'n', active: false }).subscribe();
    call('PUT', '/api/finance/laboratories/l1', { name: 'n', active: false });
    api.laboratoryBalance('l1').subscribe();
    call('GET', '/api/finance/laboratories/l1/balance');
    api.labOrder('lo1').subscribe();
    call('GET', '/api/finance/lab-orders/lo1');
    const create = { workOrderId: 'o1', laboratoryId: 'l1', agreedCost: '1000' };
    api.createLabOrder(create).subscribe();
    call('POST', '/api/finance/lab-orders', create);
    api.setLabOrderDates('lo1', { receivedOn: '2026-03-10', reason: 'r' }).subscribe();
    call('PUT', '/api/finance/lab-orders/lo1/dates', { receivedOn: '2026-03-10', reason: 'r' });
    api.addLabCost('lo1', { amount: '2000', kind: 'ADJUSTED', reason: 'r' }).subscribe();
    call('POST', '/api/finance/lab-orders/lo1/costs', { amount: '2000', kind: 'ADJUSTED', reason: 'r' });
    const pay = { laboratoryId: 'l1', amount: '100', methodId: 'm1', allocations: [{ labOrderId: 'lo1', amount: '100' }], idempotencyKey: 'k' };
    api.createLabPayment(pay).subscribe();
    call('POST', '/api/finance/lab-payments', pay);
    api.voidLabPayment('lp1', 'motivo').subscribe();
    call('POST', '/api/finance/lab-payments/lp1/void', { reason: 'motivo' });
    api.labOrders({ laboratoryId: 'l1', workOrderId: 'o1', from: '2026-03-01' }).subscribe();
    const list = http.expectOne((r) => r.url === '/api/finance/lab-orders' && r.method === 'GET');
    expect(list.request.params.get('laboratoryId')).toBe('l1');
    expect(list.request.params.get('workOrderId')).toBe('o1');
    expect(list.request.params.has('to')).toBe(false);
    list.flush([]);
  });
});
