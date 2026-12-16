import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { signInWith } from '../../../core/auth/testing';
import { ORDER_TRANSITIONS } from '../finance-labels';
import { order } from '../finance-fixtures';
import { OrderView } from '../finance.models';
import { OrderDetailPage } from './order-detail.page';

describe('OrderDetailPage', () => {
  let http: HttpTestingController;

  function setup(permissions: string[], view: OrderView = order()) {
    TestBed.configureTestingModule({ providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
    signInWith(permissions);
    const fixture = TestBed.createComponent(OrderDetailPage);
    fixture.componentRef.setInput('id', 'o1');
    fixture.detectChanges();
    http.expectOne('/api/finance/orders/o1').flush(view);
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    const type = (sel: string, value: string) => {
      const i = el.querySelector(sel) as HTMLInputElement;
      i.value = value;
      i.dispatchEvent(new Event('input'));
      i.dispatchEvent(new Event('change'));
    };
    const submit = () => {
      (el.querySelector('sn-sheet form') as HTMLFormElement).dispatchEvent(new Event('submit'));
      fixture.detectChanges();
    };
    const transitionButtons = () => Array.from(el.querySelectorAll('[data-transition]')).map((b) => b.getAttribute('data-transition'));
    const start = (to: string) => {
      (el.querySelector(`[data-transition="${to}"]`) as HTMLButtonElement).click();
      fixture.detectChanges();
    };
    return { fixture, el, type, submit, transitionButtons, start };
  }

  afterEach(() => http.verify());

  it('muestra ítems, valores, fechas y bitácora', () => {
    const { el } = setup(['finance:read'], order({ adjustments: [{ kind: 'DECREASE', amount: '10000', reason: 'Descuento de prueba', at: '2026-03-02T15:00:00Z' }] }));
    expect(el.querySelector('h1')?.textContent).toContain('OT-000001');
    expect(el.querySelectorAll('[data-test="item-row"]').length).toBe(1);
    expect(el.querySelector('[data-test="adjustment-row"]')?.textContent).toContain('Descuento de prueba');
    expect(el.querySelector('[data-test="event-row"]')?.textContent).toContain('Creada');
    expect(el.textContent).toContain('Entrega prevista');
    expect(el.textContent).toContain('Valor acordado');
  });

  it('sin finance:order:write no hay botones de transición, ajuste ni cancelación', () => {
    const { el, transitionButtons } = setup(['finance:read']);
    expect(transitionButtons()).toEqual([]);
    expect(el.textContent).not.toContain('Cancelar orden');
    expect(el.textContent).not.toContain('Agregar ajuste');
  });

  it('ofrece solo las transiciones válidas de la tabla 13.3.1 según el estado', () => {
    for (const [status, allowed] of Object.entries(ORDER_TRANSITIONS)) {
      TestBed.resetTestingModule();
      const { transitionButtons, el } = setup(['finance:read', 'finance:order:write'], order({ status: status as OrderView['status'] }));
      expect(transitionButtons().sort()).toEqual([...allowed].sort());
      const cancellable = status !== 'ENTREGADA' && status !== 'CANCELADA';
      expect(el.textContent?.includes('Cancelar orden')).toBe(cancellable);
      http.verify();
    }
  });

  it('CREADA → PENDIENTE_IMPRESION envía la transición', () => {
    const { fixture, start, submit } = setup(['finance:read', 'finance:order:write']);
    start('PENDIENTE_IMPRESION');
    submit();
    const req = http.expectOne('/api/finance/orders/o1/transition');
    expect(req.request.body).toEqual({ toStatus: 'PENDIENTE_IMPRESION' });
    req.flush(order({ status: 'PENDIENTE_IMPRESION' }));
    fixture.detectChanges();
    expect((fixture.nativeElement as HTMLElement).textContent).toContain('Pendiente de impresión');
  });

  it('entregar exige quién recibe y, con saldo (WARN), pide confirmación explícita', () => {
    const { el, fixture, start, submit, type } = setup(['finance:read', 'finance:order:write'], order({ status: 'LISTA_PARA_ENTREGA' }));
    start('ENTREGADA');
    expect(el.querySelector('[data-test="balance-notice"]')).not.toBeNull();
    submit();
    expect(el.textContent).toContain('Registra quién recibe');
    http.expectNone('/api/finance/orders/o1/transition');
    type('#tr-received', 'Paciente Prueba');
    submit();
    const first = http.expectOne('/api/finance/orders/o1/transition');
    expect(first.request.body.toStatus).toBe('ENTREGADA');
    expect(first.request.body.receivedByName).toBe('Paciente Prueba');
    expect(first.request.body.confirmDeliveryWithBalance).toBeUndefined();
    first.flush({ code: 'BALANCE_PENDING', detail: 'La orden tiene saldo pendiente.' }, { status: 422, statusText: 'x' });
    fixture.detectChanges();
    expect(el.querySelector('[data-test="balance-warning"]')?.textContent).toContain('saldo pendiente');
    const confirm = Array.from(el.querySelectorAll('button')).find((b) => b.textContent?.includes('Confirmar entrega con saldo'));
    confirm!.click();
    const second = http.expectOne('/api/finance/orders/o1/transition');
    expect(second.request.body.confirmDeliveryWithBalance).toBe(true);
    second.flush(order({ status: 'ENTREGADA' }));
  });

  it('una transición rechazada (422) muestra el detalle del servidor', () => {
    const { el, fixture, start, submit } = setup(['finance:read', 'finance:order:write']);
    start('LISTA_PARA_ENTREGA');
    submit();
    http.expectOne('/api/finance/orders/o1/transition').flush({ detail: 'Transición no permitida.' }, { status: 422, statusText: 'x' });
    fixture.detectChanges();
    expect(el.querySelector('sn-sheet .sn-alert')?.textContent).toContain('Transición no permitida.');
  });

  it('el ajuste exige motivo y valor positivo y se envía con el cuerpo del contrato', () => {
    const { el, fixture, submit, type } = setup(['finance:read', 'finance:order:write']);
    (Array.from(el.querySelectorAll('button')).find((b) => b.textContent?.includes('Agregar ajuste')) as HTMLButtonElement).click();
    fixture.detectChanges();
    submit();
    http.expectNone('/api/finance/orders/o1/adjustments');
    expect(el.textContent).toContain('Indica un valor mayor que cero');
    type('#adj-kind', 'DECREASE');
    type('#adj-amount', '10.000');
    type('#adj-reason', 'Cortesía autorizada');
    submit();
    const req = http.expectOne('/api/finance/orders/o1/adjustments');
    expect(req.request.body).toEqual({ kind: 'DECREASE', amount: '10000', reason: 'Cortesía autorizada' });
    req.flush(order());
  });

  it('cancelar exige motivo y, con pagos aplicados, el destino del dinero', () => {
    const { el, fixture, submit, type } = setup(['finance:read', 'finance:order:write'], order({ appliedAmount: '100000', outstandingAmount: '200000' }));
    (Array.from(el.querySelectorAll('button')).find((b) => b.textContent?.trim() === 'Cancelar orden') as HTMLButtonElement).click();
    fixture.detectChanges();
    type('#cn-reason', 'El paciente desistió');
    submit();
    expect(el.textContent).toContain('Selecciona qué hacer con los pagos aplicados');
    http.expectNone('/api/finance/orders/o1/cancel');
    type('#cn-disp', 'REFUND');
    submit();
    const req = http.expectOne('/api/finance/orders/o1/cancel');
    expect(req.request.body).toEqual({ reason: 'El paciente desistió', paymentsDisposition: 'REFUND' });
    req.flush(order({ status: 'CANCELADA' }));
  });

  it('cancelar sin pagos aplicados no pide destino', () => {
    const { el, fixture, submit, type } = setup(['finance:read', 'finance:order:write']);
    (Array.from(el.querySelectorAll('button')).find((b) => b.textContent?.trim() === 'Cancelar orden') as HTMLButtonElement).click();
    fixture.detectChanges();
    expect(el.querySelector('#cn-disp')).toBeNull();
    type('#cn-reason', 'Error al crear');
    submit();
    const req = http.expectOne('/api/finance/orders/o1/cancel');
    expect(req.request.body).toEqual({ reason: 'Error al crear' });
    req.flush(order({ status: 'CANCELADA' }));
  });

  it('muestra el procedimiento asociado con treatmentItemName del backend', () => {
    const { el } = setup(['finance:read'], order({ treatmentItemId: 'it1', treatmentPlanId: 'pl1', treatmentItemName: 'Corona de prueba' }));
    expect(el.querySelector('[data-test="order-procedure"]')?.textContent).toContain('Corona de prueba');
  });

  it('sin treatmentItemName consulta el plan (solo lectura) para nombrar el ítem', () => {
    TestBed.configureTestingModule({ providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
    signInWith(['finance:read', 'clinical:read']);
    const fixture = TestBed.createComponent(OrderDetailPage);
    fixture.componentRef.setInput('id', 'o1');
    fixture.detectChanges();
    http.expectOne('/api/finance/orders/o1').flush(order({ treatmentItemId: 'it1', treatmentPlanId: 'pl1' }));
    http
      .expectOne('/api/patients/p1/clinical-record/treatment-plans/pl1')
      .flush({ id: 'pl1', title: 'Plan de prueba', items: [{ id: 'it1', description: 'Corona de prueba' }] });
    fixture.detectChanges();
    expect((fixture.nativeElement as HTMLElement).querySelector('[data-test="order-procedure"]')?.textContent).toContain('Plan de prueba · Corona de prueba');
  });

  it('sin procedimiento asociado no muestra la línea', () => {
    const { el } = setup(['finance:read']);
    expect(el.querySelector('[data-test="order-procedure"]')).toBeNull();
  });
});
