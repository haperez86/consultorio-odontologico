import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { signInWith } from '../../../core/auth/testing';
import { PlansSectionComponent } from './plans-section.component';
import { PlanDetail, PlanItem, PlanSummary } from './plans.models';

const BASE = '/api/patients/p1/clinical-record/treatment-plans';
const author = { id: 'u1', displayName: 'Profesional de Prueba' };

function summary(overrides: Partial<PlanSummary> = {}): PlanSummary {
  return {
    id: 'pl1',
    title: 'Plan de prueba',
    status: 'EN_CURSO',
    createdAt: '2026-12-11T15:00:00Z',
    author,
    itemCounts: { total: 3, pending: 1, inProgress: 1, done: 1, cancelled: 0 },
    ...overrides,
  };
}

function item(overrides: Partial<PlanItem> = {}): PlanItem {
  return {
    id: 'i1',
    seq: 1,
    description: 'Resina de prueba',
    serviceId: 's1',
    serviceName: 'Resinas',
    toothCode: 16,
    surface: 'O',
    plannedSessions: 2,
    doneSessions: 1,
    status: 'EN_CURSO',
    version: 3,
    ...overrides,
  };
}

function detail(overrides: Partial<PlanDetail> = {}): PlanDetail {
  return {
    ...summary(),
    objective: 'Objetivo de prueba',
    alternatives: null,
    risks: 'Riesgo de prueba',
    version: 4,
    items: [item(), item({ id: 'i2', seq: 2, description: 'Limpieza de prueba', status: 'PENDIENTE', doneSessions: 0, serviceName: null, serviceId: null, toothCode: null, surface: null })],
    events: [
      { eventType: 'PLAN_CREATED', itemId: null, fromStatus: null, toStatus: 'PROPUESTO', encounterId: null, occurredAt: '2026-12-11T15:00:00Z', actor: author },
      { eventType: 'ITEM_STATUS', itemId: 'i1', fromStatus: 'PENDIENTE', toStatus: 'EN_CURSO', encounterId: 'e1', occurredAt: '2026-12-11T16:00:00Z', actor: author },
    ],
    ...overrides,
  };
}

