import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { signInWith } from '../../../core/auth/testing';
import { EXPENSE_CATEGORY, METHOD, expense } from '../finance-fixtures';
import { ExpensesPage } from './expenses.page';

const ALL = ['finance:read', 'finance:expense:read', 'finance:expense:write', 'finance:expense:void'];

describe('ExpensesPage', () => {
  let http: HttpTestingController;

  function setup(permissions: string[], items: object[] = [expense()]) {
    TestBed.configureTestingModule({ providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
    signInWith(permissions);
    const fixture = TestBed.createComponent(ExpensesPage);
    fixture.detectChanges();
    http.expectOne((r) => r.url === '/api/finance/expenses' && r.method === 'GET').flush(items);
    http.expectOne('/api/finance/expense-categories').flush([EXPENSE_CATEGORY]);
    http.expectOne('/api/finance/payment-methods').flush([METHOD]);
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    const type = (sel: string, value: string, event = 'input') => {
      const i = el.querySelector(sel) as HTMLInputElement;
      i.value = value;
      i.dispatchEvent(new Event(event));
    };
    const button = (text: string) => Array.from(el.querySelectorAll('button')).find((b) => b.textContent?.trim() === text) as HTMLButtonElement;
    return { fixture, el, type, button };
  }

  afterEach(() => http.verify());

  it('muestra los gastos anulados distinguibles, con motivo, y no los suma en el total', () => {
    const { el } = setup(ALL, [
      expense({ id: 'e1', amount: '50000' }),
      expense({ id: 'e2', concept: 'Gasto anulado', amount: '30000', status: 'VOIDED', voided: { reason: 'Registrado dos veces', actorName: 'Admin de Prueba', at: '2026-03-11T15:00:00Z' } }),
    ]);
    const rows = el.querySelectorAll('[data-test="expense-row"]');
    expect(rows.length).toBe(2);
    expect(rows[1].classList.contains('fin-row--void')).toBe(true);
    expect(rows[1].textContent).toContain('Anulado');
    expect(rows[1].querySelector('[data-test="void-info"]')?.textContent).toContain('Registrado dos veces');
    const total = el.querySelector('[data-test="expense-total"]')?.textContent?.replace(/\u00a0/g, ' ') ?? '';
    expect(total).toContain('$ 50.000');
    expect(total).toContain('1 anulado(s) no suman');
    // Solo los vigentes ofrecen «Anular».
    expect(Array.from(rows[0].querySelectorAll('button')).some((b) => b.textContent?.trim() === 'Anular')).toBe(true);
    expect(Array.from(rows[1].querySelectorAll('button')).some((b) => b.textContent?.trim() === 'Anular')).toBe(false);
  });

  it('pide siempre los anulados por defecto y filtra por período y categoría', () => {
    const { fixture, el, type } = setup(ALL, []);
    expect(el.textContent).toContain('No hay gastos para los filtros elegidos');
    type('#ex-from', '2026-03-01', 'input');
    type('#ex-to', '2026-03-31', 'input');
    (el.querySelector('#ex-cat') as HTMLSelectElement).value = 'ec1';
    (el.querySelector('#ex-cat') as HTMLSelectElement).dispatchEvent(new Event('change'));
    (el.querySelector('form.fin-filter') as HTMLFormElement).dispatchEvent(new Event('submit'));
    fixture.detectChanges();
    const req = http.expectOne((r) => r.url === '/api/finance/expenses');
    expect(req.request.params.get('from')).toBe('2026-03-01');
    expect(req.request.params.get('to')).toBe('2026-03-31');
    expect(req.request.params.get('categoryId')).toBe('ec1');
    expect(req.request.params.get('includeVoided')).toBe('true');
    req.flush([]);
  });

  it('no filtra con un rango invertido', () => {
    const { fixture, el, type } = setup(ALL, []);
    type('#ex-from', '2026-04-01');
    type('#ex-to', '2026-03-01');
    (el.querySelector('form.fin-filter') as HTMLFormElement).dispatchEvent(new Event('submit'));
    fixture.detectChanges();
    http.expectNone((r) => r.url === '/api/finance/expenses');
    expect(el.textContent).toContain('La fecha final no puede ser anterior a la inicial');
  });

  it('sin permisos de escritura y anulación no ofrece registrar ni anular', () => {
    const { el } = setup(['finance:read', 'finance:expense:read']);
    expect(Array.from(el.querySelectorAll('button')).some((b) => b.textContent?.trim() === 'Registrar gasto')).toBe(false);
    expect(Array.from(el.querySelectorAll('button')).some((b) => b.textContent?.trim() === 'Anular')).toBe(false);
  });

  it('registra un gasto con idempotencia y valida valor y categoría', () => {
    const { fixture, el, type, button } = setup(ALL, []);
    button('Registrar gasto').click();
    fixture.detectChanges();
    const form = () => el.querySelector('sn-sheet form') as HTMLFormElement;
    form().dispatchEvent(new Event('submit'));
    fixture.detectChanges();
    http.expectNone((r) => r.url === '/api/finance/expenses' && r.method === 'POST');
    expect(el.textContent).toContain('Indica un valor mayor que cero');
    type('#ex-concept', 'Insumo de prueba');
    type('#ex-amount', '1.250,50');
    type('#ex-resp', 'Responsable de Prueba');
    (el.querySelector('#ex-category') as HTMLSelectElement).value = 'ec1';
    (el.querySelector('#ex-category') as HTMLSelectElement).dispatchEvent(new Event('change'));
    (el.querySelector('#ex-method') as HTMLSelectElement).value = 'm1';
    (el.querySelector('#ex-method') as HTMLSelectElement).dispatchEvent(new Event('change'));
    form().dispatchEvent(new Event('submit'));
    const req = http.expectOne((r) => r.url === '/api/finance/expenses' && r.method === 'POST');
    expect(req.request.body).toMatchObject({
      concept: 'Insumo de prueba',
      categoryId: 'ec1',
      amount: '1250.50',
      methodId: 'm1',
      responsibleName: 'Responsable de Prueba',
      supplierName: null,
    });
    expect(typeof req.request.body.idempotencyKey).toBe('string');
    expect(req.request.body.idempotencyKey.length).toBeGreaterThan(10);
    req.flush(expense());
    http.expectOne((r) => r.url === '/api/finance/expenses' && r.method === 'GET').flush([expense()]);
  });

  it('rechaza un adjunto que no es PDF ni imagen', () => {
    const { fixture, el, button } = setup(ALL, []);
    button('Registrar gasto').click();
    fixture.detectChanges();
    const input = el.querySelector('#ex-file') as HTMLInputElement;
    const file = new File(['x'], 'nota.txt', { type: 'text/plain' });
    Object.defineProperty(input, 'files', { value: [file], configurable: true });
    input.dispatchEvent(new Event('change'));
    fixture.detectChanges();
    expect(el.textContent).toContain('El adjunto debe ser un PDF o una imagen');
  });

  it('anula con motivo y recarga', () => {
    const { fixture, el, button } = setup(ALL);
    button('Anular').click();
    fixture.detectChanges();
    const area = el.querySelector('app-reason-dialog textarea') as HTMLTextAreaElement;
    area.value = 'Registrado dos veces';
    area.dispatchEvent(new Event('input'));
    (el.querySelector('app-reason-dialog form') as HTMLFormElement).dispatchEvent(new Event('submit'));
    const req = http.expectOne('/api/finance/expenses/e1/void');
    expect(req.request.body).toEqual({ reason: 'Registrado dos veces' });
    req.flush(expense({ status: 'VOIDED' }));
    http.expectOne((r) => r.url === '/api/finance/expenses' && r.method === 'GET').flush([]);
    fixture.detectChanges();
  });

  it('muestra error con reintento si falla la carga', () => {
    TestBed.configureTestingModule({ providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
    signInWith(ALL);
    const fixture = TestBed.createComponent(ExpensesPage);
    fixture.detectChanges();
    http.expectOne((r) => r.url === '/api/finance/expenses').flush({ detail: 'Falla de prueba' }, { status: 500, statusText: 'x' });
    http.expectOne('/api/finance/expense-categories').flush([]);
    http.expectOne('/api/finance/payment-methods').flush([]);
    fixture.detectChanges();
    expect((fixture.nativeElement as HTMLElement).querySelector('[role="alert"]')).not.toBeNull();
  });
});
