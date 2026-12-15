import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { OrthodonticsSectionComponent } from './orthodontics-section.component';
import { FieldKey, FieldState, OrthodonticsView, Version } from './orthodontics.models';

const BASE = '/api/patients/p1/clinical-record/orthodontics';

function version(over: Partial<Version> = {}): Version {
  return {
    id: 'v1', versionNo: 1, valueKind: 'VALUE', valueText: 'Valor sintetico', teeth: null, scopeCode: null,
    justification: null, printedJustification: null, source: 'DENTIST_ENTRY', action: 'TYPED',
    enteredByName: 'Dra. Sintetica', enteredAt: '2026-12-15T15:00:00Z', confirmation: null, ...over,
  };
}

function field(key: FieldKey, label: string, over: Partial<FieldState> = {}): FieldState {
  return {
    fieldKey: key, label, required: true,
    allowsNotApplicable: key === 'skeletal_class' || key === 'molar_class',
    allowsScope: key === 'involved_teeth',
    status: 'EMPTY', current: null, suggestions: [], references: [], ...over,
  };
}

function view(over: Partial<OrthodonticsView> = {}): OrthodonticsView {
  return {
    recordId: 'r1', canWrite: true, canConfirm: true,
    config: { classOptions: null, scopeOptions: [], minJustificationChars: 1, minPrintedChars: 1, printedMaxChars: 40 },
    fields: [
      field('orthodontic_diagnosis', 'Diagnóstico ortodóncico'),
      field('skeletal_class', 'Clase esqueletal'),
      field('molar_class', 'Clase molar'),
      field('involved_teeth', 'Dientes comprometidos'),
      field('estimated_treatment_time', 'Tiempo estimado de tratamiento'),
    ],
    confirmedCount: 0,
    pendingKeys: ['orthodontic_diagnosis', 'skeletal_class', 'molar_class', 'involved_teeth', 'estimated_treatment_time'],
    ...over,
  };
}