describe('PlansSectionComponent', () => {
  let http: HttpTestingController;

  function setup(inputs: { openEncounterId?: string | null; canWrite?: boolean; permissions?: string[] } = {}) {
    TestBed.configureTestingModule({ providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
    if (inputs.permissions) {
      signInWith(inputs.permissions);
    }
    const fixture = TestBed.createComponent(PlansSectionComponent);
    fixture.componentRef.setInput('patientId', 'p1');
    fixture.componentRef.setInput('openEncounterId', inputs.openEncounterId ?? null);
    fixture.componentRef.setInput('canWrite', inputs.canWrite ?? false);
    let changes = 0;
    fixture.componentInstance.changed.subscribe(() => changes++);
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    const flushList = (list: PlanSummary[]) => {
      http.expectOne((r) => r.url === BASE).flush(list);
      fixture.detectChanges();
    };
    const button = (text: string) =>
      [...el.querySelectorAll<HTMLButtonElement>('button')].find((b) => b.textContent?.includes(text))!;
    const type = (selector: string, value: string) => {
      const f = el.querySelector<HTMLInputElement>(selector)!;
      f.value = value;
      f.dispatchEvent(new Event('input'));
      f.dispatchEvent(new Event('change'));
    };
    const openDetail = (d = detail()) => {
      flushList([summary()]);
      button('Ver detalle').click();
      http.expectOne(`${BASE}/pl1`).flush(d);
      fixture.detectChanges();
    };
    return { fixture, el, flushList, button, type, openDetail, changes: () => changes };
  }

  afterEach(() => http.verify());

  it('lista planes con estado y avance, sin precios', () => {
    const { el, flushList } = setup();
    expect(el.textContent).toContain('Cargando planes');
    flushList([summary()]);
    expect(el.textContent).toContain('Plan de prueba');
    expect(el.textContent).toContain('En curso');
    expect(el.textContent).toContain('1 de 3 ítems realizados');
    expect(el.textContent).not.toMatch(/\$|precio/i);
  });

  it('estado vacío, filtro por estado y error con reintento', () => {
    const { el, fixture, flushList } = setup();
    flushList([]);
    expect(el.textContent).toContain('Aún no hay planes de tratamiento.');
    const select = el.querySelector<HTMLSelectElement>('#plan-filter')!;
    select.value = 'CANCELADO';
    select.dispatchEvent(new Event('change'));
    fixture.detectChanges();
    const req = http.expectOne((r) => r.url === BASE);
    expect(req.request.params.get('status')).toBe('CANCELADO');
    req.flush(null, { status: 500, statusText: 'x' });
    fixture.detectChanges();
    expect(el.querySelector('[role="alert"]')?.textContent).toContain('No se pudieron cargar los planes');
  });

  it('muestra el detalle: objetivo, riesgos, ítems con pieza/superficie/sesiones, bitácora y texto de ayuda', () => {
    const { el, openDetail } = setup();
    openDetail();
    const text = el.textContent!;
    expect(text).toContain('Objetivo de prueba');
    expect(text).toContain('Riesgo de prueba');
    expect(text).toContain('Sin especificar');
    expect(text).toContain('Pieza 16, Oclusal / incisal (O)');
    expect(text).toContain('Sesiones realizadas: 1 de 2');
    expect(text).toContain('Servicio: Resinas');
    expect(text).toContain('solo cuando se registran procedimientos en una atención');
    expect(text).toContain('Plan creado');
    expect(text).toContain('Pendiente → En curso');
    expect(text).not.toContain('Editar plan');
    expect(text).not.toContain('Agregar ítem');
  });

  it('muestra en la bitácora el motivo de cancelación solo en los eventos que lo tienen', () => {
    const { el, openDetail } = setup();
    openDetail(detail({
      events: [
        { eventType: 'PLAN_CREATED', itemId: null, fromStatus: null, toStatus: 'PROPUESTO', encounterId: null, occurredAt: '2026-12-11T15:00:00Z', actor: author, reason: null },
        { eventType: 'ITEM_STATUS', itemId: 'i1', fromStatus: 'PENDIENTE', toStatus: 'CANCELADO', encounterId: null, occurredAt: '2026-12-11T16:00:00Z', actor: author, reason: 'Motivo de prueba' },
      ],
    }));
    expect(el.textContent).toContain('Motivo: Motivo de prueba');
    expect(el.textContent!.match(/Motivo:/g)!.length).toBe(1);
  });

  it('crea un plan con el body correcto y abre su detalle', () => {
    const { el, fixture, flushList, button, type, changes } = setup({ openEncounterId: 'e1', canWrite: true });
    flushList([]);
    button('Nuevo plan').click();
    fixture.detectChanges();
    type('#pl-title', ' Plan nuevo ');
    type('#pl-obj', 'Objetivo escrito');
    el.querySelector('form')!.dispatchEvent(new Event('submit'));
    const post = http.expectOne(BASE);
    expect(post.request.method).toBe('POST');
    expect(post.request.body).toEqual({ title: 'Plan nuevo', objective: 'Objetivo escrito' });
    post.flush({ id: 'pl9' });
    http.expectOne(`${BASE}/pl9`).flush(detail({ id: 'pl9', title: 'Plan nuevo', status: 'PROPUESTO' }));
    fixture.detectChanges();
    expect(changes()).toBe(1);
    expect(el.querySelector('#plan-title')?.textContent).toContain('Plan nuevo');
    expect(el.textContent).toContain('Plan creado.');
  });

  it('exige título para crear', () => {
    const { el, fixture, flushList, button } = setup({ openEncounterId: 'e1', canWrite: true });
    flushList([]);
    button('Nuevo plan').click();
    fixture.detectChanges();
    el.querySelector('form')!.dispatchEvent(new Event('submit'));
    fixture.detectChanges();
    http.expectNone(BASE);
    expect(el.textContent).toContain('Escribe el título del plan');
  });

  it('edita el plan enviando la versión y muestra 409 con el mensaje del servidor', () => {
    const { el, fixture, button, type, openDetail } = setup({ openEncounterId: 'e1', canWrite: true });
    openDetail();
    button('Editar plan').click();
    fixture.detectChanges();
    type('#pl-title', 'Título editado');
    el.querySelector('form')!.dispatchEvent(new Event('submit'));
    const put = http.expectOne(`${BASE}/pl1`);
    expect(put.request.method).toBe('PUT');
    expect(put.request.body).toEqual({ title: 'Título editado', objective: 'Objetivo de prueba', risks: 'Riesgo de prueba', version: 4 });
    put.flush({ detail: 'El registro cambió mientras lo editabas. Recarga e inténtalo de nuevo.' }, { status: 409, statusText: 'Conflict' });
    http.expectOne(`${BASE}/pl1`).flush(detail({ version: 5 }));
    fixture.detectChanges();
    expect(el.querySelector('sn-sheet [role="alert"]')?.textContent).toContain('El registro cambió mientras lo editabas');
  });

  it('agrega un ítem con servicio activo, pieza, superficie y sesiones', () => {
    const { el, fixture, button, type, openDetail, changes } = setup({ openEncounterId: 'e1', canWrite: true });
    openDetail();
    button('Agregar ítem').click();
    fixture.detectChanges();
    http.expectOne((r) => r.url === '/api/services').flush([
      { id: 's1', name: 'Resinas', active: true, referencePrice: null },
    ]);
    fixture.detectChanges();
    type('#it-desc', 'Resina en molar');
    type('#it-service', 's1');
    type('#it-tooth', '16');
    fixture.detectChanges();
    type('#it-surface', 'O');
    type('#it-sessions', '2');
    el.querySelector('form')!.dispatchEvent(new Event('submit'));
    const post = http.expectOne(`${BASE}/pl1/items`);
    expect(post.request.body).toEqual({ description: 'Resina en molar', serviceId: 's1', toothCode: 16, surface: 'O', plannedSessions: 2 });
    post.flush({});
    http.expectOne(`${BASE}/pl1`).flush(detail());
    expect(changes()).toBe(1);
  });

  it('solo los ítems pendientes se editan (con su versión) y pendientes o en curso se cancelan', () => {
    const { el, fixture, button, type, openDetail } = setup({ openEncounterId: 'e1', canWrite: true });
    openDetail();
    expect([...el.querySelectorAll('button')].filter((b) => b.textContent?.includes('Editar') && !b.textContent.includes('plan'))).toHaveLength(1);
    expect([...el.querySelectorAll('button')].filter((b) => b.textContent?.includes('Cancelar ítem'))).toHaveLength(2);
    button('Editar ítem').click();
    fixture.detectChanges();
    http.expectOne((r) => r.url === '/api/services').flush([]);
    fixture.detectChanges();
    type('#it-desc', 'Limpieza editada');
    el.querySelector('form')!.dispatchEvent(new Event('submit'));
    const put = http.expectOne(`${BASE}/pl1/items/i2`);
    expect(put.request.method).toBe('PUT');
    expect(put.request.body).toEqual({ description: 'Limpieza editada', plannedSessions: 2, version: 3 });
    put.flush({});
    http.expectOne(`${BASE}/pl1`).flush(detail());
  });

  it('cancela un ítem con confirmación y motivo; 403 muestra texto de permiso', () => {
    const { el, fixture, button, type, openDetail } = setup({ openEncounterId: 'e1', canWrite: true });
    openDetail();
    el.querySelectorAll<HTMLButtonElement>('.sn-item-card button.sn-btn--danger')[1].click();
    fixture.detectChanges();
    expect(el.querySelector('sn-sheet')?.textContent).toContain('Limpieza de prueba');
    type('#cn-reason', 'No se realizará');
    el.querySelector('form')!.dispatchEvent(new Event('submit'));
    const post = http.expectOne(`${BASE}/pl1/items/i2/cancel`);
    expect(post.request.body).toEqual({ reason: 'No se realizará' });
    post.flush({}, { status: 403, statusText: 'Forbidden' });
    fixture.detectChanges();
    expect(el.querySelector('sn-sheet [role="alert"]')?.textContent).toContain('No tienes permiso');
    expect(button('Volver')).toBeTruthy();
  });

  it('cancela el plan', () => {
    const { el, fixture, button, openDetail, changes } = setup({ openEncounterId: 'e1', canWrite: true });
    openDetail();
    button('Cancelar plan').click();
    fixture.detectChanges();
    expect(el.querySelector('sn-sheet')?.textContent).toContain('no se puede deshacer');
    el.querySelector('form')!.dispatchEvent(new Event('submit'));
    const post = http.expectOne(`${BASE}/pl1/status`);
    expect(post.request.body).toEqual({ to: 'CANCELADO' });
    post.flush({});
    http.expectOne(`${BASE}/pl1`).flush(detail({ status: 'CANCELADO' }));
    fixture.detectChanges();
    expect(changes()).toBe(1);
    expect(el.textContent).toContain('Cancelado');
    expect(el.textContent).not.toContain('Editar plan');
  });

  it('solo lectura: sin atención o sin permiso no hay controles de escritura', () => {
    const a = setup({ canWrite: true });
    a.openDetail();
    expect(a.el.textContent).toContain('Abre una atención para registrar.');
    expect(a.el.textContent).not.toContain('Cancelar plan');
    expect(a.el.textContent).not.toContain('Cancelar ítem');
    http.verify();
    TestBed.resetTestingModule();
    const b = setup({ openEncounterId: 'e1', canWrite: false });
    b.flushList([summary()]);
    expect(b.el.textContent).not.toContain('Nuevo plan');
    expect(b.el.textContent).toContain('Solo lectura');
  });

  it('un plan completado no se edita aunque haya atención', () => {
    const { el, openDetail } = setup({ openEncounterId: 'e1', canWrite: true });
    openDetail(detail({ status: 'COMPLETADO' }));
    expect(el.textContent).not.toContain('Editar plan');
    expect(el.textContent).not.toContain('Agregar ítem');
  });

  describe('documentos del procedimiento (V23)', () => {
    const doc = {
      id: 'd1', status: 'FIRMADO', templateCode: 'X', templateName: 'Formato sintetico', versionNo: 2,
      createdAt: '2026-12-10T10:00:00Z', issuedAt: '2026-12-10T11:00:00Z', completedAt: '2026-12-10T12:00:00Z', documentSetId: null,
      treatmentItemId: 'i1', classification: 'TREATMENT_ITEM', linkScope: 'TREATMENT_ITEM',
      unsignedPdfSha256: 'b'.repeat(64), finalPdfSha256: 'a'.repeat(64), participants: [],
    };

    it('sin permisos de documentos no muestra el bloque', () => {
      const { el, openDetail } = setup({ permissions: ['clinical:read'] });
      openDetail();
      expect(el.textContent).not.toContain('Documentos');
    });

    it('el bloque se carga al expandir, muestra el mismo documento/SHA-256 y ofrece emitir solo con document:issue', () => {
      const { el, fixture, button, openDetail } = setup({ permissions: ['clinical:read', 'document:issue'] });
      openDetail();
      http.expectNone((r) => r.url === '/api/patient-documents');
      button('Documentos').click();
      fixture.detectChanges();
      const req = http.expectOne((r) => r.url === '/api/patient-documents');
      expect(req.request.params.get('treatmentItemId')).toBe('i1');
      req.flush([doc]);
      fixture.detectChanges();
      expect(el.querySelector('.ld__sha')!.getAttribute('title')).toBe(doc.finalPdfSha256);
      const issue = el.querySelector<HTMLAnchorElement>('a[href*="/documentos/nuevo"]')!;
      expect(issue.getAttribute('href')).toContain('treatmentItemId=i1');
      expect(issue.textContent).toContain('Emitir documento');
    });

    it('con solo document:read consulta pero no ofrece emitir', () => {
      const { el, fixture, button, openDetail } = setup({ permissions: ['clinical:read', 'document:read'] });
      openDetail();
      button('Documentos').click();
      fixture.detectChanges();
      http.expectOne((r) => r.url === '/api/patient-documents').flush([doc]);
      fixture.detectChanges();
      expect(el.textContent).toContain('Formato sintetico');
      expect(el.querySelector('a[href*="/documentos/nuevo"]')).toBeNull();
    });
  });
});
