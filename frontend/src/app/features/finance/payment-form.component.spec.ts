import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { METHOD, account } from './finance-fixtures';
import { PaymentMethod } from './finance.models';
import { PaymentFormComponent } from './payment-form.component';

describe('PaymentFormComponent', () => {
  let http: HttpTestingController;

  function setup(opts: { methods?: PaymentMethod[]; canConfigure?: boolean } = {}) {
    TestBed.configureTestingModule({ providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
    const fixture = TestBed.createComponent(PaymentFormComponent);
    fixture.componentRef.setInput('patientId', 'p1');
    fixture.componentRef.setInput('orders', [
      ...account().orders,
      { id: 'o2', number: 'OT-000002', status: 'CREADA', agreedAmount: '50000', outstandingAmount: '50000' },
      { id: 'o3', number: 'OT-000003', status: 'CANCELADA', agreedAmount: '10000', outstandingAmount: '10000' },
    ]);
    fixture.componentRef.setInput('methods', opts.methods ?? [METHOD]);
    fixture.componentRef.setInput('canConfigure', opts.canConfigure ?? false);
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    const type = (sel: string, value: string, event = 'input') => {
      const i = el.querySelector(sel) as HTMLInputElement;
      i.value = value;
      i.dispatchEvent(new Event(event));
      if (event === 'input') {
        i.dispatchEvent(new Event('change'));
      }
      fixture.detectChanges();
    };
    const submitForm = () => {
      (el.querySelector('form') as HTMLFormElement).dispatchEvent(new Event('submit'));
      fixture.detectChanges();
    };
    const fill = () => {
      type('#pay-amount', '100.000');
      type('#pay-method', 'm1', 'change');
      type('#alloc-o1', '100000');
    };
    const submitBtn = () => el.querySelector('button[type="submit"]') as HTMLButtonElement;
    return { fixture, el, type, submitForm, fill, submitBtn };
  }

  afterEach(() => http.verify());

  it('sin medios de pago lo dice claramente, enlaza a configuración si puede y no permite enviar', () => {
    const { el, type, submitForm, submitBtn } = setup({ methods: [], canConfigure: true });
    expect(el.textContent).toContain('No hay medios de pago configurados');
    expect(el.querySelector('a[href="/finanzas/configuracion"]')).not.toBeNull();
    type('#pay-amount', '1000');
    expect(submitBtn().disabled).toBe(true);
    submitForm();
    http.expectNone('/api/finance/payments');
  });

  it('sin permiso de configuración no ofrece el enlace', () => {
    const { el } = setup({ methods: [METHOD].map((m) => ({ ...m, active: false })) });
    expect(el.textContent).toContain('No hay medios de pago configurados');
    expect(el.querySelector('a[href="/finanzas/configuracion"]')).toBeNull();
  });

  it('solo ofrece órdenes con saldo y no canceladas', () => {
    const { el } = setup();
    expect(el.querySelector('#alloc-o1')).not.toBeNull();
    expect(el.querySelector('#alloc-o2')).not.toBeNull();
    expect(el.querySelector('#alloc-o3')).toBeNull();
  });

  it('valida la suma: asignar más que el pago o más que el saldo de la orden bloquea el envío', () => {
    const { el, type, submitBtn } = setup();
    type('#pay-amount', '100000');
    type('#pay-method', 'm1', 'change');
    type('#alloc-o1', '60000');
    type('#alloc-o2', '50000');
    expect(el.querySelector('[data-test="over-allocated"]')).not.toBeNull();
    expect(submitBtn().disabled).toBe(true);
    type('#alloc-o2', '40000');
    expect(el.querySelector('[data-test="over-allocated"]')).toBeNull();
    expect(submitBtn().disabled).toBe(false);
    type('#pay-amount', '500000');
    type('#alloc-o2', '60000'); // saldo de OT-000002 = 50.000
    expect(el.textContent).toContain('Supera el saldo pendiente de la orden');
    expect(submitBtn().disabled).toBe(true);
  });

  it('avisa cuando queda dinero sin asignar (saldo a favor lo decide el servidor)', () => {
    const { el, type } = setup();
    type('#pay-amount', '100000');
    type('#alloc-o1', '40000');
    expect(el.querySelector('[data-test="unallocated"]')?.textContent).toContain('sin asignar');
  });

  it('envía el cuerpo del contrato con distribución, pagador y clave de idempotencia', () => {
    const { fixture, type, submitForm, fill } = setup();
    fill();
    type('#alloc-o2', '0');
    const saved = vi.fn();
    fixture.componentInstance.saved.subscribe(saved);
    submitForm();
    const req = http.expectOne('/api/finance/payments');
    expect(req.request.body).toMatchObject({
      patientId: 'p1',
      amount: '100000',
      methodId: 'm1',
      reference: null,
      payer: { type: 'PATIENT' },
      allocations: [{ orderId: 'o1', amount: '100000' }],
    });
    expect(typeof req.request.body.idempotencyKey).toBe('string');
    expect(req.request.body.idempotencyKey.length).toBeGreaterThan(10);
    expect(req.request.body.paidAt).toBeUndefined();
    expect(req.request.body.confirmPossibleDuplicate).toBeUndefined();
    req.flush({});
    expect(saved).toHaveBeenCalled();
  });

  it('un doble clic no envía dos veces', () => {
    const { submitForm, fill } = setup();
    fill();
    submitForm();
    submitForm();
    const reqs = http.match('/api/finance/payments');
    expect(reqs.length).toBe(1);
    reqs[0].flush({});
  });

  it('pagador distinto del paciente: exige nombre y lo envía con documento y parentesco', () => {
    const { el, type, submitForm, fill, submitBtn, fixture } = setup();
    fill();
    (el.querySelector('input[value="OTHER"]') as HTMLInputElement).click();
    fixture.detectChanges();
    expect(submitBtn().disabled).toBe(true);
    type('#pay-payer-name', 'Tercero Prueba');
    type('#pay-payer-doc', '123');
    type('#pay-payer-rel', 'Madre');
    submitForm();
    const req = http.expectOne('/api/finance/payments');
    expect(req.request.body.payer).toEqual({ type: 'OTHER', name: 'Tercero Prueba', document: '123', relationship: 'Madre' });
    req.flush({});
  });

  it('409 POSSIBLE_DUPLICATE pide confirmación explícita y reenvía con la misma clave', () => {
    const { el, fixture, submitForm, fill } = setup();
    fill();
    submitForm();
    const first = http.expectOne('/api/finance/payments');
    const key = first.request.body.idempotencyKey;
    first.flush({ code: 'POSSIBLE_DUPLICATE', detail: 'Hay un pago igual hace pocos minutos.' }, { status: 409, statusText: 'Conflict' });
    fixture.detectChanges();
    expect(el.querySelector('[data-test="duplicate-warning"]')?.textContent).toContain('Hay un pago igual');
    const confirm = Array.from(el.querySelectorAll('button')).find((b) => b.textContent?.includes('Confirmar y registrar'));
    expect(confirm).toBeTruthy();
    confirm!.click();
    const second = http.expectOne('/api/finance/payments');
    expect(second.request.body.confirmPossibleDuplicate).toBe(true);
    expect(second.request.body.idempotencyKey).toBe(key);
    second.flush({});
  });

  it('409 OVERPAYMENT muestra un mensaje claro y no cierra', () => {
    const { el, fixture, submitForm, fill } = setup();
    fill();
    const closed = vi.fn();
    fixture.componentInstance.saved.subscribe(closed);
    submitForm();
    http.expectOne('/api/finance/payments').flush({ code: 'OVERPAYMENT', detail: 'El abono supera el saldo de OT-000001.' }, { status: 409, statusText: 'Conflict' });
    fixture.detectChanges();
    expect(el.querySelector('.sn-alert')?.textContent).toContain('supera el saldo');
    expect(closed).not.toHaveBeenCalled();
  });

  it('exige referencia cuando el medio la requiere', () => {
    const { el, type, submitBtn } = setup({ methods: [{ ...METHOD, requiresReference: true }] });
    type('#pay-amount', '1000');
    type('#pay-method', 'm1', 'change');
    expect(el.textContent).toContain('exige una referencia');
    expect(submitBtn().disabled).toBe(true);
    type('#pay-ref', 'ABC123');
    expect(submitBtn().disabled).toBe(false);
  });

  it('una fecha pasada se envía como instante del consultorio', () => {
    const { type, submitForm, fill } = setup();
    fill();
    type('#pay-date', '2026-01-15');
    submitForm();
    const req = http.expectOne('/api/finance/payments');
    expect(req.request.body.paidAt).toBe('2026-01-15T17:00:00.000Z');
    req.flush({});
  });
});
