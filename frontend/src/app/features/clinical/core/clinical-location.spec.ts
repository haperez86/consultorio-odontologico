import { TestRequest } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { SessionLock } from '../../../core/auth/session-lock.service';
import { SessionService } from '../../../core/auth/session.service';
import { fakeUser } from '../../../core/auth/testing';
import { IDLE_MS } from '../../../core/auth/user-activity.service';
import { FullApp } from '../../../core/navigation/testing';
import { OPEN_ENCOUNTER, PATIENT, encounterDetail, summary } from './clinical-fixtures';

/** R5.3: la sección y la atención abiertas viven en la dirección. Rutas e historial reales; datos ficticios. */
const DENTIST = ['patient:read', 'clinical:read', 'clinical:write', 'clinical:close', 'document:read', 'document:sign'];
const RECORD = '/pacientes/p1/historia';
const BASE = '/api/patients/p1/clinical-record';
const ENCOUNTER = `${RECORD}?seccion=atenciones&atencion=e1`;

describe('Historia clínica: conservar la sección y la atención', () => {
  let app: FullApp;

  async function open(url = RECORD, permissions = DENTIST, over: Record<string, unknown> = {}): Promise<void> {
    app = new FullApp({
      '/api/patients/p1': PATIENT, '/api/patients/p2': { ...PATIENT, id: 'p2', firstName: 'Carlos' },
      [BASE]: summary({ openEncounter: OPEN_ENCOUNTER }), '/api/patients/p2/clinical-record': summary({ recordId: 'r2' }),
      [`${BASE}/encounters`]: { items: [OPEN_ENCOUNTER, { ...OPEN_ENCOUNTER, id: 'e0', status: 'CLOSED', reason: 'Control' }], page: 0, size: 10, totalElements: 2, totalPages: 1 },
      [`${BASE}/encounters/appointment-options`]: [],
      [`${BASE}/encounters/e1`]: encounterDetail(),
      [`${BASE}/encounters/e0`]: encounterDetail({ id: 'e0', status: 'CLOSED', reason: 'Control ficticio' }),
      '/api/patients/p2/clinical-record/encounters': { items: [], page: 0, size: 10, totalElements: 0, totalPages: 0 },
      '/api/patients/p2/clinical-record/encounters/e1': (r: TestRequest) =>
        r.flush({ detail: 'La atención no existe.' }, { status: 404, statusText: 'x' }),
      '/api/patient-documents': [{
        id: 'd1', status: 'FIRMADO', templateName: 'Formato ficticio', templateCode: 'A', versionNo: 1, createdAt: '2026-12-01T15:00:00Z',
        issuedAt: '2026-12-01T15:00:00Z', completedAt: '2026-12-01T15:00:00Z', documentSetId: null, participants: [],
      }],
      ...over,
    });
    await app.open(permissions, '/sin-acceso', url);
  }
  const panel = () => app.el.querySelector('[role=tabpanel]')?.id.replace('panel-', '');
  const tab = async (id: string) => {
    app.el.querySelector<HTMLButtonElement>(`#tab-${id}`)!.click();
    await app.settle();
  };
  const params = () => Object.fromEntries(new URL(app.router.url, 'http://x').searchParams);

  beforeAll(() => Promise.all([
    import('../../shell/layout/shell.component'), import('./clinical-record.page'), import('../../documents/patient/document-detail.page'),
  ]), 60_000);
  beforeEach(() => {
    vi.stubGlobal('scrollTo', () => undefined);
    localStorage.clear();
    sessionStorage.clear();
  });
  afterEach(() => {
    vi.restoreAllMocks();
    vi.unstubAllGlobals();
  });

  it('elegir una sección la deja en la dirección; Resumen no la necesita', async () => {
    await open();
    expect(panel()).toBe('resumen');
    await tab('atenciones');
    expect(app.router.url).toBe(`${RECORD}?seccion=atenciones`);
    await tab('linea');
    expect(params()).toEqual({ seccion: 'linea' });
    await tab('resumen');
    expect(app.router.url).toBe(RECORD);
  });

  it('abrir una atención la deja en la dirección y volver a la lista la quita', async () => {
    await open();
    await tab('atenciones');
    await app.press('Continuar atención');
    expect(app.router.url).toBe(ENCOUNTER);
    expect(app.field('#enc-find')).not.toBeNull();
    await app.press('Volver a atenciones');
    expect(app.router.url).toBe(`${RECORD}?seccion=atenciones`);
    expect(app.el.querySelector('#enc-list-title')).not.toBeNull();
  });

  it('una atención recién abierta también queda en la dirección', async () => {
    await open(`${RECORD}?seccion=atenciones`, DENTIST, { [BASE]: summary() });
    await app.press('Abrir atención');
    await app.type('#new-enc-reason', 'Motivo ficticio');
    app.el.querySelector<HTMLButtonElement>('sn-sheet [type=submit]')!.click();
    await app.settle();
    app.http.expectOne((r) => r.method === 'POST').flush(OPEN_ENCOUNTER);
    await app.settle();
    expect(app.router.url).toBe(ENCOUNTER);
    expect(app.router.url).not.toContain('Motivo');
  });

  it('recargar recupera la sección y la atención consultándolas de nuevo', async () => {
    await open(ENCOUNTER);
    expect(panel()).toBe('atenciones');
    expect(app.field('#enc-reason').value).toBe(encounterDetail().reason);
  });

  it('Atrás y Adelante recorren sección, atención y lista', async () => {
    await open();
    await tab('anamnesis');
    await tab('atenciones');
    await app.press('Continuar atención');
    await app.back();
    expect(app.el.querySelector('#enc-list-title')).not.toBeNull();
    await app.back();
    expect(panel()).toBe('anamnesis');
    await app.back();
    expect(panel()).toBe('resumen');
    await app.forward();
    await app.forward();
    await app.forward();
    expect(app.router.url).toBe(ENCOUNTER);
    expect(app.field('#enc-find')).not.toBeNull();
  });

  it('pasar de una atención a otra no deja textos de la primera', async () => {
    await open(ENCOUNTER);
    await app.router.navigateByUrl(`${RECORD}?seccion=atenciones&atencion=e0`);
    await app.settle();
    expect(app.el.querySelector('#enc-title')!.textContent).toBe('Atención cerrada');
    expect(app.el.querySelector('[role=tabpanel]')!.textContent).toContain('Control ficticio');
    expect(app.el.querySelector('#enc-find')).toBeNull();
  });

  it('volver desde un documento regresa a la sección, con Atrás y con el enlace de la pantalla', async () => {
    await open();
    await tab('documentos');
    app.el.querySelector<HTMLAnchorElement>('[role=tabpanel] a[href*="/documentos/d1"]')!.click();
    await app.settle();
    expect(app.router.url).toBe('/pacientes/p1/documentos/d1');
    await app.back();
    expect(panel()).toBe('documentos');
    app.el.querySelector<HTMLAnchorElement>('[role=tabpanel] a[href*="/documentos/d1"]')!.click();
    await app.settle();
    await app.press('Volver a la historia clínica');
    expect(app.router.url).toBe(`${RECORD}?seccion=documentos`);
    expect(panel()).toBe('documentos');
  });

  it('volver desde un documento abierto con una atención a la vista regresa a esa atención', async () => {
    await open(ENCOUNTER);
    await app.router.navigateByUrl('/pacientes/p1/documentos/d1');
    await app.settle();
    await app.press('Volver a la historia clínica');
    expect(app.router.url).toBe(ENCOUNTER);
    expect(app.field('#enc-find')).not.toBeNull();
  });

  it('un documento abierto desde su lista, o desde la historia de otra persona, vuelve a los documentos', async () => {
    await open('/pacientes/p1/documentos');
    await app.router.navigateByUrl('/pacientes/p1/documentos/d1');
    await app.settle();
    expect(app.button('Volver a los documentos')).toBeTruthy();
    await app.router.navigateByUrl('/pacientes/p2/historia');
    await app.settle();
    await app.router.navigateByUrl('/pacientes/p1/documentos/d1');
    await app.settle();
    expect(app.button('Volver a los documentos')).toBeTruthy();
  });

  it('una atención de otra persona no se muestra: explica qué pasa y ofrece la lista', async () => {
    await open('/pacientes/p2/historia?seccion=atenciones&atencion=e1');
    const shown = app.el.querySelector('[role=tabpanel]')!.textContent!;
    expect(shown).toContain('Esta atención no está en la historia de este paciente');
    expect(shown).not.toContain(encounterDetail().reason);
    expect(app.el.querySelector('#enc-title, #enc-find')).toBeNull();
    await app.press('Ver las atenciones');
    expect(app.router.url).toBe('/pacientes/p2/historia?seccion=atenciones');
  });

  it('una respuesta que no corresponde a la atención pedida tampoco se muestra', async () => {
    await open(ENCOUNTER, DENTIST, { [`${BASE}/encounters/e1`]: encounterDetail({ id: 'otra', reason: 'Texto ajeno' }) });
    expect(app.el.querySelector('[role=tabpanel]')!.textContent).not.toContain('Texto ajeno');
    expect(app.el.querySelector('#enc-title')).toBeNull();
  });

  it('cambiar de paciente no arrastra la sección ni la atención', async () => {
    await open(ENCOUNTER);
    await app.router.navigateByUrl('/pacientes/p2/historia');
    await app.settle();
    expect(panel()).toBe('resumen');
    await app.back();
    expect(app.router.url).toBe(ENCOUNTER);
    expect(app.field('#enc-find')).not.toBeNull();
  });

  it('una sección desconocida o sin permiso abre Resumen', async () => {
    await open(`${RECORD}?seccion=inventada`);
    expect(panel()).toBe('resumen');
    TestBed.resetTestingModule();
    await open(`${RECORD}?seccion=documentos`, ['patient:read', 'clinical:read']);
    expect(panel()).toBe('resumen');
    expect(app.el.querySelector('sn-linked-documents')).toBeNull();
  });

  it('sin acceso clínico la dirección completa no abre nada', async () => {
    await open(ENCOUNTER, ['patient:read', 'document:read']);
    expect(app.router.url).toMatch(/^\/sin-acceso/);
    app.http.expectNone(BASE);
  });

  it('con notas sin guardar, Atrás pregunta una sola vez y respeta la respuesta', async () => {
    await open();
    await tab('atenciones');
    await app.press('Continuar atención');
    await app.type('#enc-find', 'Nota ficticia');
    await app.back();
    expect(app.dialogs()).toBe(1);
    await app.press('Continuar editando');
    expect(app.router.url).toBe(ENCOUNTER);
    expect(app.field('#enc-find').value).toBe('Nota ficticia');
    await app.back();
    await app.press('Salir y descartar');
    expect(app.dialogs()).toBe(0);
    expect(app.router.url).toBe(`${RECORD}?seccion=atenciones`);
    expect(app.el.querySelector('#enc-list-title')).not.toBeNull();
  });

  it('con notas sin guardar, las pestañas y «Volver a atenciones» preguntan una sola vez', async () => {
    for (const leave of [() => tab('resumen'), () => app.press('Volver a atenciones')]) {
      TestBed.resetTestingModule();
      await open(ENCOUNTER);
      await app.type('#enc-find', 'Nota ficticia');
      await leave();
      expect(app.dialogs()).toBe(1);
      expect(app.router.url).toBe(ENCOUNTER);
      await app.press('Salir y descartar');
      expect(app.dialogs()).toBe(0);
      expect(app.router.url).not.toBe(ENCOUNTER);
      expect(app.el.querySelector('#enc-find')).toBeNull();
    }
  });

  const locks: [string, () => void][] = [
    ['inactividad', () => {
      const now = Date.now();
      vi.spyOn(Date, 'now').mockReturnValue(now + IDLE_MS);
      window.dispatchEvent(new Event('pageshow'));
    }],
    ['401', () => TestBed.inject(SessionLock).expire()],
  ];
  it.each(locks)('bloqueo por %s: no espera al aviso y al volver a entrar consulta todo de nuevo', async (_name, lock) => {
    await open(ENCOUNTER);
    await app.type('#enc-find', 'Nota ficticia');
    lock();
    await app.settle();
    expect(app.dialogs()).toBe(0);
    expect(app.el.textContent).not.toMatch(/Paciente Prueba|Nota ficticia|Penicilina/);
    vi.restoreAllMocks();

    const seen: string[] = [];
    const match = app.http.match.bind(app.http);
    vi.spyOn(app.http, 'match').mockImplementation((m) => {
      const found = match(m as never);
      seen.push(...found.map((r) => r.request.url));
      return found;
    });
    app.http.match('/api/auth/logout').forEach((r) => r.flush(null));
    await app.settle();
    TestBed.inject(SessionService).login({ username: 'usuario.prueba@example.test', password: 'no-real' }).subscribe();
    app.http.expectOne('/api/auth/login').flush(fakeUser({ permissions: DENTIST }));
    await app.router.navigateByUrl(ENCOUNTER);
    await app.settle();
    expect(seen).toEqual(expect.arrayContaining(['/api/patients/p1', BASE, `${BASE}/encounters/e1`]));
    expect(app.field('#enc-find').value).toBe('');
    expect(JSON.stringify([{ ...localStorage }, { ...sessionStorage }, history.state])).not.toMatch(/Nota ficticia|Penicilina|Prueba|0000001/);
  });

  it('la dirección solo lleva la sección y un identificador, nunca datos de la persona', async () => {
    await open();
    const urls: string[] = [];
    app.router.events.subscribe(() => urls.push(app.router.url));
    for (const id of ['anamnesis', 'atenciones', 'odontograma', 'diagnosticos', 'plan', 'ortodoncia', 'documentos', 'linea']) {
      await tab(id);
      expect(Object.keys(params())).toEqual(['seccion']);
    }
    await tab('atenciones');
    await app.press('Continuar atención');
    expect(params()).toEqual({ seccion: 'atenciones', atencion: 'e1' });
    expect(urls.join(' ')).not.toMatch(/Prueba|0000001|3000000000|Penicilina|Dolor|molar/i);
  });
});
