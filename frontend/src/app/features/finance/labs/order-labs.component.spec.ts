import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { signInWith } from '../../../core/auth/testing';
import { labOrder, order } from '../finance-fixtures';
import { OrderLabsComponent } from './order-labs.component';

describe('OrderLabsComponent', () => {
  let http: HttpTestingController;

  function setup(permissions: string[]) {
    TestBed.configureTestingModule({ providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
    signInWith(permissions);
    const fixture = TestBed.createComponent(OrderLabsComponent);
    fixture.componentRef.setInput('orderId', 'o1');
    fixture.componentRef.setInput('items', order().items);
    fixture.detectChanges();
    return { fixture, el: fixture.nativeElement as HTMLElement };
  }

  afterEach(() => http.verify());

  it('sin finance:lab:read ni lab:write no muestra nada ni consulta costos', () => {
    const { el } = setup(['finance:read']);
    http.expectNone((r) => r.url.startsWith('/api/finance/lab-orders'));
    expect(el.querySelector('[data-test="order-labs"]')).toBeNull();
    expect(el.textContent).not.toContain('Costo vigente');
  });

  it('solo con lab:write ofrece asociar pero NUNCA muestra ni pide costos', () => {
    const { fixture, el } = setup(['finance:read', 'finance:lab:write']);
    http.expectNone((r) => r.url.startsWith('/api/finance/lab-orders'));
    expect(el.textContent).not.toContain('Costo vigente');
    expect(Array.from(el.querySelectorAll('button')).map((b) => b.textContent?.trim())).toContain('Asociar laboratorio');
    (Array.from(el.querySelectorAll('button')).find((b) => b.textContent?.trim() === 'Asociar laboratorio') as HTMLButtonElement).click();
    fixture.detectChanges();
    http.expectOne('/api/finance/laboratories').flush([{ id: 'l1', name: 'Laboratorio de Prueba', active: true }]);
    fixture.detectChanges();
    expect(el.querySelector('#ol-cost')).toBeNull();
    (el.querySelector('#ol-lab') as HTMLSelectElement).value = 'l1';
    (el.querySelector('#ol-lab') as HTMLSelectElement).dispatchEvent(new Event('change'));
    (el.querySelector('sn-sheet form') as HTMLFormElement).dispatchEvent(new Event('submit'));
    const req = http.expectOne('/api/finance/lab-orders');
    expect(req.request.body).toEqual({ workOrderId: 'o1', laboratoryId: 'l1', workOrderItemId: null, requestedOn: null, agreedCost: null, note: null });
    req.flush(labOrder());
  });

  it('con lab:read lista los trabajos con costo y pagado', () => {
    const { fixture, el } = setup(['finance:read', 'finance:lab:read']);
    http.expectOne((r) => r.url === '/api/finance/lab-orders').flush([labOrder()]);
    fixture.detectChanges();
    const row = (el.querySelector('[data-test="order-lab-row"]')?.textContent ?? '').replace(/ /g, ' ');
    expect(row).toContain('Laboratorio de Prueba');
    expect(row).toContain('Costo vigente');
    expect(row).toContain('$ 200.000');
    expect(row).toContain('Pagado');
  });

  it('con lab:read la consulta va filtrada por la orden', () => {
    setup(['finance:read', 'finance:lab:read']);
    const req = http.expectOne((r) => r.url === '/api/finance/lab-orders');
    expect(req.request.params.get('workOrderId')).toBe('o1');
    req.flush([]);
  });
});