describe('OrthodonticsSectionComponent', () => {
  let http: HttpTestingController;

  function setup(v: OrthodonticsView = view(), canWrite = true) {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
    const fixture = TestBed.createComponent(OrthodonticsSectionComponent);
    fixture.componentRef.setInput('patientId', 'p1');
    fixture.componentRef.setInput('canWrite', canWrite);
    fixture.detectChanges();
    http.expectOne(BASE).flush(v);
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    const card = (key: FieldKey) => el.querySelector<HTMLElement>(`[data-field="${key}"]`)!;
    const button = (root: ParentNode, text: string) =>
      [...root.querySelectorAll<HTMLButtonElement>('button')].find((b) => b.textContent?.includes(text))!;
    const type = (selector: string, value: string) => {
      const f = el.querySelector<HTMLInputElement | HTMLTextAreaElement>(selector)!;
      f.value = value;
      f.dispatchEvent(new Event('input'));
      f.dispatchEvent(new Event('change'));
      fixture.detectChanges();
    };
    return { fixture, el, card, button, type };
  }

  afterEach(() => http.verify());

  it('muestra los cinco datos con estado en texto, sin «Sonrisa», y el resumen de pendientes', () => {
    const { el, card } = setup();
    expect(el.querySelectorAll('[data-field]').length).toBe(5);
    expect(card('molar_class').textContent).toContain('Sin dato');
    expect(el.querySelector('[data-testid="orth-summary"]')!.textContent).toContain('0 de 5 datos confirmados; faltan: Diagnóstico ortodóncico, Clase esqueletal');
    expect(el.querySelector('[data-testid="orth-pending"]')).not.toBeNull();
    expect(el.textContent).not.toContain('Sonrisa');
  });

  it('muestra valor, origen, versión, quién confirmó y cuándo; distingue «Sin confirmar» y «Confirmado»', () => {
    const v = view({
      fields: [
        field('orthodontic_diagnosis', 'Diagnóstico ortodóncico', {
          status: 'CONFIRMED',
          current: version({ versionNo: 3, source: 'EXAM', confirmation: { confirmedByName: 'Dr. Prueba', confirmedAt: '2026-12-15T16:00:00Z' } }),
        }),
        field('estimated_treatment_time', 'Tiempo estimado de tratamiento', { status: 'ENTERED', current: version({ valueText: '18 meses sintéticos' }) }),
      ],
    });
    const { card } = setup(v);
    const a = card('orthodontic_diagnosis').textContent!;
    expect(a).toContain('Confirmado');
    expect(a).toContain('Versión 3');
    expect(a).toContain('Examen');
    expect(a).toContain('Confirmado por Dr. Prueba el');
    const b = card('estimated_treatment_time').textContent!;
    expect(b).toContain('Sin confirmar');
    expect(b).toContain('18 meses sintéticos');
    expect(b).toContain('aún no está confirmada');
  });

  it('«Usar sugerencia» crea una versión sin confirmar (PUT) y nunca confirma', () => {
    const v = view({
      fields: [field('involved_teeth', 'Dientes comprometidos', { suggestions: [{ source: 'TREATMENT_PLAN', originLabel: 'Plan de tratamiento: ítem 1', valueText: null, teeth: [16], refId: 'it1' }] })],
    });
    const { fixture, el, card, button } = setup(v);
    expect(card('involved_teeth').textContent).toContain('Plan de tratamiento: ítem 1');
    expect(card('involved_teeth').textContent).toContain('no están confirmadas');
    button(card('involved_teeth'), 'Usar sugerencia').click();
    const req = http.expectOne((r) => r.method === 'PUT' && r.url === `${BASE}/involved_teeth`);
    expect(req.request.body).toMatchObject({ expectedVersionNo: 0, valueKind: 'VALUE', teeth: [16], action: 'SUGGESTION_COPIED', sourceRefId: 'it1' });
    req.flush(field('involved_teeth', 'Dientes comprometidos', { status: 'ENTERED', current: version({ versionNo: 1, valueText: null, teeth: [16], action: 'SUGGESTION_COPIED', source: 'TREATMENT_PLAN' }) }));
    fixture.detectChanges();
    http.expectNone((r) => r.url.endsWith('/confirm'));
    expect(card('involved_teeth').textContent).toContain('Sin confirmar');
    expect(el.querySelector('[data-testid="orth-notice"]')!.textContent).toContain('sin confirmar');
  });

  it('confirmación individual: un solo POST por tarjeta con la versión vigente y sin botón masivo', () => {
    const v = view({
      fields: [
        field('orthodontic_diagnosis', 'Diagnóstico ortodóncico', { status: 'ENTERED', current: version({ versionNo: 2 }) }),
        field('estimated_treatment_time', 'Tiempo estimado de tratamiento', { status: 'ENTERED', current: version({ id: 'v9', versionNo: 5 }) }),
      ],
    });
    const { fixture, el, card, button } = setup(v);
    expect([...el.querySelectorAll('button')].some((b) => /todo|todos/i.test(b.textContent ?? ''))).toBe(false);
    button(card('estimated_treatment_time'), 'Confirmar').click();
    const req = http.expectOne((r) => r.method === 'POST' && r.url.endsWith('/confirm'));
    expect(req.request.url).toBe(`${BASE}/estimated_treatment_time/confirm`);
    expect(req.request.body).toEqual({ versionNo: 5 });
    req.flush(field('estimated_treatment_time', 'Tiempo estimado de tratamiento', {
      status: 'CONFIRMED', current: version({ id: 'v9', versionNo: 5, confirmation: { confirmedByName: 'Dr. Prueba', confirmedAt: '2026-12-15T17:00:00Z' } }),
    }));
    fixture.detectChanges();
    expect(card('estimated_treatment_time').textContent).toContain('Confirmado por Dr. Prueba');
    expect(card('orthodontic_diagnosis').textContent).toContain('Sin confirmar');
    expect(el.querySelector('[data-testid="orth-summary"]')!.textContent).toContain('1 de 2 datos confirmados');
  });

  it('sin canConfirm no ofrece «Confirmar»', () => {
    const { card } = setup(view({ canConfirm: false, fields: [field('orthodontic_diagnosis', 'Diagnóstico ortodóncico', { status: 'ENTERED', current: version() })] }));
    expect(card('orthodontic_diagnosis').textContent).not.toContain('Confirmar');
  });

  it('solo lectura sin canWrite: sin Registrar/Editar/Confirmar/Usar sugerencia, pero con Historial', () => {
    const v = view({ fields: [field('orthodontic_diagnosis', 'Diagnóstico ortodóncico', { status: 'ENTERED', current: version(), suggestions: [{ source: 'EXAM', originLabel: 'Examen', valueText: 'X', teeth: null, refId: null }] })] });
    const { el, card } = setup(v, false);
    const t = card('orthodontic_diagnosis').textContent!;
    expect(t).not.toContain('Editar');
    expect(t).not.toContain('Confirmar');
    expect(t).not.toContain('Usar sugerencia');
    expect(t).toContain('Historial');
    expect(el.textContent).toContain('Solo lectura');
  });

  it('solo lectura cuando la API dice canWrite=false aunque el host permita escribir', () => {
    const { card } = setup(view({ canWrite: false }));
    expect(card('molar_class').textContent).not.toContain('Registrar');
  });

  it('historial: carga las versiones con quién, cuándo y acción', () => {
    const v = view({ fields: [field('orthodontic_diagnosis', 'Diagnóstico ortodóncico', { status: 'ENTERED', current: version({ versionNo: 2 }) })] });
    const { fixture, el, card, button } = setup(v);
    button(card('orthodontic_diagnosis'), 'Historial').click();
    fixture.detectChanges();
    http.expectOne(`${BASE}/orthodontic_diagnosis/history`).flush([
      version({ id: 'v2', versionNo: 2, action: 'SUGGESTION_EDITED' }),
      version({ id: 'v1', versionNo: 1, confirmation: { confirmedByName: 'Dr. Prueba', confirmedAt: '2026-12-14T10:00:00Z' } }),
    ]);
    fixture.detectChanges();
    const h = el.querySelector('[data-testid="orth-history"]')!;
    expect(h.querySelectorAll('li').length).toBe(2);
    expect(h.textContent).toContain('Versión 2');
    expect(h.textContent).toContain('Sugerencia editada');
    expect(h.textContent).toContain('Confirmado por Dr. Prueba');
    expect(h.textContent).toContain('Sin confirmar');
  });

  it('diagnósticos vigentes aparecen solo como referencia y no prellenan el campo', () => {
    const v = view({ fields: [field('orthodontic_diagnosis', 'Diagnóstico ortodóncico', { references: ['Maloclusión sintética'] })] });
    const { fixture, el, card, button } = setup(v);
    expect(card('orthodontic_diagnosis').textContent).toContain('solo referencia');
    expect(card('orthodontic_diagnosis').textContent).toContain('Maloclusión sintética');
    button(card('orthodontic_diagnosis'), 'Registrar').click();
    fixture.detectChanges();
    expect(el.querySelector<HTMLTextAreaElement>('#orth-value')!.value).toBe('');
  });

  describe('«No aplica» con dos justificaciones', () => {
    function openNa() {
      const s = setup();
      s.button(s.card('skeletal_class'), 'Registrar').click();
      s.fixture.detectChanges();
      (s.el.querySelector<HTMLInputElement>('input[value="NOT_APPLICABLE"]')!).click();
      s.fixture.detectChanges();
      return s;
    }
    const save = (el: HTMLElement) => [...el.querySelectorAll<HTMLButtonElement>('sn-sheet button')].find((b) => b.textContent?.includes('Guardar sin confirmar'))!;

    it('exige ambos textos, muestra contador y avisos; envía las dos justificaciones sin modificarlas', () => {
      const { fixture, el, type } = openNa();
      expect(el.textContent).toContain('Justificación clínica completa (queda en la historia clínica)');
      expect(el.textContent).toContain('Explicación breve (se imprime en el consentimiento)');
      expect(el.textContent).toContain('no resume ni modifica');
      expect(save(el).disabled).toBe(true);
      type('#orth-just', 'Justificación larga sintética  ');
      expect(save(el).disabled).toBe(true);
      type('#orth-printed', 'Breve');
      expect(el.querySelector('[data-testid="orth-counter"]')!.textContent).toContain('5 / 40');
      expect(save(el).disabled).toBe(false);
      save(el).click();
      const req = http.expectOne((r) => r.method === 'PUT' && r.url === `${BASE}/skeletal_class`);
      expect(req.request.body).toMatchObject({
        valueKind: 'NOT_APPLICABLE', justification: 'Justificación larga sintética  ', printedJustification: 'Breve', valueText: null, action: 'TYPED',
      });
      req.flush(field('skeletal_class', 'Clase esqueletal', { status: 'ENTERED', current: version({ valueKind: 'NOT_APPLICABLE', valueText: null, justification: 'Justificación larga sintética  ', printedJustification: 'Breve' }) }));
      fixture.detectChanges();
      expect(el.querySelector('sn-sheet')).toBeNull();
    });

    it('bloquea sin cortar cuando la explicación breve supera el máximo', () => {
      const { el, type } = openNa();
      type('#orth-just', 'Justificación');
      type('#orth-printed', 'x'.repeat(41));
      expect(save(el).disabled).toBe(true);
      expect(el.querySelector('[data-testid="orth-errors"]')!.textContent).toContain('supera el máximo de 40');
      expect(el.querySelector<HTMLTextAreaElement>('#orth-printed')!.value.length).toBe(41);
    });

    it('muestra el rechazo del servidor «La explicación breve no cabe…»', () => {
      const { fixture, el, type } = openNa();
      type('#orth-just', 'Justificación');
      type('#orth-printed', 'Texto');
      save(el).click();
      http.expectOne((r) => r.method === 'PUT').flush(
        { detail: 'La explicación breve no cabe en el formato; redáctala de nuevo más corta.' },
        { status: 422, statusText: 'Unprocessable' },
      );
      fixture.detectChanges();
      expect(el.querySelector('sn-sheet [role="alert"]')!.textContent).toContain('La explicación breve no cabe en el formato');
      expect(el.querySelector('sn-sheet')).not.toBeNull();
    });

    it('los datos que no admiten «No aplica» no lo ofrecen', () => {
      const s = setup();
      s.button(s.card('orthodontic_diagnosis'), 'Registrar').click();
      s.fixture.detectChanges();
      expect(s.el.querySelector('input[value="NOT_APPLICABLE"]')).toBeNull();
    });
  });

  it('classOptions null: clasificación en texto libre; con lista: selector sin inventar opciones', () => {
    const a = setup();
    a.button(a.card('molar_class'), 'Registrar').click();
    a.fixture.detectChanges();
    expect(a.el.querySelector('#orth-value')).not.toBeNull();
    expect(a.el.querySelector('#orth-class')).toBeNull();
    expect(a.el.textContent).toContain('aún no definió una lista');
    http.verify();
    TestBed.resetTestingModule();

    const cfg = { ...view().config, classOptions: ['Opción A', 'Opción B'] };
    const b = setup(view({ config: cfg }));
    b.button(b.card('molar_class'), 'Registrar').click();
    b.fixture.detectChanges();
    const opts = [...b.el.querySelectorAll('#orth-class option')].map((o) => o.textContent);
    expect(opts).toEqual(['Elige una clasificación', 'Opción A', 'Opción B']);
    b.type('#orth-class', 'Opción B');
    [...b.el.querySelectorAll<HTMLButtonElement>('sn-sheet button')].find((x) => x.textContent?.includes('Guardar sin confirmar'))!.click();
    const req = http.expectOne((r) => r.method === 'PUT');
    expect(req.request.body).toMatchObject({ valueKind: 'VALUE', valueText: 'Opción B' });
    req.flush(field('molar_class', 'Clase molar', { status: 'ENTERED', current: version({ valueText: 'Opción B' }) }));
  });

  it('dientes: valida FDI; scopeOptions vacío no ofrece alcance generalizado y lo explica; con lista sí', () => {
    const a = setup();
    a.button(a.card('involved_teeth'), 'Registrar').click();
    a.fixture.detectChanges();
    expect(a.el.querySelector('input[value="SCOPE_GENERALIZED"]')).toBeNull();
    expect(a.el.querySelector('[data-testid="orth-no-scope"]')!.textContent).toContain('La clínica aún no definió alcances generalizados');
    const save = () => [...a.el.querySelectorAll<HTMLButtonElement>('sn-sheet button')].find((x) => x.textContent?.includes('Guardar sin confirmar'))!;
    a.type('#orth-teeth', '16, 99');
    expect(save().disabled).toBe(true);
    expect(a.el.querySelector('[data-testid="orth-errors"]')!.textContent).toContain('no son válidas');
    a.type('#orth-teeth', '16, 26');
    expect(save().disabled).toBe(false);
    save().click();
    const req = http.expectOne((r) => r.method === 'PUT');
    expect(req.request.body).toMatchObject({ valueKind: 'VALUE', teeth: [16, 26], valueText: null });
    req.flush(field('involved_teeth', 'Dientes comprometidos', { status: 'ENTERED', current: version({ teeth: [16, 26], valueText: null }) }));
    http.verify();
    TestBed.resetTestingModule();

    const cfg = { ...view().config, scopeOptions: ['Alcance A'] };
    const b = setup(view({ config: cfg }));
    b.button(b.card('involved_teeth'), 'Registrar').click();
    b.fixture.detectChanges();
    b.el.querySelector<HTMLInputElement>('input[value="SCOPE_GENERALIZED"]')!.click();
    b.fixture.detectChanges();
    expect([...b.el.querySelectorAll('#orth-scope option')].map((o) => o.textContent)).toEqual(['Elige un alcance', 'Alcance A']);
  });

  it('409 al guardar muestra el aviso de que el registro cambió, con opción de recargar', () => {
    const { fixture, el, card, button, type } = setup();
    button(card('estimated_treatment_time'), 'Registrar').click();
    fixture.detectChanges();
    type('#orth-value', '12 meses sintéticos');
    [...el.querySelectorAll<HTMLButtonElement>('sn-sheet button')].find((b) => b.textContent?.includes('Guardar sin confirmar'))!.click();
    http.expectOne((r) => r.method === 'PUT').flush({}, { status: 409, statusText: 'Conflict' });
    fixture.detectChanges();
    const alert = el.querySelector('sn-sheet [role="alert"]')!;
    expect(alert.textContent).toContain('El registro cambió');
    button(alert as HTMLElement, 'Recargar datos').click();
    http.expectOne(BASE).flush(view());
  });

  it('409 al confirmar muestra el mensaje en la tarjeta', () => {
    const { fixture, card, button } = setup(view({ fields: [field('orthodontic_diagnosis', 'Diagnóstico ortodóncico', { status: 'ENTERED', current: version() })] }));
    button(card('orthodontic_diagnosis'), 'Confirmar').click();
    http.expectOne((r) => r.method === 'POST').flush({ detail: 'El registro cambió; recarga.' }, { status: 409, statusText: 'Conflict' });
    fixture.detectChanges();
    expect(card('orthodontic_diagnosis').querySelector('[role="alert"]')!.textContent).toContain('El registro cambió');
  });

  it('estados de carga y error con texto y reintento', () => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
    const fixture = TestBed.createComponent(OrthodonticsSectionComponent);
    fixture.componentRef.setInput('patientId', 'p1');
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    expect(el.textContent).toContain('Cargando datos de ortodoncia');
    http.expectOne(BASE).flush({}, { status: 500, statusText: 'Error' });
    fixture.detectChanges();
    expect(el.querySelector('[role="alert"]')!.textContent).toContain('No se pudieron cargar los datos de ortodoncia');
    el.querySelector<HTMLButtonElement>('[role="alert"] button')!.click();
    http.expectOne(BASE).flush(view());
  });
});
