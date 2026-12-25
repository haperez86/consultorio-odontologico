import { TestRequest } from '@angular/common/http/testing';
import { FullApp } from '../../../core/navigation/testing';
import { ClinicalSummary } from '../clinical-record.models';
import { PATIENT, summary } from './clinical-fixtures';

/** R5.3: banda de alertas compacta y secciones. Todos los registros son ficticios. */
const DENTIST = ['patient:read', 'clinical:read', 'clinical:write', 'document:read'];
const BASE = '/api/patients/p1/clinical-record';
const allergy = (id: string, substance: string, reaction: string | null, over = {}) => ({
  ...summary().alerts.allergies[0], id, substance, reaction, ...over,
});
const medication = (id: string, name: string) => ({ ...summary().alerts.medications[0], id, name });

describe('Historia clínica: alertas y secciones', () => {
  let app: FullApp;
  let current: unknown;

  async function open(body: ClinicalSummary, permissions = DENTIST): Promise<void> {
    current = body;
    app = new FullApp({
      '/api/patients/p1': PATIENT,
      [BASE]: (r: TestRequest) => (typeof current === 'function' ? current(r) : r.flush(current as object)),
      [`${BASE}/allergies`]: [], [`${BASE}/medications`]: [], [`${BASE}/anamnesis`]: { current: null, history: [] },
    });
    await app.open(permissions, '/pacientes/p1/historia');
  }
  const band = () => app.el.querySelector<HTMLElement>('section.alerts')!;
  const text = (e: Element | null) => (e?.textContent ?? '').replace(/\s+/g, ' ').trim();
  const allergies = () => Array.from(band().querySelectorAll('[data-alerts=allergies] li')).map(text);
  const alerts = (over: Partial<ClinicalSummary['alerts']>) => ({ allergies: [], medications: [], conditions: [], ...over });

  beforeAll(() => Promise.all([import('../../shell/layout/shell.component'), import('./clinical-record.page')]), 60_000);
  beforeEach(() => vi.stubGlobal('scrollTo', () => undefined));
  afterEach(() => {
    vi.restoreAllMocks();
    vi.unstubAllGlobals();
  });

  it('una alergia se muestra con su reacción', async () => {
    await open(summary({ alerts: alerts({ allergies: [allergy('a1', 'Penicilina', 'Urticaria')] }) }));
    expect(allergies()).toEqual(['Penicilina (Urticaria)']);
    expect(text(band())).toContain('Alergias (1)');
  });

  it('con varias, cada reacción queda junto a su alergia, y la que no la tiene no inventa nada', async () => {
    await open(summary({
      alerts: alerts({ allergies: [allergy('a1', 'Penicilina', 'Urticaria'), allergy('a2', 'Látex', null), allergy('a3', 'Ibuprofeno', 'Edema')] }),
    }));
    expect(allergies()).toEqual(['Penicilina (Urticaria)', 'Látex', 'Ibuprofeno (Edema)']);
    expect(text(band())).not.toMatch(/grave|severa|leve|moderada|evitar|contraindicad/i);
  });

  it('muestra todos los registros completos, sin recortarlos ni plegarlos', async () => {
    const long = 'Sustancia de ejemplo con un nombre muy largo que no debe recortarse nunca '.repeat(2).trim();
    const many = Array.from({ length: 12 }, (_, i) => allergy('a' + i, `${long} ${i}`, `Reacción de ejemplo ${i}`));
    await open(summary({
      alerts: alerts({ allergies: many, medications: Array.from({ length: 9 }, (_, i) => medication('m' + i, `Medicamento ${i}`)), conditions: ['Condición A', 'Condición B'] }),
    }));
    expect(allergies()).toEqual(many.map((a) => `${a.substance} (${a.reaction})`));
    expect(band().querySelectorAll('li').length).toBe(12 + 9 + 2);
    expect(band().querySelector('details, [hidden], [title]')).toBeNull();
    expect(text(band())).not.toMatch(/…|\+\d|ver más/i);
    for (const li of Array.from(band().querySelectorAll<HTMLElement>('li'))) {
      const css = getComputedStyle(li);
      expect([css.display === 'none', css.textOverflow === 'ellipsis', css.overflow === 'hidden']).toEqual([false, false, false]);
    }
  });

  it('señala una alergia finalizada si los datos la incluyen', async () => {
    await open(summary({ alerts: alerts({ allergies: [allergy('a1', 'Penicilina', 'Urticaria', { endedAt: '2026-12-02T10:00:00Z' })] }) }));
    expect(allergies()).toEqual(['Penicilina (Urticaria) Finalizada']);
  });

  it('sin registros lo dice por grupo, y distingue que la anamnesis no se ha registrado', async () => {
    await open(summary({ alerts: alerts({}) }));
    for (const t of ['Sin alergias registradas', 'Sin medicamentos registrados', 'Sin condiciones registradas']) {
      expect(text(band())).toContain(t);
    }
    expect(text(band())).not.toContain('Anamnesis sin registrar');
    current = summary({ alerts: alerts({}), anamnesisVersion: null });
    await app.router.navigateByUrl('/sin-acceso');
    await app.settle();
    await app.router.navigateByUrl('/pacientes/p1/historia');
    await app.settle();
    expect(text(band())).toContain('Anamnesis sin registrar');
  });

  it('la banda acompaña a todas las secciones', async () => {
    await open(summary());
    for (const id of ['anamnesis', 'atenciones', 'odontograma', 'diagnosticos', 'plan', 'ortodoncia', 'documentos', 'linea']) {
      app.el.querySelector<HTMLButtonElement>(`#tab-${id}`)!.click();
      await app.settle();
      expect(allergies(), id).toEqual(['Penicilina']);
    }
  });

  it('si no se puede actualizar tras guardar, avisa que puede estar desactualizada y permite reintentar', async () => {
    await open(summary());
    app.el.querySelector<HTMLButtonElement>('#tab-anamnesis')!.click();
    await app.settle();
    await app.press('Agregar alergia');
    await app.type('#allergies-name', 'Látex');
    current = (r: TestRequest) => r.flush({}, { status: 500, statusText: 'x' });
    await app.press('Guardar');
    app.http.expectOne((r) => r.method === 'POST').flush(allergy('a2', 'Látex', null));
    await app.settle();
    expect(text(band().querySelector('[role=alert]'))).toContain('pueden estar desactualizadas');
    expect(allergies()).toEqual(['Penicilina']);

    current = summary({ alerts: alerts({ allergies: [allergy('a1', 'Penicilina', null), allergy('a2', 'Látex', null)] }) });
    band().querySelector<HTMLButtonElement>('[role=alert] button')!.click();
    await app.settle();
    expect(band().querySelector('[role=alert]')).toBeNull();
    expect(allergies()).toEqual(['Penicilina', 'Látex']);
  });

  it('dos actualizaciones seguidas: solo vale la última', async () => {
    await open(summary());
    app.el.querySelector<HTMLButtonElement>('#tab-anamnesis')!.click();
    await app.settle();
    const held: TestRequest[] = [];
    current = (r: TestRequest) => void held.push(r);
    for (const name of ['Uno', 'Dos']) {
      await app.press('Agregar alergia');
      await app.type('#allergies-name', name);
      await app.press('Guardar');
      app.http.expectOne((r) => r.method === 'POST').flush(allergy(name, name, null));
      await app.settle();
    }
    expect(held.length).toBe(2);
    held[1].flush(summary({ alerts: alerts({ allergies: [allergy('1', 'Uno', null), allergy('2', 'Dos', null)] }) }));
    expect(held[0].cancelled).toBe(true);
    await app.settle();
    expect(allergies()).toEqual(['Uno', 'Dos']);
  });

  it('todas las secciones están a la vista en pestañas que pasan a otra fila, y en el selector', async () => {
    await open(summary());
    const labels = ['Resumen', 'Anamnesis', 'Atenciones', 'Odontograma', 'Diagnósticos', 'Plan', 'Ortodoncia', 'Documentos', 'Línea de tiempo'];
    expect(Array.from(app.el.querySelectorAll('[role=tab]')).map(text)).toEqual(labels);
    expect(Array.from(app.el.querySelectorAll('#section-select option')).map(text)).toEqual(labels);
    expect(getComputedStyle(app.el.querySelector('[role=tablist]')!).flexWrap).toBe('wrap');
  });

  it('con el teclado, las flechas solo recorren las secciones; se abre al pulsar el botón', async () => {
    await open(summary());
    const tabs = Array.from(app.el.querySelectorAll<HTMLElement>('[role=tab]'));
    tabs[0].focus();
    for (const [from, key, to] of [[0, 'ArrowRight', 1], [1, 'ArrowRight', 2], [2, 'End', 8], [8, 'ArrowRight', 0], [0, 'ArrowLeft', 8], [8, 'Home', 0]] as const) {
      tabs[from].dispatchEvent(new KeyboardEvent('keydown', { key, bubbles: true, cancelable: true }));
      await app.settle();
      expect(document.activeElement).toBe(tabs[to]);
      expect(app.router.url).toBe('/pacientes/p1/historia');
      expect(app.el.querySelector('#panel-resumen')).not.toBeNull();
    }
    expect(app.http.match((r) => r.url.startsWith(`${BASE}/`))).toEqual([]);
    tabs[8].click();
    await app.settle();
    expect(app.el.querySelector('#panel-linea')).not.toBeNull();
  });
});
