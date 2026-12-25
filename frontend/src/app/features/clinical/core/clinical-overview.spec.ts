import { TestRequest } from '@angular/common/http/testing';
import { FullApp } from '../../../core/navigation/testing';
import { AUTHOR, OPEN_ENCOUNTER, PATIENT, encounterDetail, summary } from './clinical-fixtures';

/** R5.3: resumen y línea de tiempo. Rutas e historial reales; todos los registros son ficticios. */
const DENTIST = ['patient:read', 'clinical:read', 'clinical:write', 'clinical:close'];
const RECORD = '/pacientes/p1/historia';
const BASE = '/api/patients/p1/clinical-record';
const TIMELINE = `${BASE}/timeline`;

const closed = (id: string, startedAt: string, reason: string) => ({ ...OPEN_ENCOUNTER, id, status: 'CLOSED' as const, startedAt, reason });
const VISITS = [
  closed('e4', '2026-12-10T15:00:00Z', 'Control ficticio'), closed('e3', '2026-11-10T15:00:00Z', 'Valoración ficticia'),
  closed('e2', '2026-10-10T15:00:00Z', 'Limpieza ficticia'),
];
const entry = (type: string, at: string, title: string, over = {}) => ({ type, at, author: AUTHOR, title, refType: null, refId: null, encounterId: null, ...over });
const ENTRIES = [
  entry('ADDENDUM', '2026-12-03T15:00:00Z', 'Adenda a evolución', { encounterId: 'e1' }),
  entry('ENCOUNTER', '2026-12-02T15:00:00Z', 'Evolución cerrada', { refId: 'e1' }),
  entry('PLAN_EVENT', '2026-12-02T14:40:00Z', 'Ítem de plan en curso', { refId: 'ev1' }),
  entry('PLAN', '2026-12-02T14:30:00Z', 'Plan creado', { refId: 'pl1' }),
  entry('FINDING', '2026-12-02T14:20:00Z', 'Hallazgo: Caries pieza 16 (O)'),
  entry('DIAGNOSIS', '2026-12-02T14:15:00Z', 'Diagnóstico registrado'),
  entry('ADDENDUM', '2026-10-24T15:00:00Z', 'Adenda a anamnesis'),
  entry('ALLERGY', '2026-10-24T14:00:00Z', 'Alergia registrada'),
  entry('MEDICATION', '2026-10-24T13:00:00Z', 'Medicamento registrado'),
  entry('ANAMNESIS', '2026-10-24T12:00:00Z', 'Anamnesis v1'),
];
const pageOf = (items: object[], over = {}) => ({ items, page: 0, size: 20, totalElements: items.length, totalPages: 1, ...over });

