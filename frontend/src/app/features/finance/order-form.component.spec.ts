import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { signInWith } from '../../core/auth/testing';
import { ServiceResponse } from '../services/service.models';
import { OrderFormComponent } from './order-form.component';

const svc = (o: Partial<ServiceResponse>): ServiceResponse => ({
  id: 's1', name: 'Servicio de prueba', description: null, category: null, suggestedDurationMinutes: null,
  priceType: null, referencePrice: null, active: true, createdAt: '', updatedAt: '', ...o,
});

describe('OrderFormComponent', () => {
  let http: HttpTestingController;

  function setup() {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
    const fixture = TestBed.createComponent(OrderFormComponent);
    fixture.componentRef.setInput('patientId', 'p1');
    fixture.componentRef.setInput('services', [
      svc({ currentPrice: { amount: '700000', priceType: 'FIXED', validFrom: '2026-01-01' } }),
      svc({ id: 's2', name: 'Sin tarifa' }),
    ]);
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    const type = (sel: string, value: string) => {
      const i = el.querySelector(sel) as HTMLInputElement;
      i.value = value;
      i.dispatchEvent(new Event('input'));
      i.dispatchEvent(new Event('change'));
      fixture.detectChanges();
    };
    const submit = () => {
      (el.querySelector('form') as HTMLFormElement).dispatchEvent(new Event('submit'));
      fixture.detectChanges();
    };
    return { fixture, el, type, submit };
  }

  afterEach(() => http.verify());

  it('solo ofrece servicios con tarifa vigente validada', () => {
    const { el } = setup();
    const options = Array.from(el.querySelectorAll('#ord-svc-0 option')).map((o) => o.textContent?.trim());
    expect(options.length).toBe(2);
    expect(options[1]).toContain('Servicio de prueba');
    expect(options.join()).not.toContain('Sin tarifa');
  });

  it('con servicio del catálogo al precio de la tarifa no pide motivo y envía el cuerpo del contrato', () => {
    const { el, type, submit } = setup();
    type('#ord-desc', 'Trabajo de prueba');
    type('#ord-svc-0', 's1');
    expect((el.querySelector('#ord-amt-0') as HTMLInputElement).value).toBe('700000');
    expect(el.querySelector('#ord-reason-0')).toBeNull();
    submit();
    const req = http.expectOne('/api/finance/orders');
    expect(req.request.body).toMatchObject({
      patientId: 'p1',
      description: 'Trabajo de prueba',
      items: [{ serviceId: 's1', description: 'Servicio de prueba', quantity: 1, unitAmount: '700000', reason: null }],
    });
    expect(req.request.body.idempotencyKey).toBeTruthy();
    req.flush({ id: 'o9' });
  });

  it('un precio distinto de la tarifa o personalizado exige motivo', () => {
    const { el, type, submit } = setup();
    type('#ord-desc', 'Trabajo de prueba');
    type('#ord-svc-0', 's1');
    type('#ord-amt-0', '650000');
    expect(el.querySelector('#ord-reason-0')).not.toBeNull();
    submit();
    http.expectNone('/api/finance/orders');
    expect(el.textContent).toContain('Indica el motivo');
    type('#ord-reason-0', 'Convenio con el paciente');
    submit();
    const req = http.expectOne('/api/finance/orders');
    expect(req.request.body.items[0]).toMatchObject({ unitAmount: '650000', reason: 'Convenio con el paciente' });
    req.flush({ id: 'o9' });
  });

  it('un ítem sin servicio del catálogo es precio personalizado con motivo obligatorio', () => {
    const { el, type, submit } = setup();
    type('#ord-desc', 'Trabajo externo');
    type('#ord-idesc-0', 'Reparación de prueba');
    type('#ord-amt-0', '1.250,50');
    expect(el.querySelector('#ord-reason-0')).not.toBeNull();
    type('#ord-reason-0', 'Precio acordado en consulta');
    submit();
    const req = http.expectOne('/api/finance/orders');
    expect(req.request.body.items[0]).toMatchObject({ serviceId: null, unitAmount: '1250.50' });
    req.flush({ id: 'o9' });
  });
});

