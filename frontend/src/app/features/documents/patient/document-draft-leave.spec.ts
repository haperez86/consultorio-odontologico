import { TestBed } from '@angular/core/testing';
import { SessionLock } from '../../../core/auth/session-lock.service';
import { IDLE_MS } from '../../../core/auth/user-activity.service';
import { FullApp } from '../../../core/navigation/testing';

const DENTIST = ['patient:read', 'document:read', 'document:issue'];
const DOC = '/api/patient-documents/d1';
const TEXT = 'Observación ficticia';
const draft = (over: object = {}) => ({
  id: 'd1', patientId: 'p1', status: 'BORRADOR', templateId: 't1', templateCode: 'X', templateName: 'Formato ficticio', versionNo: 1,
  createdAt: '2026-12-12T10:00:00Z', fieldValues: { opts: ['A', 'B'] }, participants: [], events: [], decisions: [], sessionEntries: [],
  fields: [
    { key: 'obs', label: 'Observaciones', type: 'TEXT', required: false, source: 'MANUAL', options: null },
    { key: 'opts', label: 'Opciones', type: 'MULTI_CHOICE', required: false, source: 'MANUAL', options: ['A', 'B'] },
  ],
  selections: [{ key: 'arco', label: 'Arcada', required: false, multiple: false, confirmed: [], suggested: [], otherText: null,
    options: [{ code: 'SUP', label: 'Superior', exclusive: false, otherText: false }] }],
  ...over,
});

