import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, TestRequest, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { OdontogramSectionComponent } from './odontogram-section.component';
import { OdontogramResponse, SURFACES, Surface, surfaceLabel } from './odontogram.models';
import { fakeConditions, fakeFinding, fakeOdontogram } from './testing';

const base = (patient: string) => `/api/patients/${patient}/clinical-record/odontogram`;
const BASE = base('p1');

/** R5.4-A: lo que se ve, lo que se escribe y lo que se envía pertenecen a la misma pieza, superficie y paciente. */
describe('Integridad del odontograma (R5.4-A)', () => {
  let http: HttpTestingController;

  /** Una respuesta tardía: si la consulta ya se canceló, el navegador la descarta. */
  const late = (req: TestRequest, body: unknown, status = 200) => {
    if (!req.cancelled) {
      req.flush(body as object, status === 200 ? {} : { status, statusText: 'x' });
    }
  };

  function setup(wide = true) {
    vi.stubGlobal('matchMedia', () => ({ matches: wide, addEventListener: () => undefined, removeEventListener: () => undefined }));
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
    const fixture = TestBed.createComponent(OdontogramSectionComponent);
    fixture.componentRef.setInput('patientId', 'p1');
    fixture.componentRef.setInput('openEncounterId', 'e1');
    fixture.componentRef.setInput('canWrite', true);
    let changes = 0;
    fixture.componentInstance.changed.subscribe(() => changes++);
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    const q = <T extends Element = HTMLElement>(s: string) => el.querySelector<T>(s)!;
    const detect = () => fixture.detectChanges();
    const catalog = () => http.expectOne('/api/clinical/tooth-conditions').flush(fakeConditions());
    const chart = (patient = 'p1') => http.expectOne((r) => r.url === base(patient));
    const historyReq = (code: number, patient = 'p1') => http.expectOne(`${base(patient)}/teeth/${code}/history`);
    const ready = (odo: OdontogramResponse = fakeOdontogram()) => {
      catalog();
      chart().flush(odo);
      detect();
    };
    const click = (target: Element) => {
      target.dispatchEvent(new MouseEvent('click', { bubbles: true }));
      detect();
    };
    const tapWhole = (code: number) => click(q(`[data-tooth="${code}"] .tooth__hit`));
    const tapSurface = (code: number, s: Surface) =>
      click([...el.querySelectorAll(`[data-tooth="${code}"] .surf`)].find((x) => x.getAttribute('aria-label')!.includes(`(${s})`))!);
    const change = (selector: string, value: string) => {
      const f = q<HTMLSelectElement>(selector);
      f.value = value;
      f.dispatchEvent(new Event('input'));
      f.dispatchEvent(new Event('change'));
      detect();
    };
    const submit = () => {
      q('form').dispatchEvent(new Event('submit'));
      detect();
    };
    const shown = () => ({
      surface: q<HTMLSelectElement>('#odo-surface').selectedOptions[0]?.textContent?.trim(),
      condition: q<HTMLSelectElement>('#odo-cond').value,
      notes: q<HTMLTextAreaElement>('#odo-notes').value,
    });
    const dentition = (label: string) =>
      click([...el.querySelectorAll('.osec__switch button')].find((b) => b.textContent!.includes(label))!);
    const finding = () => http.expectOne((r) => r.method === 'POST' && r.url.endsWith('/findings'));
    return { fixture, el, q, detect, catalog, chart, historyReq, ready, click, tapWhole, tapSurface, change, submit, shown, dentition, finding, changes: () => changes };
  }

  afterEach(() => {
    try {
      http.verify();
    } finally {
      TestBed.resetTestingModule();
      vi.unstubAllGlobals();
    }
  });

  describe('I-01: superficie mostrada y superficie enviada', () => {
    for (const s of SURFACES) {
      it(`al abrir la pieza tocando ${s}, el campo la nombra y es la que se envía`, () => {
        const t = setup();
        t.ready();
        t.tapSurface(16, s);
        t.historyReq(16).flush([]);
        t.detect();
        expect(t.shown().surface).toBe(surfaceLabel(s));
        expect(t.q('.tp__sel').textContent).toContain(surfaceLabel(s));
        t.change('#odo-cond', 'CARIES');
        t.submit();
        const post = t.finding();
        expect(post.request.url).toBe(`${BASE}/findings`);
        expect(post.request.body).toEqual({ encounterId: 'e1', toothCode: 16, surface: s, conditionCode: 'CARIES' });
      });
    }

    it('también en la hoja de móvil, donde el panel se crea de nuevo en cada apertura', () => {
      const t = setup(false);
      t.ready();
      t.tapSurface(16, 'O');
      t.historyReq(16).flush([]);
      t.detect();
      expect(t.shown().surface).toBe(surfaceLabel('O'));
    });

    it('pieza completa se muestra como tal y se envía sin superficie', () => {
      const t = setup();
      t.ready();
      t.tapSurface(16, 'O');
      t.historyReq(16).flush([]);
      t.tapWhole(16);
      expect(t.shown().surface).toBe('Pieza completa');
      t.change('#odo-cond', 'AUSENTE');
      t.submit();
      expect(t.finding().request.body).toEqual({ encounterId: 'e1', toothCode: 16, conditionCode: 'AUSENTE' });
    });

    it('cambiar la superficie antes de guardar, desde el campo o la figura, cambia ambos y lo enviado', () => {
      const t = setup();
      t.ready();
      t.tapSurface(16, 'O');
      t.historyReq(16).flush([]);
      t.change('#odo-surface', 'M');
      expect(t.shown().surface).toBe(surfaceLabel('M'));
      expect(t.q('sn-tooth-detail [aria-pressed="true"]').getAttribute('aria-label')).toContain('(M)');
      t.click([...t.el.querySelectorAll('sn-tooth-detail polygon')].find((p) => p.getAttribute('aria-label')!.includes('(V)'))!);
      expect(t.shown().surface).toBe(surfaceLabel('V'));
      t.change('#odo-cond', 'CARIES');
      t.submit();
      expect(t.finding().request.body.surface).toBe('V');
    });

    it('sobre una superficie que ya tiene un hallazgo, el registro nuevo conserva la superficie y no copia el anterior', () => {
      const t = setup();
      t.ready(fakeOdontogram('ADULT', { 16: { surfaces: { O: fakeFinding({ notes: 'Nota anterior' }) } } }));
      t.tapSurface(16, 'O');
      t.historyReq(16).flush([fakeFinding({ notes: 'Nota anterior' })]);
      t.detect();
      expect(t.shown()).toEqual({ surface: surfaceLabel('O'), condition: '', notes: '' });
      t.change('#odo-cond', 'SANO');
      t.submit();
      expect(t.finding().request.body).toEqual({ encounterId: 'e1', toothCode: 16, surface: 'O', conditionCode: 'SANO' });
    });
  });

  describe('I-02: cada pieza conserva su propio formulario', () => {
    function draftOn16() {
      const t = setup();
      t.ready();
      t.tapSurface(16, 'O');
      t.historyReq(16).flush([]);
      t.change('#odo-cond', 'CARIES');
      t.change('#odo-notes', 'Nota de la 16');
      return t;
    }

    it('B no hereda de A, se envía con su identidad y A recupera solo lo suyo', () => {
      const t = draftOn16();
      t.tapSurface(26, 'O');
      t.historyReq(26).flush([]);
      t.detect();
      expect(t.shown()).toEqual({ surface: surfaceLabel('O'), condition: '', notes: '' });
      t.change('#odo-cond', 'SANO');
      t.change('#odo-notes', 'Nota de la 26');
      t.submit();
      const post = t.finding();
      expect(post.request.body).toEqual({ encounterId: 'e1', toothCode: 26, surface: 'O', conditionCode: 'SANO', notes: 'Nota de la 26' });
      post.flush(fakeFinding({ toothCode: 26 }));
      t.chart().flush(fakeOdontogram());
      t.historyReq(26).flush([]);
      t.detect();
      t.tapSurface(16, 'O');
      t.historyReq(16).flush([]);
      t.detect();
      expect(t.shown()).toEqual({ surface: surfaceLabel('O'), condition: 'CARIES', notes: 'Nota de la 16' });
      expect(t.q('form').textContent).not.toContain('Hallazgo registrado');
    });

    it('con cambios rápidos, una respuesta tardía del historial de A no aparece en B, ni con datos ni con error', () => {
      const t = setup();
      t.ready();
      t.tapWhole(16);
      const a = t.historyReq(16);
      t.tapWhole(26);
      const b = t.historyReq(26);
      b.flush([fakeFinding({ toothCode: 26, notes: 'Historial de la 26' })]);
      late(a, null, 500);
      t.detect();
      expect(t.q('.tp__hist').textContent).toContain('Historial de la 26');
      t.tapWhole(16);
      const a1 = t.historyReq(16);
      t.tapWhole(26);
      const b1 = t.historyReq(26);
      late(a1, [fakeFinding({ notes: 'Historial de la 16' })]);
      t.detect();
      expect(t.el.textContent).not.toContain('Historial de la 16');
      expect(t.el.textContent).toContain('Cargando historial');
      b1.flush([]);
    });

    it('un guardado de A que termina bien estando en B no toca el formulario de B', () => {
      const t = draftOn16();
      t.submit();
      const post = t.finding();
      expect(post.request.body.toothCode).toBe(16);
      t.tapSurface(26, 'M');
      t.historyReq(26).flush([]);
      t.change('#odo-cond', 'SANO');
      t.change('#odo-notes', 'Nota de la 26');
      post.flush(fakeFinding());
      t.chart().flush(fakeOdontogram('ADULT', { 16: { surfaces: { O: fakeFinding() } } }));
      t.detect();
      expect(t.q('.tp__title').textContent).toContain('26');
      expect(t.shown()).toEqual({ surface: surfaceLabel('M'), condition: 'SANO', notes: 'Nota de la 26' });
      expect(t.q('.tp').textContent).not.toContain('Hallazgo registrado');
      expect(t.changes()).toBe(1);
      t.tapSurface(16, 'O');
      t.historyReq(16).flush([]);
      t.detect();
      expect(t.shown()).toEqual({ surface: surfaceLabel('O'), condition: '', notes: '' });
    });

    it('un guardado de A que falla estando en B avisa nombrando A, sin error en B, y A conserva el texto sin reenviar', () => {
      const t = draftOn16();
      t.submit();
      const post = t.finding();
      t.tapSurface(26, 'O');
      t.historyReq(26).flush([]);
      post.flush(null, { status: 500, statusText: 'x' });
      t.detect();
      expect(t.q('.tp [role="alert"]')).toBeNull();
      expect(t.q('[role="alert"]').textContent).toContain(`pieza 16, ${surfaceLabel('O')}`);
      t.tapSurface(16, 'O');
      t.historyReq(16).flush([]);
      t.detect();
      expect(t.shown()).toEqual({ surface: surfaceLabel('O'), condition: 'CARIES', notes: 'Nota de la 16' });
      expect(t.q('.tp [role="alert"]').textContent).toContain('Ocurrió un error');
      http.expectNone(`${BASE}/findings`);
    });

    it('si cambia la superficie mientras se guarda y falla, el error nombra la superficie enviada', () => {
      const t = draftOn16();
      t.submit();
      const post = t.finding();
      t.change('#odo-surface', 'M');
      post.flush(null, { status: 500, statusText: 'x' });
      t.detect();
      expect(t.shown()).toEqual({ surface: surfaceLabel('M'), condition: 'CARIES', notes: 'Nota de la 16' });
      expect(t.q('.tp [role="alert"]').textContent).toContain(`pieza 16, ${surfaceLabel('O')}`);
    });

    it('mientras A se guarda, B se puede registrar y A no se puede enviar dos veces', () => {
      const t = draftOn16();
      t.submit();
      const a = t.finding();
      t.submit();
      http.expectNone(`${BASE}/findings`);
      t.tapSurface(26, 'O');
      t.historyReq(26).flush([]);
      t.change('#odo-cond', 'CARIES');
      t.submit();
      const b = t.finding();
      expect([a.request.body.toothCode, b.request.body.toothCode]).toEqual([16, 26]);
    });

    it('otro paciente no recibe el borrador ni la respuesta del anterior', () => {
      const t = draftOn16();
      t.submit();
      const post = t.finding();
      t.fixture.componentRef.setInput('patientId', 'p2');
      t.detect();
      t.catalog();
      t.chart('p2').flush(fakeOdontogram());
      t.detect();
      post.flush(fakeFinding());
      t.detect();
      expect(t.changes()).toBe(0);
      t.tapSurface(16, 'O');
      t.historyReq(16, 'p2').flush([]);
      t.detect();
      expect(t.shown()).toEqual({ surface: surfaceLabel('O'), condition: '', notes: '' });
    });
  });

  describe('I-03: cargando, vacío, con hallazgos y error', () => {
    const withCaries = () => fakeOdontogram('ADULT', { 16: { surfaces: { O: fakeFinding() } } });
    const aria16 = (t: ReturnType<typeof setup>) => t.q('[data-tooth="16"]').getAttribute('aria-label');

    it('no afirma ausencia hasta la respuesta: primero carga, después el dato', () => {
      const t = setup();
      t.catalog();
      const req = t.chart();
      expect(t.el.textContent).toContain('Cargando odontograma');
      expect(t.el.innerHTML).not.toMatch(/sin hallazgos|sin registro/i);
      expect(t.q('[data-tooth]')).toBeNull();
      req.flush(withCaries());
      t.detect();
      expect(aria16(t)).toContain('Caries');
    });

    it('una respuesta válida sin registros sí muestra la ausencia', () => {
      const t = setup();
      t.ready();
      expect(aria16(t)).toBe('Pieza 16, sin registro');
    });

    it('un error no se presenta como ausencia y permite reintentar', () => {
      const t = setup();
      t.catalog();
      t.chart().flush(null, { status: 500, statusText: 'x' });
      t.detect();
      expect(t.el.innerHTML).not.toMatch(/sin hallazgos|sin registro/i);
      t.click(t.q('[role="alert"] button'));
      expect(t.el.textContent).toContain('Cargando odontograma');
      t.chart().flush(withCaries());
      t.detect();
      expect(aria16(t)).toContain('Caries');
    });

    it('la respuesta tardía de Temporal no reemplaza a Adulta', () => {
      const t = setup();
      t.ready(withCaries());
      t.dentition('Temporal');
      const temporary = t.chart();
      t.dentition('Adulta');
      t.chart().flush(withCaries());
      t.detect();
      late(temporary, fakeOdontogram('TEMPORARY'));
      t.detect();
      expect(aria16(t)).toContain('Caries');
    });

    it('el error tardío de una consulta anterior no tapa los datos vigentes', () => {
      const t = setup();
      t.ready(withCaries());
      t.dentition('Temporal');
      const temporary = t.chart();
      t.dentition('Adulta');
      t.chart().flush(withCaries());
      late(temporary, null, 500);
      t.detect();
      expect(aria16(t)).toContain('Caries');
    });

    it('una respuesta incompleta o de otra dentición es un error, no una boca sin hallazgos', () => {
      const t = setup();
      t.catalog();
      const partial = fakeOdontogram();
      t.chart().flush({ ...partial, teeth: partial.teeth.filter((x) => x.code !== 16) });
      t.detect();
      expect(t.q('[role="alert"]').textContent).toContain('No se pudo cargar el odontograma');
      t.click(t.q('[role="alert"] button'));
      t.chart().flush(fakeOdontogram('TEMPORARY'));
      t.detect();
      expect(t.q('[role="alert"]').textContent).toContain('No se pudo cargar el odontograma');
    });

    it('si la actualización posterior a un guardado falla, conserva lo confirmado y ofrece actualizar', () => {
      const t = setup();
      t.ready(withCaries());
      t.tapSurface(26, 'O');
      t.historyReq(26).flush([]);
      t.change('#odo-cond', 'CARIES');
      t.submit();
      t.finding().flush(fakeFinding({ toothCode: 26 }));
      t.chart().flush(null, { status: 500, statusText: 'x' });
      t.historyReq(26).flush([]);
      t.detect();
      expect(aria16(t)).toContain('Caries');
      const alert = [...t.el.querySelectorAll('[role="alert"]')].find((a) => a.textContent!.includes('desactualizado'))!;
      t.click(alert.querySelector('button')!);
      t.chart().flush(fakeOdontogram('ADULT', { 26: { surfaces: { O: fakeFinding({ toothCode: 26 }) } } }));
      t.detect();
      expect(t.el.textContent).not.toContain('desactualizado');
      expect(t.q('[data-tooth="26"]').getAttribute('aria-label')).toContain('Caries');
    });

    it('al cambiar de paciente durante la carga se ignora la respuesta del anterior', () => {
      const t = setup();
      t.catalog();
      const first = t.chart();
      t.fixture.componentRef.setInput('patientId', 'p2');
      t.detect();
      t.catalog();
      const second = t.chart('p2');
      late(first, withCaries());
      t.detect();
      expect(t.el.textContent).toContain('Cargando odontograma');
      expect(t.q('[data-tooth]')).toBeNull();
      second.flush(fakeOdontogram());
      t.detect();
      expect(aria16(t)).toBe('Pieza 16, sin registro');
    });

    it('al cambiar de paciente no arrastra el «Sin hallazgos» del anterior a una pieza sin registro (D-M06-02)', () => {
      const t = setup();
      t.ready(fakeOdontogram('ADULT', { 16: { surfaces: { O: fakeFinding({ conditionCode: 'SANO', conditionName: 'Sin hallazgos' }) } } }));
      t.tapWhole(16);
      t.historyReq(16).flush([]);
      t.detect();
      const panel = () => [...t.el.querySelectorAll('sn-tooth-detail polygon')].map((p) => p.getAttribute('aria-label'));
      expect(panel()).toContain('Superficie oclusal / incisal (O): Sin hallazgos');
      expect(panel()).toContain('Superficie mesial (M): sin registro');

      t.fixture.componentRef.setInput('patientId', 'p2');
      t.detect();
      t.catalog();
      t.chart('p2').flush(fakeOdontogram());
      t.detect();
      expect(aria16(t)).toBe('Pieza 16, sin registro');
      t.tapWhole(16);
      t.historyReq(16, 'p2').flush([]);
      t.detect();
      expect(panel().every((l) => l!.endsWith(': sin registro'))).toBe(true);

    });

    it('el historial de la pieza distingue carga, error y ausencia', () => {
      const t = setup();
      t.ready();
      t.tapWhole(16);
      const none = 'Esta pieza aún no tiene hallazgos registrados.';
      expect(t.el.textContent).not.toContain(none);
      t.historyReq(16).flush(null, { status: 500, statusText: 'x' });
      t.detect();
      expect(t.el.textContent).not.toContain(none);
      t.click(t.q('.tp [role="alert"] button'));
      t.historyReq(16).flush([]);
      t.detect();
      expect(t.el.textContent).toContain(none);
    });
  });
});