describe('OrderFormComponent · procedimiento del plan de tratamiento', () => {
  let http: HttpTestingController;
  const BASE = '/api/patients/p1/clinical-record/treatment-plans';
  const author = { id: 'u1', displayName: 'Profesional de Prueba' };
  const summary = (id: string, status: string) => ({ id, title: `Plan ${id}`, status, createdAt: '', author, itemCounts: { total: 1, pending: 1, inProgress: 0, done: 0, cancelled: 0 } });
  const detail = (id: string, status: string) => ({
    ...summary(id, status), objective: null, alternatives: null, risks: null, version: 1, events: [],
    items: [
      { id: 'it1', seq: 1, description: 'Corona de prueba', serviceId: null, serviceName: null, toothCode: 16, surface: null, plannedSessions: 1, doneSessions: 0, status: 'PENDIENTE', version: 1 },
      { id: 'it2', seq: 2, description: 'Ítem cancelado', serviceId: null, serviceName: null, toothCode: null, surface: null, plannedSessions: 1, doneSessions: 0, status: 'CANCELADO', version: 1 },
    ],
  });

  function setup(perms: string[]) {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
    signInWith(perms);
    const fixture = TestBed.createComponent(OrderFormComponent);
    fixture.componentRef.setInput('patientId', 'p1');
    fixture.componentRef.setInput('services', []);
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    const type = (sel: string, value: string) => {
      const i = el.querySelector(sel) as HTMLInputElement;
      i.value = value;
      i.dispatchEvent(new Event('input'));
      i.dispatchEvent(new Event('change'));
      fixture.detectChanges();
    };
    return { fixture, el, type };
  }

  afterEach(() => http.verify());

  it('sin permiso clínico el selector no aparece y no se consulta el plan', () => {
    const { el } = setup(['finance:write']);
    expect(el.querySelector('[data-test="plan-item-field"]')).toBeNull();
  });

  it('ofrece los ítems vigentes del plan activo y envía treatmentItemId al crear la orden', () => {
    const { fixture, el, type } = setup(['clinical:read']);
    http.expectOne(BASE).flush([summary('a', 'EN_CURSO'), summary('b', 'CANCELADO')]);
    http.expectOne(`${BASE}/a`).flush(detail('a', 'EN_CURSO'));
    fixture.detectChanges();
    const options = Array.from(el.querySelectorAll('#ord-plan-item option')).map((o) => o.textContent?.trim());
    expect(options.length).toBe(2);
    expect(options[1]).toContain('Corona de prueba');
    expect(options.join()).not.toContain('cancelado');
    type('#ord-plan-item', 'it1');
    type('#ord-desc', 'Trabajo de prueba');
    type('#ord-idesc-0', 'Corona');
    type('#ord-amt-0', '500000');
    type('#ord-reason-0', 'Precio acordado en consulta');
    (el.querySelector('form') as HTMLFormElement).dispatchEvent(new Event('submit'));
    const req = http.expectOne('/api/finance/orders');
    expect(req.request.body.treatmentItemId).toBe('it1');
    req.flush({ id: 'o9' });
  });

  it('el selector es opcional: sin elegir no se envía treatmentItemId', () => {
    const { fixture, el, type } = setup(['clinical:read']);
    http.expectOne(BASE).flush([summary('a', 'EN_CURSO')]);
    http.expectOne(`${BASE}/a`).flush(detail('a', 'EN_CURSO'));
    fixture.detectChanges();
    type('#ord-desc', 'Trabajo de prueba');
    type('#ord-idesc-0', 'Corona');
    type('#ord-amt-0', '500000');
    type('#ord-reason-0', 'Precio acordado en consulta');
    (el.querySelector('form') as HTMLFormElement).dispatchEvent(new Event('submit'));
    const req = http.expectOne('/api/finance/orders');
    expect('treatmentItemId' in req.request.body).toBe(false);
    req.flush({ id: 'o9' });
  });

  it('paciente sin plan: «Sin plan de tratamiento» y el formulario sigue operativo', () => {
    const { fixture, el } = setup(['clinical:read']);
    http.expectOne(BASE).flush([summary('b', 'COMPLETADO')]);
    fixture.detectChanges();
    expect(el.querySelector('[data-test="plan-none"]')?.textContent).toContain('Sin plan de tratamiento');
    expect(el.querySelector('#ord-desc')).not.toBeNull();
  });

  it('403 del servidor oculta el selector; otro error avisa sin bloquear el formulario', () => {
    const forbidden = setup(['clinical:read']);
    http.expectOne(BASE).flush({ detail: 'x' }, { status: 403, statusText: 'Forbidden' });
    forbidden.fixture.detectChanges();
    expect(forbidden.el.querySelector('[data-test="plan-item-field"]')).toBeNull();
    TestBed.resetTestingModule();
    const failed = setup(['clinical:read']);
    http.expectOne(BASE).flush({ detail: 'x' }, { status: 500, statusText: 'x' });
    failed.fixture.detectChanges();
    expect(failed.el.querySelector('[data-test="plan-error"]')).not.toBeNull();
    expect(failed.el.querySelector('#ord-desc')).not.toBeNull();
  });

  it('error del backend por ítem inválido muestra su detail', () => {
    const { fixture, el, type } = setup(['clinical:read']);
    http.expectOne(BASE).flush([summary('a', 'EN_CURSO')]);
    http.expectOne(`${BASE}/a`).flush(detail('a', 'EN_CURSO'));
    fixture.detectChanges();
    type('#ord-plan-item', 'it1');
    type('#ord-desc', 'Trabajo de prueba');
    type('#ord-idesc-0', 'Corona');
    type('#ord-amt-0', '500000');
    type('#ord-reason-0', 'Precio acordado en consulta');
    (el.querySelector('form') as HTMLFormElement).dispatchEvent(new Event('submit'));
    http.expectOne('/api/finance/orders').flush({ detail: 'El procedimiento no pertenece al paciente.' }, { status: 422, statusText: 'x' });
    fixture.detectChanges();
    expect(el.querySelector('[role="alert"]')?.textContent).toContain('El procedimiento no pertenece al paciente.');
  });
});
