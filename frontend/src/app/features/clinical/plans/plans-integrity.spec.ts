import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, TestRequest, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { PlanDetail, PlanItem, PlanSummary } from './plans.models';
import { PlansSectionComponent } from './plans-section.component';

const base = (patient: string) => `/api/patients/${patient}/clinical-record/treatment-plans`;
const BASE = base('p1');
const author = { id: 'u1', displayName: 'Profesional de Prueba' };

const summary = (key: string): PlanSummary => ({
  id: `pl${key}`,
  title: `Plan ficticio ${key}`,
  status: 'PROPUESTO',
  createdAt: '2026-12-11T15:00:00Z',
  author,
  itemCounts: { total: 1, pending: 1, inProgress: 0, done: 0, cancelled: 0 },
});
const item = (key: string): PlanItem => ({
  id: `it${key}`,
  seq: 1,
  description: `Ítem ficticio ${key}`,
  serviceId: null,
  serviceName: null,
  toothCode: null,
  surface: null,
  plannedSessions: 1,
  doneSessions: 0,
  status: 'PENDIENTE',
  version: 7,
});
const detail = (key: string): PlanDetail => ({ ...summary(key), objective: null, alternatives: null, risks: null, version: 2, items: [item(key)], events: [] });

/** R5.4-A, I-04: cada consulta y cada escritura conservan el plan con el que empezaron. */
describe('Integridad de los planes de tratamiento (R5.4-A)', () => {
  let http: HttpTestingController;

  const late = (req: TestRequest, body: unknown, status = 200) => {
    if (!req.cancelled) {
      req.flush(body as object, status === 200 ? {} : { status, statusText: 'x' });
    }
  };

  function setup() {
    TestBed.configureTestingModule({ providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
    const fixture = TestBed.createComponent(PlansSectionComponent);
    fixture.componentRef.setInput('patientId', 'p1');
    fixture.componentRef.setInput('openEncounterId', 'e1');
    fixture.componentRef.setInput('canWrite', true);
    let changes = 0;
    fixture.componentInstance.changed.subscribe(() => changes++);
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    const detect = () => fixture.detectChanges();
    const list = (patient = 'p1', keys = ['A', 'B']) => {
      http.expectOne((r) => r.url === base(patient) && r.method === 'GET').flush(keys.map(summary));
      detect();
    };
    const button = (text: string, root: ParentNode = el) =>
      [...root.querySelectorAll<HTMLButtonElement>('button')].find((b) => b.textContent!.includes(text))!;
    const press = (text: string, root?: ParentNode) => {
      button(text, root).click();
      detect();
    };
    const open = (key: string) => {
      press(`: Plan ficticio ${key}`);
      return http.expectOne(`${BASE}/pl${key}`);
    };
    const back = () => {
      press('Volver a los planes');
      list();
    };
    const type = (selector: string, value: string) => {
      const f = el.querySelector<HTMLInputElement>(selector)!;
      f.value = value;
      f.dispatchEvent(new Event('input'));
      detect();
    };
    const submit = () => {
      el.querySelector('sn-sheet form')!.dispatchEvent(new Event('submit', { cancelable: true }));
      detect();
    };
    const addItem = (text: string) => {
      press('Agregar ítem');
      http.expectOne((r) => r.url === '/api/services').flush([]);
      type('#it-desc', text);
    };
    const title = () => el.querySelector('#plan-title')?.textContent;
    return { fixture, el, detect, list, button, press, open, back, type, submit, addItem, title, changes: () => changes };
  }

  afterEach(() => {
    try {
      http.verify();
    } finally {
      TestBed.resetTestingModule();
    }
  });

  it('la respuesta tardía de A no reemplaza a B y el ítem nuevo va a B', () => {
    const t = setup();
    t.list();
    const a = t.open('A');
    t.back();
    t.open('B').flush(detail('B'));
    t.detect();
    late(a, detail('A'));
    t.detect();
    expect(t.title()).toContain('Plan ficticio B');
    t.addItem('Pensado para B');
    t.submit();
    const post = http.expectOne((r) => r.method === 'POST');
    expect(post.request.url).toBe(`${BASE}/plB/items`);
    expect(post.request.body).toEqual({ description: 'Pensado para B', plannedSessions: 1 });
  });

  it('mientras B carga no se ve A ni sus acciones, y el error tardío de A no afecta a B', () => {
    const t = setup();
    t.list();
    t.open('A').flush(detail('A'));
    t.detect();
    t.back();
    const b = t.open('B');
    expect(t.el.textContent).toContain('Cargando plan…');
    expect(t.el.textContent).not.toContain('ficticio A');
    expect(t.button('Agregar ítem')).toBeUndefined();
    b.flush(detail('B'));
    t.detect();
    t.back();
    const a = t.open('A');
    t.back();
    t.open('B').flush(detail('B'));
    late(a, null, 500);
    t.detect();
    expect(t.title()).toContain('Plan ficticio B');
  });

  it('una respuesta que trae otro plan se trata como error', () => {
    const t = setup();
    t.list();
    t.open('B').flush(detail('A'));
    t.detect();
    expect(t.el.querySelector('[role="alert"]')?.textContent).toContain('No se pudo cargar el plan');
    expect(t.button('Agregar ítem')).toBeUndefined();
  });

  function pendingWriteOnAThenB() {
    const t = setup();
    t.list();
    t.open('A').flush(detail('A'));
    t.detect();
    t.addItem('Ítem de A');
    t.submit();
    const write = http.expectOne((r) => r.method === 'POST');
    expect(write.request.url).toBe(`${BASE}/plA/items`);
    t.press('Cancelar', t.el.querySelector('sn-sheet')!);
    t.back();
    t.open('B').flush(detail('B'));
    t.detect();
    t.addItem('Ítem de B');
    return { t, write };
  }

  it('si el guardado de A termina bien estando en B, el formulario de B sigue abierto e intacto', () => {
    const { t, write } = pendingWriteOnAThenB();
    write.flush({});
    t.detect();
    expect(t.el.querySelector<HTMLInputElement>('#it-desc')?.value).toBe('Ítem de B');
    expect(t.el.textContent).not.toContain('Ítem agregado.');
    expect(t.title()).toContain('Plan ficticio B');
    expect(t.changes()).toBe(1);
    t.submit();
    const own = http.expectOne((r) => r.method === 'POST');
    expect(own.request.url).toBe(`${BASE}/plB/items`);
    own.flush({});
    http.expectOne(`${BASE}/plB`).flush(detail('B'));
    t.detect();
    expect(t.el.querySelector('sn-sheet')).toBeNull();
    expect(t.el.textContent).toContain('Ítem agregado.');
  });

  it('si el guardado de A falla estando en B, avisa nombrando A, sin error en el formulario de B ni reintento', () => {
    const { t, write } = pendingWriteOnAThenB();
    expect(t.button('Guardar ítem').disabled).toBe(false);
    write.flush(null, { status: 409, statusText: 'x' });
    t.detect();
    expect(t.el.querySelector('sn-sheet [role="alert"]')).toBeNull();
    expect(t.el.querySelector('[role="alert"]')?.textContent).toContain('Plan ficticio A');
    expect(t.el.querySelector<HTMLInputElement>('#it-desc')?.value).toBe('Ítem de B');
    t.submit();
    http.expectOne((r) => r.method === 'POST').flush({});
    http.expectOne(`${BASE}/plB`).flush(detail('B'));
    t.detect();
    expect(t.el.querySelector('[role="alert"]')?.textContent).toContain('Plan ficticio A');
    t.press('Entendido');
    expect(t.el.querySelector('[role="alert"]')).toBeNull();
  });

  it('un plan creado tarde no saca al usuario del plan que ya abrió', () => {
    const t = setup();
    t.list();
    t.press('Nuevo plan');
    t.type('#pl-title', 'Plan ficticio C');
    t.submit();
    const write = http.expectOne((r) => r.method === 'POST');
    t.press('Cancelar', t.el.querySelector('sn-sheet')!);
    t.open('B').flush(detail('B'));
    t.detect();
    write.flush({ id: 'plC' });
    t.detect();
    expect(t.title()).toContain('Plan ficticio B');
    expect(t.el.textContent).not.toContain('Plan creado.');
  });

  it('volver a abrir el formulario del mismo plan no permite enviar mientras hay un guardado en curso', () => {
    const t = setup();
    t.list();
    t.open('A').flush(detail('A'));
    t.detect();
    t.addItem('Ítem de A');
    t.submit();
    http.expectOne((r) => r.method === 'POST');
    t.press('Cancelar', t.el.querySelector('sn-sheet')!);
    t.addItem('Otra vez');
    t.submit();
    http.expectNone((r) => r.method === 'POST');
  });

  it('editar y cancelar un ítem usan el plan y el ítem de su formulario', () => {
    const t = setup();
    t.list();
    const a = t.open('A');
    t.back();
    t.open('B').flush(detail('B'));
    t.detect();
    t.press('Editar ítem');
    http.expectOne((r) => r.url === '/api/services').flush([]);
    late(a, detail('A'));
    t.detect();
    t.type('#it-desc', 'Editado');
    t.submit();
    const put = http.expectOne((r) => r.method === 'PUT');
    expect(put.request.url).toBe(`${BASE}/plB/items/itB`);
    expect(put.request.body).toEqual({ description: 'Editado', plannedSessions: 1, version: 7 });
    put.flush({});
    http.expectOne(`${BASE}/plB`).flush(detail('B'));
    t.detect();
    t.press('Cancelar ítem');
    t.submit();
    expect(http.expectOne((r) => r.method === 'POST').request.url).toBe(`${BASE}/plB/items/itB/cancel`);
  });

  it('al cambiar de paciente se retira el plan abierto y se ignoran sus respuestas', () => {
    const t = setup();
    t.list();
    const a = t.open('A');
    t.fixture.componentRef.setInput('patientId', 'p2');
    t.detect();
    late(a, detail('A'));
    t.list('p2', ['Z']);
    expect(t.el.textContent).toContain('Plan ficticio Z');
    expect(t.el.textContent).not.toContain('ficticio A');
  });

  it('la lista muestra el resultado del último filtro elegido, no el que llegó al final', () => {
    const t = setup();
    t.list();
    const select = t.el.querySelector<HTMLSelectElement>('#plan-filter')!;
    const pick = (value: string) => {
      select.value = value;
      select.dispatchEvent(new Event('change'));
      t.detect();
      return http.expectOne((r) => r.url === BASE);
    };
    const cancelled = pick('CANCELADO');
    pick('').flush([summary('A'), summary('B')]);
    late(cancelled, []);
    t.detect();
    expect(t.el.querySelectorAll('.psec__list li')).toHaveLength(2);
  });
});
