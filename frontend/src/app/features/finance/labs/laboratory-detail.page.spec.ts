import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { signInWith } from '../../../core/auth/testing';
import { METHOD, labBalance, labOrder, labPayment } from '../finance-fixtures';
import { LabPaymentView } from '../finance-costs.models';
import { LaboratoryDetailPage } from './laboratory-detail.page';

const ALL = ['finance:lab:read', 'finance:lab:write', 'finance:lab:pay', 'finance:lab:void'];

describe('LaboratoryDetailPage', () => {
  let http: HttpTestingController;

  const payReq = () =>
    http.expectOne((r) => r.url === '/api/finance/lab-payments' && r.params.get('laboratoryId') === 'l1' && r.params.get('includeVoided') === 'true');
  /** Refresco tras una acción: saldo y lista de pagos. */
  const flushReload = (balance = labBalance(), payments: LabPaymentView[] = []) => {
    http.expectOne('/api/finance/laboratories/l1/balance').flush(balance);
    payReq().flush(payments);
  };

  function setup(permissions: string[], balance = labBalance(), payments: LabPaymentView[] = [], payError = false) {
    TestBed.configureTestingModule({ providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
    signInWith(permissions);
    const fixture = TestBed.createComponent(LaboratoryDetailPage);
    fixture.componentRef.setInput('id', 'l1');
    fixture.detectChanges();
    const pr = payReq();
    if (payError) {
      pr.flush({ detail: 'Falla de prueba' }, { status: 500, statusText: 'x' });
    } else {
      pr.flush(payments);
    }
    http.expectOne('/api/finance/laboratories/l1/balance').flush(balance);
    http.expectOne('/api/finance/laboratories').flush([{ id: 'l1', name: 'Laboratorio de Prueba', active: true }]);
    if (permissions.includes('finance:lab:pay')) {
      http.expectOne('/api/finance/payment-methods').flush([METHOD]);
    }
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    const button = (text: string) => {
      const b = Array.from(el.querySelectorAll('button')).find((x) => x.textContent?.trim() === text) as HTMLButtonElement;
      expect(b, `botón «${text}»`).toBeTruthy();
      return b;
    };
    const set = (sel: string, value: string) => {
      const i = el.querySelector(sel) as HTMLInputElement;
      i.value = value;
      i.dispatchEvent(new Event(i.tagName === 'SELECT' ? 'change' : 'input'));
    };
    const submit = () => {
      (el.querySelector('sn-sheet form') as HTMLFormElement).dispatchEvent(new Event('submit'));
      fixture.detectChanges();
    };
    return { fixture, el, button, set, submit };
  }

  afterEach(() => http.verify());

  const text = (el: HTMLElement, sel: string) => (el.querySelector(sel)?.textContent ?? '').replace(/ /g, ' ');

  it('separa costo registrado, pagado y pendiente y muestra las tres fechas por separado', () => {
    const { el } = setup(ALL, labBalance({ orders: [labOrder({ dates: { requestedOn: '2026-03-02', receivedOn: '2026-03-09', deliveredOn: null } })] }));
    expect(text(el, '[data-balance="cost"]')).toContain('Costo registrado');
    expect(text(el, '[data-balance="cost"]')).toContain('$ 200.000');
    expect(text(el, '[data-balance="paid"]')).toContain('Pagado');
    expect(text(el, '[data-balance="paid"]')).toContain('$ 50.000');
    expect(text(el, '[data-balance="outstanding"]')).toContain('$ 150.000');
    expect(text(el, '[data-test="job-requested"]')).toContain('02/03/2026');
    expect(text(el, '[data-test="job-received"]')).toContain('09/03/2026');
    expect(text(el, '[data-test="job-delivered"]')).toBe('—');
    expect(text(el, '[data-test="job-cost"]')).toContain('$ 200.000');
    expect(text(el, '[data-test="job-paid"]')).toContain('$ 50.000');
  });

  it('sin permisos de escritura, pago y anulación solo se consulta', () => {
    const { el } = setup(['finance:lab:read']);
    const labels = Array.from(el.querySelectorAll('button')).map((b) => b.textContent?.trim());
    expect(labels).toContain('Historial');
    for (const forbidden of ['Registrar pago', 'Registrar costo', 'Ajustar costo', 'Fechas', 'Anular pago']) {
      expect(labels).not.toContain(forbidden);
    }
  });

  it('registra un costo nuevo como AGREED y un ajuste como ADJUSTED con motivo obligatorio', () => {
    const { fixture, el, button, set, submit } = setup(ALL, labBalance({ orders: [labOrder({ cost: null, paid: '0', outstanding: '0' })] }));
    button('Registrar costo').click();
    fixture.detectChanges();
    set('#lc-amount', '200000');
    submit();
    const first = http.expectOne('/api/finance/lab-orders/lo1/costs');
    expect(first.request.body).toEqual({ amount: '200000', kind: 'AGREED' });
    first.flush(labOrder());
    flushReload();
    fixture.detectChanges();
    button('Ajustar costo').click();
    fixture.detectChanges();
    set('#lc-amount', '250000');
    submit();
    http.expectNone('/api/finance/lab-orders/lo1/costs');
    expect(el.textContent).toContain('Un ajuste exige un motivo');
    set('#lc-reason', 'El laboratorio corrigió su tarifa');
    submit();
    const second = http.expectOne('/api/finance/lab-orders/lo1/costs');
    expect(second.request.body).toEqual({ amount: '250000', kind: 'ADJUSTED', reason: 'El laboratorio corrigió su tarifa' });
    second.flush(labOrder());
    flushReload();
  });

  it('cambiar una fecha ya registrada exige motivo y solo envía lo que cambió', () => {
    const { fixture, el, button, set, submit } = setup(ALL, labBalance({ orders: [labOrder({ dates: { requestedOn: '2026-03-02', receivedOn: null, deliveredOn: null } })] }));
    button('Fechas').click();
    fixture.detectChanges();
    set('#ld-requested', '2026-03-03');
    submit();
    http.expectNone('/api/finance/lab-orders/lo1/dates');
    expect(text(el, '[data-test="dates-issue"]')).toContain('exige un motivo');
    set('#ld-reason', 'Se digitó mal la fecha');
    set('#ld-received', '2026-03-10');
    submit();
    const req = http.expectOne((r) => r.url === '/api/finance/lab-orders/lo1/dates' && r.method === 'PUT');
    expect(req.request.body).toEqual({ requestedOn: '2026-03-03', receivedOn: '2026-03-10', reason: 'Se digitó mal la fecha' });
    req.flush(labOrder());
    flushReload();
  });

  it('fijar una fecha nueva no pide motivo y no deja borrar una existente', () => {
    const { fixture, el, button, set, submit } = setup(ALL, labBalance({ orders: [labOrder({ dates: { requestedOn: '2026-03-02', receivedOn: null, deliveredOn: null } })] }));
    button('Fechas').click();
    fixture.detectChanges();
    set('#ld-requested', '');
    submit();
    expect(text(el, '[data-test="dates-issue"]')).toContain('no se borra');
    set('#ld-requested', '2026-03-02');
    set('#ld-delivered', '2026-03-12');
    submit();
    const req = http.expectOne((r) => r.url === '/api/finance/lab-orders/lo1/dates');
    expect(req.request.body).toEqual({ deliveredOn: '2026-03-12' });
    req.flush(labOrder());
    flushReload();
  });

  it('registra un pago repartido entre trabajos con clave de idempotencia y bloquea la sobreasignación', () => {
    const { fixture, el, button, set, submit } = setup(
      ALL,
      labBalance({ orders: [labOrder({ id: 'lo1', outstanding: '100000' }), labOrder({ id: 'lo2', workOrderNumber: 'OT-000002', outstanding: '80000' })] }),
    );
    button('Registrar pago').click();
    fixture.detectChanges();
    set('#lp-amount', '150000');
    set('#lp-method', 'm1');
    set('#lp-lo1', '100000');
    set('#lp-lo2', '60000');
    fixture.detectChanges();
    expect(el.querySelector('[data-test="lp-over"]')).not.toBeNull();
    expect((Array.from(el.querySelectorAll('sn-sheet button')).find((b) => b.textContent?.trim() === 'Registrar pago') as HTMLButtonElement).disabled).toBe(true);
    set('#lp-lo2', '50000');
    fixture.detectChanges();
    expect(el.querySelector('[data-test="lp-over"]')).toBeNull();
    submit();
    const req = http.expectOne('/api/finance/lab-payments');
    expect(req.request.body).toMatchObject({
      laboratoryId: 'l1',
      amount: '150000',
      methodId: 'm1',
      allocations: [
        { labOrderId: 'lo1', amount: '100000' },
        { labOrderId: 'lo2', amount: '50000' },
      ],
    });
    expect(req.request.body.idempotencyKey.length).toBeGreaterThan(10);
    req.flush({ id: 'lp1', number: 'LP-000001', amount: '150000', paidAt: '2026-03-12T15:00:00Z', status: 'ACTIVE' });
    flushReload();
  });

  const PAYMENTS: LabPaymentView[] = [
    labPayment(),
    labPayment({ id: 'lp2', number: 'LP-000002', amount: '20000', paidAt: '2026-03-13T15:00:00Z', method: { id: 'm1', label: 'Medio de prueba' }, status: 'VOIDED', applied: '0', unapplied: '0', allocations: [], voided: { reason: 'Pago equivocado', actorName: 'Usuaria de prueba', at: '2026-03-14T15:00:00Z' } }),
  ];

  it('lista TODOS los pagos: el anulado se distingue por etiqueta y estilo, con motivo, quién y cuándo; solo el vigente tiene «Anular pago»', () => {
    const { el } = setup(ALL, labBalance(), PAYMENTS);
    const rows = el.querySelectorAll('[data-test="lab-payment-row"]');
    expect(rows.length).toBe(2);
    expect(rows[0].textContent).toContain('Vigente');
    expect(rows[0].textContent).toContain('Medio de prueba');
    expect(rows[0].querySelector('[data-test="lab-allocations"]')?.textContent).toMatch(/OT-000001.*50\.000/);
    expect(rows[1].textContent).toContain('Anulado');
    expect(rows[1].classList.contains('fin-row--reversed')).toBe(true);
    const info = rows[1].querySelector('[data-test="lab-void-info"]')?.textContent ?? '';
    expect(info).toContain('Pago equivocado');
    expect(info).toContain('Usuaria de prueba');
    expect(rows[1].querySelectorAll('button').length).toBe(0);
    expect(rows[0].querySelectorAll('button').length).toBe(1);
  });

  it('anula con motivo, refresca saldo y lista y NO elimina la fila', () => {
    const { fixture, el, button } = setup(ALL, labBalance(), PAYMENTS);
    button('Anular pago').click();
    fixture.detectChanges();
    const area = el.querySelector('app-reason-dialog textarea') as HTMLTextAreaElement;
    area.value = 'Pago equivocado';
    area.dispatchEvent(new Event('input'));
    (el.querySelector('app-reason-dialog form') as HTMLFormElement).dispatchEvent(new Event('submit'));
    const req = http.expectOne('/api/finance/lab-payments/lp1/void');
    expect(req.request.body).toEqual({ reason: 'Pago equivocado' });
    req.flush({ ...PAYMENTS[0], status: 'VOIDED' });
    const voided: LabPaymentView = { ...PAYMENTS[0], status: 'VOIDED', voided: { reason: 'Pago equivocado', actorName: 'Usuaria de prueba', at: '2026-03-15T15:00:00Z' } };
    flushReload(labBalance({ paid: '0', outstanding: '200000' }), [voided, PAYMENTS[1]]);
    fixture.detectChanges();
    expect(el.querySelectorAll('[data-test="lab-payment-row"]').length).toBe(2);
    expect(el.querySelectorAll('[data-test="lab-void-info"]').length).toBe(2);
    expect(el.textContent).not.toContain('Anular pago');
    expect(text(el, '[data-balance="outstanding"]')).toContain('$ 200.000');
  });

  it('ALREADY_VOIDED muestra un mensaje claro y actualiza la lista; 403 explica la falta de permiso', () => {
    const { fixture, el, button } = setup(ALL, labBalance(), PAYMENTS);
    const attempt = () => {
      button('Anular pago').click();
      fixture.detectChanges();
      const area = el.querySelector('app-reason-dialog textarea') as HTMLTextAreaElement;
      area.value = 'Pago equivocado';
      area.dispatchEvent(new Event('input'));
      (el.querySelector('app-reason-dialog form') as HTMLFormElement).dispatchEvent(new Event('submit'));
    };
    attempt();
    http.expectOne('/api/finance/lab-payments/lp1/void').flush({ code: 'ALREADY_VOIDED', detail: 'x' }, { status: 409, statusText: 'Conflict' });
    flushReload(labBalance(), PAYMENTS);
    fixture.detectChanges();
    expect(el.querySelector('app-reason-dialog')?.textContent).toContain('ya había sido anulado');
    (Array.from(el.querySelectorAll('app-reason-dialog button')).find((b) => b.textContent?.trim() === 'Cancelar') as HTMLButtonElement).click();
    fixture.detectChanges();
    attempt();
    http.expectOne('/api/finance/lab-payments/lp1/void').flush({ detail: 'x' }, { status: 403, statusText: 'Forbidden' });
    fixture.detectChanges();
    expect(el.querySelector('app-reason-dialog')?.textContent).toContain('No tienes permiso');
  });

  it('sin pagos muestra el estado vacío y con falla de carga ofrece reintentar', () => {
    const empty = setup(ALL, labBalance(), []);
    expect(empty.el.textContent).toContain('Aún no hay pagos registrados');
    TestBed.resetTestingModule();
    const failed = setup(ALL, labBalance(), [], true);
    expect(failed.el.textContent).toContain('error en el servidor');
    const retry = Array.from(failed.el.querySelectorAll('button')).find((b) => /reintentar/i.test(b.textContent ?? ''));
    expect(retry).toBeTruthy();
  });

  it('muestra el estado de carga mientras llegan los pagos', () => {
    TestBed.configureTestingModule({ providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
    signInWith(ALL);
    const fixture = TestBed.createComponent(LaboratoryDetailPage);
    fixture.componentRef.setInput('id', 'l1');
    fixture.detectChanges();
    http.expectOne('/api/finance/laboratories/l1/balance').flush(labBalance());
    http.expectOne('/api/finance/laboratories').flush([]);
    http.expectOne('/api/finance/payment-methods').flush([METHOD]);
    fixture.detectChanges();
    expect((fixture.nativeElement as HTMLElement).textContent).toContain('Cargando pagos');
    payReq().flush([]);
  });

  it('el historial del trabajo muestra costos y cambios de fechas', () => {
    const { fixture, el, button } = setup(ALL);
    button('Historial').click();
    fixture.detectChanges();
    const req = http.expectOne('/api/finance/lab-orders/lo1');
    req.flush(
      labOrder({
        costs: [
          { version: 1, amount: '200000', kind: 'AGREED', reason: null, actorName: null, at: '2026-03-02T15:00:00Z' },
          { version: 2, amount: '250000', kind: 'ADJUSTED', reason: 'Nueva tarifa', actorName: null, at: '2026-03-05T15:00:00Z' },
        ],
        dateEvents: [{ kind: 'REQUESTED', occurredOn: '2026-03-02', previousOn: '2026-03-01', reason: 'Corrección', actorName: null, at: '2026-03-03T15:00:00Z' }],
      }),
    );
    fixture.detectChanges();
    expect(el.querySelectorAll('[data-test="cost-entry"]').length).toBe(2);
    expect(el.querySelector('[data-test="date-event"]')?.textContent).toContain('Fecha de solicitud');
  });
});
