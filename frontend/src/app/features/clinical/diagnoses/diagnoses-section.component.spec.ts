import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { DiagnosesSectionComponent } from './diagnoses-section.component';
import { DiagnosisEntry } from './diagnoses.models';

const BASE = '/api/patients/p1/clinical-record/diagnoses';

function entry(overrides: Partial<DiagnosisEntry> = {}): DiagnosisEntry {
  return {
    id: 'd1',
    toothCode: 16,
    description: 'Diagnóstico de prueba',
    status: 'ACTIVE',
    encounterId: 'e1',
    supersedesId: null,
    createdAt: '2026-12-11T15:00:00Z',
    author: { id: 'u1', displayName: 'Profesional de Prueba' },
    ...overrides,
  };
}

describe('DiagnosesSectionComponent', () => {
  let http: HttpTestingController;

  function setup(inputs: { openEncounterId?: string | null; canWrite?: boolean } = {}) {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
    const fixture = TestBed.createComponent(DiagnosesSectionComponent);
    fixture.componentRef.setInput('patientId', 'p1');
    fixture.componentRef.setInput('openEncounterId', inputs.openEncounterId ?? null);
    fixture.componentRef.setInput('canWrite', inputs.canWrite ?? false);
    let changes = 0;
    fixture.componentInstance.changed.subscribe(() => changes++);
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    const flushList = (list: DiagnosisEntry[], status = 'ACTIVE') => {
      const req = http.expectOne((r) => r.url === BASE);
      expect(req.request.params.get('status')).toBe(status);
      req.flush(list);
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
    return { fixture, el, flushList, button, type, changes: () => changes };
  }

  afterEach(() => http.verify());

  it('lista los vigentes con estado, pieza, autor y fecha; filtra por estado', () => {
    const { el, fixture, flushList, button } = setup();
    expect(el.textContent).toContain('Cargando diagnósticos');
    flushList([entry()]);
    expect(el.textContent).toContain('Diagnóstico de prueba');
    expect(el.textContent).toContain('Activo');
    expect(el.textContent).toContain('Pieza 16');
    expect(el.textContent).toContain('Profesional de Prueba');
    button('Resueltos').click();
    fixture.detectChanges();
    flushList([], 'RESOLVED');
    expect(el.textContent).toContain('No hay diagnósticos en este filtro.');
    button('Todos').click();
    fixture.detectChanges();
    flushList([entry({ status: 'RESOLVED' })], 'ALL');
    expect(el.textContent).toContain('Resuelto');
  });

  it('solo lectura: sin atención o sin permiso no hay botones de escritura', () => {
    const a = setup({ canWrite: true });
    a.flushList([entry()]);
    expect(a.el.textContent).toContain('Abre una atención para registrar.');
    expect(a.el.textContent).not.toContain('Nuevo diagnóstico');
    expect(a.el.textContent).not.toContain('Marcar resuelto');
    expect(a.el.textContent).toContain('Ver historial');
    http.verify();
    TestBed.resetTestingModule();
    const b = setup({ openEncounterId: 'e1', canWrite: false });
    b.flushList([entry()]);
    expect(b.el.textContent).toContain('Solo lectura');
    expect(b.el.textContent).not.toContain('Revisar');
  });

  it('crea un diagnóstico con el body correcto y refresca', () => {
    const { el, fixture, flushList, button, type, changes } = setup({ openEncounterId: 'e1', canWrite: true });
    flushList([]);
    button('Nuevo diagnóstico').click();
    fixture.detectChanges();
    type('#dx-desc', '  Texto escrito por el profesional ');
    type('#dx-tooth', '26');
    el.querySelector('form')!.dispatchEvent(new Event('submit'));
    const post = http.expectOne(BASE);
    expect(post.request.method).toBe('POST');
    expect(post.request.body).toEqual({ encounterId: 'e1', description: 'Texto escrito por el profesional', toothCode: 26 });
    post.flush(entry());
    flushList([entry()]);
    expect(changes()).toBe(1);
    expect(el.querySelector('sn-sheet')).toBeNull();
    expect(el.textContent).toContain('Diagnóstico registrado.');
  });

  it('exige descripción', () => {
    const { el, fixture, flushList, button } = setup({ openEncounterId: 'e1', canWrite: true });
    flushList([]);
    button('Nuevo diagnóstico').click();
    fixture.detectChanges();
    el.querySelector('form')!.dispatchEvent(new Event('submit'));
    fixture.detectChanges();
    http.expectNone(BASE);
    expect(el.textContent).toContain('Escribe la descripción del diagnóstico');
  });

  it('revisar envía una nueva entrada con solo lo que cambió; marcar resuelto envía status', () => {
    const { el, fixture, flushList, button, type } = setup({ openEncounterId: 'e1', canWrite: true });
    flushList([entry()]);
    button('Marcar resuelto').click();
    const resolve = http.expectOne(`${BASE}/d1/revise`);
    expect(resolve.request.body).toEqual({ encounterId: 'e1', status: 'RESOLVED' });
    resolve.flush(entry({ status: 'RESOLVED' }));
    flushList([]);
    fixture.detectChanges();

    TestBed.resetTestingModule();
    const s = setup({ openEncounterId: 'e1', canWrite: true });
    s.flushList([entry()]);
    s.button('Revisar').click();
    s.fixture.detectChanges();
    s.type('#dx-desc', 'Descripción corregida');
    s.el.querySelector('form')!.dispatchEvent(new Event('submit'));
    const rev = http.expectOne(`${BASE}/d1/revise`);
    expect(rev.request.body).toEqual({ encounterId: 'e1', description: 'Descripción corregida' });
    rev.flush(entry());
    s.flushList([entry()]);
  });

  it('muestra el mensaje del servidor ante 409 y un texto fijo ante 403', () => {
    const { el, fixture, flushList, button, type } = setup({ openEncounterId: 'e1', canWrite: true });
    flushList([entry()]);
    button('Revisar').click();
    fixture.detectChanges();
    type('#dx-desc', 'Otro texto');
    el.querySelector('form')!.dispatchEvent(new Event('submit'));
    http.expectOne(`${BASE}/d1/revise`).flush(
      { detail: 'El diagnóstico ya fue reemplazado.' },
      { status: 409, statusText: 'Conflict' },
    );
    fixture.detectChanges();
    expect(el.querySelector('sn-sheet [role="alert"]')?.textContent).toContain('El diagnóstico ya fue reemplazado.');
    el.querySelector('form')!.dispatchEvent(new Event('submit'));
    http.expectOne(`${BASE}/d1/revise`).flush({ detail: 'interno' }, { status: 403, statusText: 'Forbidden' });
    fixture.detectChanges();
    expect(el.querySelector('sn-sheet [role="alert"]')?.textContent).toContain('No tienes permiso para realizar esta acción.');
  });

  it('carga el historial de un diagnóstico bajo demanda', () => {
    const { el, fixture, flushList, button } = setup();
    flushList([entry()]);
    button('Ver historial').click();
    http.expectOne(`${BASE}/d1/history`).flush([entry({ id: 'd0', description: 'Versión anterior' }), entry()]);
    fixture.detectChanges();
    const items = el.querySelectorAll('.dsec__hist li');
    expect(items).toHaveLength(2);
    expect(items[1].textContent).toContain('Versión anterior');
    expect(button('Ocultar historial')).toBeTruthy();
  });

  it('muestra error con reintento', () => {
    const { el, fixture } = setup();
    http.expectOne((r) => r.url === BASE).flush(null, { status: 500, statusText: 'x' });
    fixture.detectChanges();
    expect(el.querySelector('[role="alert"]')?.textContent).toContain('No se pudieron cargar');
    el.querySelector<HTMLButtonElement>('[role="alert"] button')!.click();
    http.expectOne((r) => r.url === BASE).flush([]);
  });
});