describe('Salir de un borrador con cambios sin guardar', () => {
  let app: FullApp;

  async function open(permissions = DENTIST): Promise<void> {
    app = new FullApp({
      [DOC]: draft(),
      [`${DOC}/clinical-values`]: { applies: false, ready: false, missing: [], values: [], snapshot: null },
      '/api/patient-documents': [],
    });
    await app.open(permissions, '/pacientes/p1/documentos', '/pacientes/p1/documentos/d1');
  }
  const obs = () => app.field('#f-obs')?.value;
  const write = (text = TEXT) => app.type('#f-obs', text);
  const put = () => app.http.expectOne((r) => r.method === 'PUT' && r.url === `${DOC}/fields`);
  const check = async (text: string) => {
    Array.from(app.el.querySelectorAll('label')).find((l) => l.textContent!.trim() === text)!.querySelector('input')!.click();
    await app.settle();
  };

  // La primera carga de las pantallas es lenta y no forma parte de lo que se mide.
  beforeAll(() => Promise.all([import('../../shell/layout/shell.component'), import('./document-detail.page')]), 60_000);

  beforeEach(() => {
    vi.stubGlobal('scrollTo', () => undefined);
    localStorage.clear();
    sessionStorage.clear();
  });
  afterEach(() => {
    vi.restoreAllMocks();
    vi.unstubAllGlobals();
  });

  it('sin cambios, o tras deshacerlos, sale sin aviso', async () => {
    await open();
    await write();
    expect(app.unload()).toBe(true);
    await write('');
    await check('A');
    expect(app.unload()).toBe(true);
    await check('A');
    expect(app.unload()).toBe(false);
    expect(app.button('Guardar borrador').disabled).toBe(true);
    await app.press('Volver a los documentos');
    expect(app.dialogs()).toBe(0);
    expect(app.router.url).toBe('/pacientes/p1/documentos');
  });

  it.each([['Volver', () => app.press('Volver a los documentos')], ['Atrás', () => app.back()]])('%s con cambios pregunta; se puede seguir o descartar', async (_n, leave) => {
    await open();
    await write();
    await leave();
    expect(app.dialogs()).toBe(1);
    await app.press('Continuar editando');
    expect(obs()).toBe(TEXT);
    expect(location.pathname).toBe('/pacientes/p1/documentos/d1');
    await leave();
    await app.press('Salir y descartar');
    expect(app.router.url).toBe('/pacientes/p1/documentos');
    expect(app.dialogs()).toBe(0);
    app.http.expectNone((r) => r.method === 'PUT');
  });

  it('Adelante con cambios también pregunta', async () => {
    await open();
    await app.press('Volver a los documentos');
    await app.back();
    await write();
    await app.forward();
    expect(app.dialogs()).toBe(1);
    await app.press('Continuar editando');
    expect(obs()).toBe(TEXT);
  });

  it('una selección clínica marcada y sin confirmar también avisa', async () => {
    await open();
    await check('Superior');
    await app.press('Volver a los documentos');
    expect(app.dialogs()).toBe(1);
    expect(app.el.querySelector('sn-unsaved-changes')!.textContent).toContain('selecciones clínicas sin confirmar');
  });

  it('guardar con éxito deja de avisar', async () => {
    await open();
    await write();
    await app.press('Guardar borrador');
    expect(app.button('Guardando…').disabled).toBe(true);
    expect(app.el.textContent).not.toContain('Borrador guardado.');
    app.field('#f-obs').closest('form')!.dispatchEvent(new Event('submit'));
    put().flush(draft({ fieldValues: { obs: TEXT, opts: ['A', 'B'] } }));
    await app.settle();
    expect(app.el.textContent).toContain('Borrador guardado.');
    expect(obs()).toBe(TEXT);
    await app.press('Volver a los documentos');
    expect(app.dialogs()).toBe(0);
    expect(app.router.url).toBe('/pacientes/p1/documentos');
  });

  it('un error conserva lo escrito y permite reintentar', async () => {
    await open();
    await write();
    await app.press('Guardar borrador');
    put().flush({ detail: 'Error ficticio' }, { status: 500, statusText: 'x' });
    await app.settle();
    expect(app.el.querySelector('.sn-alert[role="alert"]')).not.toBeNull();
    expect(app.el.textContent).not.toContain('Borrador guardado.');
    expect(obs()).toBe(TEXT);
    await app.back();
    expect(app.dialogs()).toBe(1);
    await app.press('Continuar editando');
    await app.press('Guardar borrador');
    expect(put().request.body).toBeTruthy();
  });

  it('lo escrito mientras se guarda se conserva y sigue pendiente', async () => {
    await open();
    await write();
    await app.press('Guardar borrador');
    await write(`${TEXT} ampliada`);
    put().flush(draft({ fieldValues: { obs: TEXT, opts: ['A', 'B'] } }));
    await app.settle();
    expect(obs()).toBe(`${TEXT} ampliada`);
    expect(app.unload()).toBe(true);
  });

  it('salir mientras se guarda para emitir: no se emite después', async () => {
    await open();
    await write();
    await app.press('Emitir documento');
    app.button('Emitir').click();
    await app.settle();
    const pending = put();
    await app.press('Volver a los documentos');
    expect(app.el.querySelector('sn-unsaved-changes')!.textContent).toContain('Guardado en curso');
    await app.press('Salir sin esperar');
    expect(pending.cancelled).toBe(false);
    pending.flush(draft({ fieldValues: { obs: TEXT } }));
    await app.settle();
    app.http.expectNone(`${DOC}/issue`);
    expect(app.router.url).toBe('/pacientes/p1/documentos');
  });

  it.each([
    ['inactividad', () => {
      const now = Date.now();
      vi.spyOn(Date, 'now').mockReturnValue(now + IDLE_MS);
      window.dispatchEvent(new Event('pageshow'));
    }],
    ['401', () => TestBed.inject(SessionLock).expire()],
  ] as [string, () => void][])('%s: el bloqueo no espera al aviso y nada queda en el navegador', async (_n, lock) => {
    await open();
    await write();
    await app.back();
    expect(app.dialogs()).toBe(1);
    lock();
    app.fixture.detectChanges();
    expect(app.el.querySelector('app-document-detail-page, [role="dialog"]')).toBeNull();
    expect(app.unload()).toBe(false);
    await app.settle();
    await app.settle();
    expect(app.router.url).toMatch(/^\/login/);
    expect(JSON.stringify([{ ...localStorage }, { ...sessionStorage }, history.state, location.href, window.name])).not.toContain(TEXT);
  });

  it('sin permiso de documentos el acceso no cambia', async () => {
    await open(['patient:read']);
    expect(app.router.url).toBe('/sin-acceso');
  });
});
