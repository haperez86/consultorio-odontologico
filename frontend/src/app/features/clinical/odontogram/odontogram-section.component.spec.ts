import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { OdontogramSectionComponent } from './odontogram-section.component';
import { fakeConditions, fakeFinding, fakeOdontogram } from './testing';

const BASE = '/api/patients/p1/clinical-record/odontogram';

describe('OdontogramSectionComponent', () => {
  let http: HttpTestingController;

  function setup(inputs: { openEncounterId?: string | null; canWrite?: boolean; wide?: boolean } = {}) {
    vi.stubGlobal('matchMedia', () => ({ matches: inputs.wide ?? false, addEventListener: () => undefined, removeEventListener: () => undefined }));
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
    const fixture = TestBed.createComponent(OdontogramSectionComponent);
    fixture.componentRef.setInput('patientId', 'p1');
    fixture.componentRef.setInput('openEncounterId', inputs.openEncounterId ?? null);
    fixture.componentRef.setInput('canWrite', inputs.canWrite ?? false);
    let changes = 0;
    fixture.componentInstance.changed.subscribe(() => changes++);
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    const flushInitial = (odo = fakeOdontogram()) => {
      http.expectOne('/api/clinical/tooth-conditions').flush(fakeConditions());
      const req = http.expectOne((r) => r.url === BASE);
      expect(req.request.params.get('dentition')).toBe('ADULT');
      req.flush(odo);
      fixture.detectChanges();
    };
    const pickTooth = (code: number) => {
      el.querySelector<SVGElement>(`[data-tooth="${code}"] .tooth__hit`)!.dispatchEvent(new MouseEvent('click', { bubbles: true }));
      fixture.detectChanges();
    };
    return { fixture, el, flushInitial, pickTooth, changes: () => changes };
  }

  afterEach(() => {
    http.verify();
    vi.unstubAllGlobals();
  });

  it('carga el odontograma, muestra 32 piezas y el aviso de abrir una atención', () => {
    const { el, flushInitial } = setup({ canWrite: true });
    expect(el.textContent).toContain('Cargando odontograma');
    flushInitial();
    expect(el.querySelectorAll('[data-tooth]')).toHaveLength(32);
    expect(el.textContent).toContain('Abre una atención para registrar.');
    expect(el.textContent).toContain('pendiente de validación por el odontólogo');
  });

  it('muestra error con reintento', () => {
    const { el, fixture } = setup();
    http.expectOne('/api/clinical/tooth-conditions').flush([]);
    http.expectOne((r) => r.url === BASE).flush(null, { status: 500, statusText: 'x' });
    fixture.detectChanges();
    expect(el.querySelector('[role="alert"]')?.textContent).toContain('No se pudo cargar el odontograma');
    el.querySelector<HTMLButtonElement>('[role="alert"] button')!.click();
    http.expectOne((r) => r.url === BASE).flush(fakeOdontogram());
  });

  it('conmuta a dentición temporal y pide dentition=TEMPORARY (20 piezas)', () => {
    const { el, fixture, flushInitial } = setup();
    flushInitial();
    [...el.querySelectorAll<HTMLButtonElement>('.osec__switch button')].find((b) => b.textContent?.includes('Temporal'))!.click();
    fixture.detectChanges();
    const req = http.expectOne((r) => r.url === BASE);
    expect(req.request.params.get('dentition')).toBe('TEMPORARY');
    req.flush(fakeOdontogram('TEMPORARY'));
    fixture.detectChanges();
    expect(el.querySelectorAll('[data-tooth]')).toHaveLength(20);
  });

  it('sin atención abierta no hay formulario; el historial de la pieza se carga con autor y fecha', () => {
    const { el, fixture, flushInitial, pickTooth } = setup({ canWrite: true });
    flushInitial();
    pickTooth(16);
    http.expectOne(`${BASE}/teeth/16/history`).flush([
      fakeFinding({ id: 'a', createdAt: '2026-12-10T15:00:00Z', conditionCode: 'SANO', conditionName: 'Sin hallazgos' }),
      fakeFinding({ id: 'b', createdAt: '2026-12-11T15:00:00Z', notes: 'Nota de prueba' }),
    ]);
    fixture.detectChanges();
    expect(el.querySelector('sn-sheet')).not.toBeNull();
    expect(el.querySelector('form')).toBeNull();
    const items = el.querySelectorAll('.tp__hist li');
    expect(items).toHaveLength(2);
    expect(items[0].textContent).toContain('Caries');
    expect(items[0].textContent).toContain('Profesional de Prueba');
    expect(items[0].textContent).toContain('Nota de prueba');
  });

  it('en pantalla ancha el detalle va en un panel lateral y no en una hoja', () => {
    const { el, fixture, flushInitial, pickTooth } = setup({ canWrite: true, wide: true });
    flushInitial();
    expect(el.querySelector('.osec__panel')?.textContent).toContain('Selecciona una pieza');
    pickTooth(16);
    http.expectOne(`${BASE}/teeth/16/history`).flush([]);
    fixture.detectChanges();
    expect(el.querySelector('sn-sheet')).toBeNull();
    expect(el.querySelector('.osec__panel')?.textContent).toContain('Pieza 16');
  });

  it('sin permiso de escritura tampoco hay formulario aunque haya atención', () => {
    const { el, fixture, flushInitial, pickTooth } = setup({ openEncounterId: 'e1', canWrite: false });
    flushInitial();
    pickTooth(16);
    http.expectOne(`${BASE}/teeth/16/history`).flush([]);
    fixture.detectChanges();
    expect(el.querySelector('form')).toBeNull();
    expect(el.textContent).toContain('Solo lectura');
  });

  it('con atención y permiso registra un hallazgo con el body correcto y refresca', () => {
    const { el, fixture, flushInitial, pickTooth, changes } = setup({ openEncounterId: 'e1', canWrite: true });
    flushInitial();
    pickTooth(16);
    http.expectOne(`${BASE}/teeth/16/history`).flush([]);
    fixture.detectChanges();
    // surface O via the large figure
    el.querySelectorAll<SVGElement>('sn-tooth-detail polygon')[2].dispatchEvent(new MouseEvent('click', { bubbles: true }));
    fixture.detectChanges();
    const cond = el.querySelector<HTMLSelectElement>('#odo-cond')!;
    // surface selected: whole-tooth-only conditions are filtered out
    expect([...cond.options].map((o) => o.value)).toEqual(['', 'SANO', 'CARIES']);
    cond.value = 'CARIES';
    cond.dispatchEvent(new Event('change'));
    const notes = el.querySelector<HTMLTextAreaElement>('#odo-notes')!;
    notes.value = '  Mancha de prueba ';
    notes.dispatchEvent(new Event('input'));
    el.querySelector('form')!.dispatchEvent(new Event('submit'));
    fixture.detectChanges();
    const post = http.expectOne(`${BASE}/findings`);
    expect(post.request.method).toBe('POST');
    expect(post.request.body).toEqual({
      encounterId: 'e1',
      toothCode: 16,
      surface: 'O',
      conditionCode: 'CARIES',
      notes: 'Mancha de prueba',
    });
    post.flush(fakeFinding());
    http.expectOne((r) => r.url === BASE).flush(fakeOdontogram('ADULT', { 16: { surfaces: { O: fakeFinding() } } }));
    http.expectOne(`${BASE}/teeth/16/history`).flush([fakeFinding()]);
    fixture.detectChanges();
    expect(changes()).toBe(1);
    expect(el.textContent).toContain('Hallazgo registrado.');
    expect(el.querySelector('[data-tooth="16"]')!.textContent).toContain('CA');
  });

  it('pieza completa: omite surface y solo ofrece condiciones de pieza', () => {
    const { el, fixture, flushInitial, pickTooth } = setup({ openEncounterId: 'e1', canWrite: true });
    flushInitial();
    pickTooth(11);
    http.expectOne(`${BASE}/teeth/11/history`).flush([]);
    fixture.detectChanges();
    const cond = el.querySelector<HTMLSelectElement>('#odo-cond')!;
    expect([...cond.options].map((o) => o.value)).toEqual(['', 'SANO', 'AUSENTE']);
    cond.value = 'AUSENTE';
    cond.dispatchEvent(new Event('change'));
    el.querySelector('form')!.dispatchEvent(new Event('submit'));
    const post = http.expectOne(`${BASE}/findings`);
    expect(post.request.body).toEqual({ encounterId: 'e1', toothCode: 11, conditionCode: 'AUSENTE' });
    post.flush({}, { status: 409, statusText: 'Conflict' });
    fixture.detectChanges();
    expect(el.querySelector('[role="alert"]')?.textContent).toContain('No se pudo registrar');
  });

  it('exige condición antes de enviar', () => {
    const { el, fixture, flushInitial, pickTooth } = setup({ openEncounterId: 'e1', canWrite: true });
    flushInitial();
    pickTooth(11);
    http.expectOne(`${BASE}/teeth/11/history`).flush([]);
    el.querySelector('form')!.dispatchEvent(new Event('submit'));
    fixture.detectChanges();
    http.expectNone(`${BASE}/findings`);
    expect(el.textContent).toContain('Selecciona una condición.');
  });
});
