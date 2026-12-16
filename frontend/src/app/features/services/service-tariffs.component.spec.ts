import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { signInWith } from '../../core/auth/testing';
import { ServicePrice, ServiceResponse } from './service.models';
import { ServiceTariffsComponent } from './service-tariffs.component';

const SERVICE: ServiceResponse = {
  id: 's1', name: 'Servicio de prueba', description: null, category: null, suggestedDurationMinutes: null,
  priceType: null, referencePrice: null, active: true, createdAt: '', updatedAt: '',
  currentPrice: { amount: '700000', priceType: 'FIXED', validFrom: '2026-01-01' },
};
const HISTORY: ServicePrice[] = [
  { id: 'pr1', priceType: 'FIXED', amount: '700000', status: 'VALIDADA', validFrom: '2026-01-01', reason: 'Carga inicial', proposedByName: 'Usuario A' },
  { id: 'pr2', priceType: 'FIXED', amount: '750000', status: 'PENDIENTE_VALIDACION', validFrom: '2026-06-01', reason: 'Ajuste anual' },
];

describe('ServiceTariffsComponent', () => {
  let http: HttpTestingController;

  function setup(permissions: string[]) {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
    signInWith(permissions);
    const fixture = TestBed.createComponent(ServiceTariffsComponent);
    fixture.componentRef.setInput('service', SERVICE);
    fixture.detectChanges();
    http.expectOne('/api/services/s1/prices').flush(HISTORY);
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    const type = (sel: string, value: string) => {
      const i = el.querySelector(sel) as HTMLInputElement;
      i.value = value;
      i.dispatchEvent(new Event('input'));
      i.dispatchEvent(new Event('change'));
    };
    const submit = (idx = 0) => {
      (el.querySelectorAll('sn-sheet form')[idx] as HTMLFormElement).dispatchEvent(new Event('submit'));
      fixture.detectChanges();
    };
    return { fixture, el, type, submit };
  }

  afterEach(() => http.verify());

  it('muestra la tarifa vigente y el historial con estado', () => {
    const { el } = setup(['finance:read']);
    expect(el.querySelector('[data-test="current-price"]')?.textContent?.replace(/ /g, ' ')).toContain('$ 700.000');
    const rows = el.querySelectorAll('[data-test="tariff-row"]');
    expect(rows.length).toBe(2);
    expect(rows[0].textContent).toContain('Validada');
    expect(rows[1].textContent).toContain('Pendiente de validación');
  });

  it('solo lectura: sin permisos no se puede proponer ni validar', () => {
    const { el } = setup(['finance:read']);
    expect(el.textContent).not.toContain('Proponer tarifa');
    expect(el.textContent).not.toContain('Validar');
    expect(el.textContent).not.toContain('Rechazar');
  });

  it('propone una tarifa con el cuerpo del contrato y recarga el historial', () => {
    const { fixture, type, submit } = setup(['finance:read', 'finance:tariff:propose']);
    const changed = vi.fn();
    fixture.componentInstance.changed.subscribe(changed);
    submit();
    http.expectNone((r) => r.method === 'POST');
    type('#tf-amount', '800.000');
    type('#tf-from', '2026-07-01');
    type('#tf-reason', 'Nueva lista de precios');
    submit();
    const req = http.expectOne((r) => r.url === '/api/services/s1/prices' && r.method === 'POST');
    expect(req.request.body).toEqual({ priceType: 'FIXED', amount: '800000', validFrom: '2026-07-01', reason: 'Nueva lista de precios' });
    req.flush({});
    http.expectOne((r) => r.url === '/api/services/s1/prices' && r.method === 'GET').flush(HISTORY);
    expect(changed).toHaveBeenCalled();
  });

  it('valida una tarifa pendiente', () => {
    const { el } = setup(['finance:read', 'finance:tariff:validate']);
    const validate = Array.from(el.querySelectorAll('button')).find((b) => b.textContent?.trim() === 'Validar')!;
    validate.click();
    http.expectOne('/api/services/s1/prices/pr2/validate').flush({});
    http.expectOne((r) => r.url === '/api/services/s1/prices' && r.method === 'GET').flush(HISTORY);
  });

  it('rechazar exige motivo', () => {
    const { fixture, el, type, submit } = setup(['finance:read', 'finance:tariff:validate']);
    Array.from(el.querySelectorAll('button')).find((b) => b.textContent?.trim() === 'Rechazar')!.click();
    fixture.detectChanges();
    submit();
    expect(el.textContent).toContain('Indica un motivo');
    http.expectNone((r) => r.url.endsWith('/reject'));
    type('#tf-reject', 'Valor fuera de la lista');
    submit();
    const req = http.expectOne('/api/services/s1/prices/pr2/reject');
    expect(req.request.body).toEqual({ reason: 'Valor fuera de la lista' });
    req.flush({});
    http.expectOne((r) => r.url === '/api/services/s1/prices' && r.method === 'GET').flush(HISTORY);
  });
});