describe('Historia clínica: resumen y línea de tiempo', () => {
  let app: FullApp;

  async function open(url = RECORD, over: Record<string, unknown> = {}, permissions = DENTIST): Promise<void> {
    app = new FullApp({
      '/api/patients/p1': PATIENT, '/api/patients/p2': { ...PATIENT, id: 'p2', firstName: 'Carlos' },
      [BASE]: summary({ lastEncounterAt: VISITS[0].startedAt, counts: { encounters: 5, activeDiagnoses: 2, openTreatmentItems: 3 } }),
      '/api/patients/p2/clinical-record': summary({ recordId: 'r2' }),
      [`${BASE}/encounters`]: pageOf(VISITS, { totalElements: 5, totalPages: 2 }),
      [`${BASE}/encounters/e1`]: encounterDetail(), [`${BASE}/encounters/e4`]: encounterDetail({ id: 'e4', status: 'CLOSED', reason: 'Control ficticio' }),
      [TIMELINE]: pageOf(ENTRIES),
      '/api/patients/p2/clinical-record/timeline': pageOf([entry('ANAMNESIS', '2026-09-01T12:00:00Z', 'Anamnesis de Carlos')]),
      ...over,
    });
    await app.open(permissions, '/sin-acceso', url);
  }
  const text = (e: Element | null) => (e?.textContent ?? '').replace(/\s+/g, ' ').trim();
  const visits = () => Array.from(app.el.querySelectorAll('[data-testid=last-encounters] li'));
  const items = () => Array.from(app.el.querySelectorAll('.tl__item'));
  const find = (title: string) => items().find((i) => text(i.querySelector('.tl__title')) === title)!;
  const panel = () => app.el.querySelector('[role=tabpanel]')?.id;
  const check = (label: string) => {
    const box = Array.from(app.el.querySelectorAll('.filters label')).find((l) => text(l) === label)!;
    box.querySelector('input')!.click();
  };

  beforeAll(() => Promise.all([import('../../shell/layout/shell.component'), import('./clinical-record.page')]), 60_000);
  beforeEach(() => vi.stubGlobal('scrollTo', () => undefined));
  afterEach(() => {
    vi.restoreAllMocks();
    vi.unstubAllGlobals();
  });

  describe('Resumen', () => {
    it('muestra las últimas atenciones, de la más reciente a la más antigua, y abre la elegida', async () => {
      await open();
      expect(visits().map((v) => text(v.querySelector('.visit__reason')))).toEqual(['Control ficticio', 'Valoración ficticia', 'Limpieza ficticia']);
      expect(text(visits()[0])).toContain('Cerrada');
      visits()[0].querySelector('button')!.click();
      await app.settle();
      expect(app.router.url).toBe(`${RECORD}?seccion=atenciones&atencion=e4`);
      expect(text(app.el.querySelector('#enc-title'))).toBe('Atención cerrada');
    });

    it('la atención en curso va primero, una sola vez, y se continúa directamente', async () => {
      await open(RECORD, {
        [BASE]: summary({ openEncounter: OPEN_ENCOUNTER, counts: { encounters: 5, activeDiagnoses: 0, openTreatmentItems: 0 } }),
        [`${BASE}/encounters`]: pageOf([OPEN_ENCOUNTER, ...VISITS.slice(0, 2)]),
      });
      expect(visits().length).toBe(3);
      expect(text(visits()[0])).toContain('En curso');
      await app.press('Continuar atención');
      expect(app.router.url).toBe(`${RECORD}?seccion=atenciones&atencion=e1`);
      expect(app.field('#enc-find')).not.toBeNull();
    });

    it('quien no puede escribir ve la atención en curso, pero no se le ofrece continuarla', async () => {
      await open(RECORD, { [BASE]: summary({ openEncounter: OPEN_ENCOUNTER, counts: { encounters: 1, activeDiagnoses: 0, openTreatmentItems: 0 } }), [`${BASE}/encounters`]: pageOf([OPEN_ENCOUNTER]) }, ['patient:read', 'clinical:read']);
      expect(text(visits()[0].querySelector('button'))).toBe('Ver atención');
    });

    it('los totales llevan a su sección', async () => {
      for (const [label, section] of [['Diagnósticos activos', 'diagnosticos'], ['Ítems de tratamiento abiertos', 'plan'], ['Anamnesis', 'anamnesis'], ['Ver las 5 atenciones', 'atenciones']]) {
        await open();
        const target = Array.from(app.el.querySelectorAll<HTMLButtonElement>('[role=tabpanel] button')).find((b) => text(b) === label)!;
        target.click();
        await app.settle();
        expect(app.router.url).toBe(`${RECORD}?seccion=${section}`);
        expect(document.activeElement?.id).toBe(`panel-${section}`);
        await (await import('@angular/core/testing')).TestBed.resetTestingModule();
      }
    });

    it('sin atenciones lo dice y no consulta la lista', async () => {
      await open(RECORD, { [BASE]: summary(), [`${BASE}/encounters`]: () => { throw new Error('no debe consultarse'); } });
      expect(text(app.el.querySelector('[role=tabpanel]'))).toContain('Aún no hay atenciones');
      expect(visits()).toEqual([]);
    });

    it('si fallan las atenciones, lo demás sigue y se puede reintentar', async () => {
      let fails = true;
      await open(RECORD, {
        [`${BASE}/encounters`]: (r: TestRequest) => (fails ? r.flush({}, { status: 500, statusText: 'x' }) : r.flush(pageOf(VISITS))),
      });
      expect(text(app.el.querySelector('[role=tabpanel] [role=alert]'))).toContain('No se pudieron cargar las últimas atenciones');
      expect(app.el.querySelector('[data-testid=record-number]')).not.toBeNull();
      fails = false;
      await app.press('Reintentar');
      expect(visits().length).toBe(3);
    });
  });

  describe('Línea de tiempo', () => {
    const LINE = `${RECORD}?seccion=linea`;

    it('conserva el orden del más reciente al más antiguo, agrupa por día y dice cuántos hay', async () => {
      await open(LINE);
      expect(items().map((i) => text(i.querySelector('.tl__title')))).toEqual(ENTRIES.map((e) => e.title));
      expect(Array.from(app.el.querySelectorAll('.tl__day')).map(text)).toEqual(['03/12/2026', '02/12/2026', '24/10/2026']);
      expect(text(app.el.querySelector('[data-testid=timeline-count]'))).toBe('10 registros, del más reciente al más antiguo');
    });

    it('cada registro dice su tipo, su hora y su autor', async () => {
      await open(LINE);
      expect(text(find('Diagnóstico registrado'))).toMatch(/Diagnósticos.*9:15.*Usuario de Prueba/);
      expect(new Set(items().map((i) => text(i.querySelector('.tl__type')))).size).toBe(9);
    });

    it.each([
      ['Evolución cerrada', 'Ver atención', 'seccion=atenciones&atencion=e1'], ['Adenda a evolución', 'Ver atención', 'seccion=atenciones&atencion=e1'],
      ['Diagnóstico registrado', 'Ir a Diagnósticos', 'seccion=diagnosticos'], ['Hallazgo: Caries pieza 16 (O)', 'Ir a Odontograma', 'seccion=odontograma'],
      ['Plan creado', 'Ir a Plan', 'seccion=plan'], ['Ítem de plan en curso', 'Ir a Plan', 'seccion=plan'],
      ['Alergia registrada', 'Ir a Anamnesis', 'seccion=anamnesis'], ['Medicamento registrado', 'Ir a Anamnesis', 'seccion=anamnesis'],
      ['Anamnesis v1', 'Ir a Anamnesis', 'seccion=anamnesis'],
    ])('«%s» abre su destino y Atrás vuelve a la línea', async (title, label, query) => {
      await open(LINE);
      const go = find(title).querySelector('button')!;
      expect(text(go)).toBe(label);
      expect(go.getAttribute('aria-label')).toContain(title);
      go.click();
      await app.settle();
      expect(app.router.url).toBe(`${RECORD}?${query}`);
      await app.back();
      expect(panel()).toBe('panel-linea');
    });

    it('lo que no se puede abrir no ofrece ningún enlace', async () => {
      await open(LINE);
      expect(find('Adenda a anamnesis').querySelector('a, button')).toBeNull();
    });

    it('sin filtros no envía ninguno; con filtros los nombra y permite quitarlos', async () => {
      const asked: (string | null)[] = [];
      await open(LINE, {
        [TIMELINE]: (r: TestRequest) => {
          const types = r.request.params.get('types');
          asked.push(types);
          r.flush(pageOf(ENTRIES.filter((e) => !types || types.split(',').includes(e.type))));
        },
      });
      expect(asked).toEqual([null]);
      expect(app.el.textContent).not.toContain('Quitar filtros');
      check('Adendas');
      await app.settle();
      expect(asked.at(-1)).toBe('ADDENDUM');
      expect(items().length).toBe(2);
      expect(text(app.el.querySelector('[data-testid=timeline-count]'))).toBe('2 registros de: Adendas');
      expect(text(app.el.querySelector('.filters summary'))).toBe('Filtrar por tipo (1)');
      await app.press('Quitar filtros');
      expect(asked.at(-1)).toBeNull();
      expect(items().length).toBe(ENTRIES.length);
    });

    it('una respuesta tardía con menos registros no reemplaza a la vigente', async () => {
      const held: TestRequest[] = [];
      let hold = false;
      await open(LINE, { [TIMELINE]: (r: TestRequest) => (hold ? void held.push(r) : r.flush(pageOf(ENTRIES))) });
      hold = true;
      check('Adendas');
      await app.settle();
      check('Adendas');
      await app.settle();
      const [filtered, all] = held;
      expect(filtered.request.params.get('types')).toBe('ADDENDUM');
      expect(all.request.params.has('types')).toBe(false);
      all.flush(pageOf(ENTRIES));
      await app.settle();
      expect(filtered.cancelled).toBe(true);
      expect(items().length).toBe(ENTRIES.length);
      expect(text(app.el.querySelector('[data-testid=timeline-count]'))).toContain('10 registros');
    });

    it('cambiar de paciente mientras carga muestra solo la línea del nuevo', async () => {
      const held: TestRequest[] = [];
      await open(LINE, { [TIMELINE]: (r: TestRequest) => void held.push(r) });
      await app.router.navigateByUrl('/pacientes/p2/historia?seccion=linea');
      await app.settle();
      expect(held.every((r) => r.cancelled)).toBe(true);
      expect(items().map((i) => text(i.querySelector('.tl__title')))).toEqual(['Anamnesis de Carlos']);
    });

    it('vacía sin filtros no culpa a los filtros', async () => {
      await open(LINE, { [TIMELINE]: pageOf([]) });
      expect(text(app.el.querySelector('[role=tabpanel]'))).toContain('Aún no hay movimientos en esta historia');
    });
  });
});
