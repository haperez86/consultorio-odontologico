import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { signInWith } from '../../../core/auth/testing';
import { METHOD } from '../finance-fixtures';
import { FinanceConfigPage } from './finance-config.page';

describe('FinanceConfigPage', () => {
  let http: HttpTestingController;

  function setup(methods: object[] = [], categories: object[] = [], expenseCategories: object[] = []) {
    TestBed.configureTestingModule({ providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
    signInWith(['finance:read', 'finance:config:manage']);
    const fixture = TestBed.createComponent(FinanceConfigPage);
    fixture.detectChanges();
    http.expectOne('/api/finance/payment-methods').flush(methods);
    http.expectOne('/api/finance/service-categories').flush(categories);
    http.expectOne('/api/finance/expense-categories').flush(expenseCategories);
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    const type = (sel: string, value: string) => {
      const i = el.querySelector(sel) as HTMLInputElement;
      i.value = value;
      i.dispatchEvent(new Event('input'));
    };
    const button = (text: string) => Array.from(el.querySelectorAll('button')).find((b) => b.textContent?.trim() === text) as HTMLButtonElement;
    const submit = () => {
      (el.querySelector('sn-sheet form') as HTMLFormElement).dispatchEvent(new Event('submit'));
      fixture.detectChanges();
    };
    return { fixture, el, type, button, submit };
  }

  afterEach(() => http.verify());

  it('sin datos no siembra nada y explica que no se podrán registrar abonos', () => {
    const { el } = setup();
    expect(el.textContent).toContain('No hay medios de pago configurados');
    expect(el.textContent).toContain('No hay categorías de servicio configuradas');
    expect(el.querySelectorAll('[data-test="method-row"]').length).toBe(0);
  });

  it('crea un medio de pago con código y nombre', () => {
    const { fixture, button, type, submit } = setup();
    button('Nuevo medio de pago').click();
    fixture.detectChanges();
    submit();
    http.expectNone('/api/finance/payment-methods');
    type('#cfg-code', 'MEDIO_PRUEBA');
    type('#cfg-label', 'Medio de prueba');
    submit();
    const req = http.expectOne((r) => r.url === '/api/finance/payment-methods' && r.method === 'POST');
    expect(req.request.body).toEqual({ label: 'Medio de prueba', requiresReference: false, code: 'MEDIO_PRUEBA' });
    req.flush(METHOD);
    http.expectOne((r) => r.url === '/api/finance/payment-methods' && r.method === 'GET').flush([METHOD]);
  });

  it('activa y desactiva un medio con PUT y edita una categoría', () => {
    const { fixture, el, button, type, submit } = setup([METHOD], [{ id: 'c1', code: 'CAT', label: 'Categoría de prueba', active: true }]);
    expect(el.querySelector('[data-test="method-row"]')?.textContent).toContain('Medio de prueba');
    button('Desactivar').click();
    const toggle = http.expectOne((r) => r.url === '/api/finance/payment-methods/m1' && r.method === 'PUT');
    expect(toggle.request.body).toEqual({ label: 'Medio de prueba', requiresReference: false, active: false });
    toggle.flush({ ...METHOD, active: false });
    http.expectOne((r) => r.url === '/api/finance/payment-methods' && r.method === 'GET').flush([{ ...METHOD, active: false }]);
    fixture.detectChanges();
    expect(el.querySelector('[data-test="method-row"]')?.textContent).toContain('Inactivo');
    (el.querySelector('[data-test="category-row"] button') as HTMLButtonElement).click();
    fixture.detectChanges();
    type('#cfg-label', 'Nueva etiqueta');
    submit();
    const put = http.expectOne((r) => r.url === '/api/finance/service-categories/c1' && r.method === 'PUT');
    expect(put.request.body).toEqual({ label: 'Nueva etiqueta', active: true });
    put.flush({});
    http.expectOne((r) => r.url === '/api/finance/service-categories' && r.method === 'GET').flush([]);
  });

  it('administra categorías de gasto sin sembrar ninguna', () => {
    const { fixture, el, button, type, submit } = setup();
    expect(el.textContent).toContain('No hay categorías de gasto configuradas');
    expect(el.querySelectorAll('[data-test="expense-category-row"]').length).toBe(0);
    button('Nueva categoría de gasto').click();
    fixture.detectChanges();
    type('#ecat-code', 'CAT_GASTO_PRUEBA');
    type('#ecat-label', 'Categoría de gasto de prueba');
    submit();
    const req = http.expectOne((r) => r.url === '/api/finance/expense-categories' && r.method === 'POST');
    expect(req.request.body).toEqual({ code: 'CAT_GASTO_PRUEBA', label: 'Categoría de gasto de prueba' });
    req.flush({});
    http.expectOne((r) => r.url === '/api/finance/expense-categories' && r.method === 'GET').flush([]);
  });

  it('activa y desactiva una categoría de gasto con PUT', () => {
    const { fixture, el } = setup([], [], [{ id: 'ec1', code: 'C', label: 'Gasto de prueba', active: true }]);
    expect(el.querySelector('[data-test="expense-category-row"]')?.textContent).toContain('Gasto de prueba');
    const toggle = Array.from(el.querySelectorAll('[data-test="expense-category-row"] button')).find((b) => b.textContent?.trim() === 'Desactivar') as HTMLButtonElement;
    toggle.click();
    const put = http.expectOne((r) => r.url === '/api/finance/expense-categories/ec1' && r.method === 'PUT');
    expect(put.request.body).toEqual({ label: 'Gasto de prueba', active: false });
    put.flush({});
    http.expectOne((r) => r.url === '/api/finance/expense-categories' && r.method === 'GET').flush([]);
    fixture.detectChanges();
  });
});
