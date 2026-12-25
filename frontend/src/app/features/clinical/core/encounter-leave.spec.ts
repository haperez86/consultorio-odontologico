import { TestBed } from '@angular/core/testing';
import { SessionLock } from '../../../core/auth/session-lock.service';
import { SessionService } from '../../../core/auth/session.service';
import { IDLE_MS } from '../../../core/auth/user-activity.service';
import { FullApp } from '../../../core/navigation/testing';
import { EncounterDetail } from '../clinical-record.models';
import { OPEN_ENCOUNTER, PATIENT, encounterDetail, summary } from './clinical-fixtures';

const DENTIST = ['patient:read', 'clinical:read', 'clinical:write', 'clinical:close'];
const BASE = '/api/patients/p1/clinical-record';
const TEXT = 'Hallazgo ficticio';

describe('Salir de una atención con cambios sin guardar', () => {
  let app: FullApp;
  let detail: EncounterDetail;

  async function encounter(permissions = DENTIST): Promise<void> {
    detail = encounterDetail();
    app = new FullApp({
      '/api/patients/p1': PATIENT,
      [BASE]: summary({ openEncounter: OPEN_ENCOUNTER }),
      [`${BASE}/encounters`]: { items: [OPEN_ENCOUNTER], page: 0, size: 10, totalElements: 1, totalPages: 1 },
      [`${BASE}/encounters/e1`]: (r: { flush: (b: object) => void }) => r.flush(detail),
      [`${BASE}/plans`]: [],
    });
    await app.open(permissions, '/sin-acceso', '/pacientes/p1/historia');
    await section('atenciones');
    await app.press('Continuar atención');
  }
  async function section(id: string): Promise<void> {
    app.el.querySelector<HTMLButtonElement>(`#tab-${id}`)!.click();
    await app.settle();
  }
  const notes = () => app.field('#enc-find')?.value;
  const write = (text = TEXT) => app.type('#enc-find', text);
  const put = () => app.http.expectOne((r) => r.method === 'PUT' && r.url === `${BASE}/encounters/e1`);

  // La primera carga de las pantallas es lenta y no forma parte de lo que se mide.
  beforeAll(() => Promise.all([import('../../shell/layout/shell.component'), import('./clinical-record.page')]), 60_000);

  beforeEach(() => {
    vi.stubGlobal('scrollTo', () => undefined);
    localStorage.clear();
    sessionStorage.clear();
  });
  afterEach(() => {
    vi.restoreAllMocks();
    vi.unstubAllGlobals();
  });

  it('abrirla, o deshacer lo escrito, permite salir sin aviso', async () => {
    await encounter();
    expect(app.unload()).toBe(false);
    await write();
    expect(app.unload()).toBe(true);
    await write('');
    expect(app.unload()).toBe(false);
    await section('resumen');
    expect(app.dialogs()).toBe(0);
    expect(app.el.querySelector('#panel-resumen')).not.toBeNull();
  });

  const exits: [string, () => Promise<void>, () => boolean][] = [
    ['cambiar de sección con las pestañas', () => section('resumen'), () => !!app.el.querySelector('#panel-resumen')],
    ['cambiar de sección con el selector', async () => {
      const s = app.field<HTMLSelectElement>('#section-select');
      s.value = 'resumen';
      s.dispatchEvent(new Event('change'));
      expect(s.value).toBe('atenciones');
      await app.settle();
    }, () => !!app.el.querySelector('#panel-resumen')],
    ['volver a la lista de atenciones', () => app.press('Volver a atenciones'), () => !!app.el.querySelector('#enc-list-title')],
    ['volver a la ficha', () => app.press('Volver a la ficha del paciente'), () => app.router.url === '/pacientes/p1'],
    // Desde R5.3 la atención está en la dirección: Atrás vuelve a la lista, no sale de la historia.
    ['Atrás', () => app.back(), () => app.router.url === '/pacientes/p1/historia?seccion=atenciones' && !!app.el.querySelector('#enc-list-title')],
    ['el menú', () => app.press('Pacientes'), () => app.router.url === '/pacientes'],
  ];
  it.each(exits)('%s pregunta una vez; se puede seguir editando o descartar', async (_n, leave, left) => {
    await encounter();
    await write();
    await leave();
    expect(app.dialogs()).toBe(1);
    expect(app.el.querySelector('sn-unsaved-changes')!.textContent).toContain('las notas');
    await app.press('Continuar editando');
    expect(app.dialogs()).toBe(0);
    expect(notes()).toBe(TEXT);
    expect(location.pathname).toBe('/pacientes/p1/historia');
    await leave();
    await app.press('Salir y descartar');
    expect(left()).toBe(true);
    expect(app.dialogs()).toBe(0);
    expect(app.unload()).toBe(false);
    app.http.expectNone((r) => r.method === 'PUT');
  });

  it('Adelante también pregunta', async () => {
    await encounter();
    await app.router.navigateByUrl('/pacientes');
    await app.settle();
    await app.back();
    expect(notes()).toBe(''); // la atención se recupera sola (R5.3)
    await write();
    await app.forward();
    expect(app.dialogs()).toBe(1);
    await app.press('Continuar editando');
    expect(notes()).toBe(TEXT);
  });

  it('guardar con éxito deja de avisar y refleja lo guardado', async () => {
    await encounter();
    await write();
    await app.press('Guardar notas');
    expect(app.el.textContent).toContain('Guardando…');
    expect(app.el.textContent).not.toContain('Notas guardadas.');
    detail = encounterDetail({ findings: TEXT, version: 4 });
    put().flush({});
    await app.settle();
    expect(app.el.textContent).toContain('Notas guardadas.');
    expect(notes()).toBe(TEXT);
    await section('resumen');
    expect(app.dialogs()).toBe(0);
    expect(app.el.querySelector('#panel-resumen')).not.toBeNull();
  });

  it('un error del servidor conserva lo escrito, sigue avisando y permite reintentar', async () => {
    await encounter();
    await write();
    await app.press('Guardar notas');
    put().flush({ detail: 'Error ficticio' }, { status: 500, statusText: 'x' });
    await app.settle();
    expect(app.el.querySelector('.panel > [role="alert"]')).not.toBeNull();
    expect(app.el.textContent).not.toContain('Notas guardadas.');
    expect(notes()).toBe(TEXT);
    await section('resumen');
    expect(app.dialogs()).toBe(1);
    await app.press('Continuar editando');
    await app.press('Guardar notas');
    expect(put().request.body).toMatchObject({ findings: TEXT, version: 3 });
  });

  it('mientras guarda no se envía dos veces', async () => {
    await encounter();
    await write();
    const form = app.field('#enc-find').closest('form')!;
    form.dispatchEvent(new Event('submit'));
    form.dispatchEvent(new Event('submit'));
    await app.settle();
    expect(app.button('Guardando…').disabled).toBe(true);
    put();
  });

  it('salir mientras guarda no dice «descartar»; al terminar bien, la salida continúa sola', async () => {
    await encounter();
    await write();
    await app.press('Guardar notas');
    const pending = put();
    await section('resumen');
    const text = app.el.querySelector('sn-unsaved-changes')!.textContent!;
    expect(text).toContain('Guardado en curso');
    expect(text).not.toContain('descartar');
    expect(pending.cancelled).toBe(false);
    pending.flush({});
    await app.settle();
    expect(app.dialogs()).toBe(0);
    expect(app.el.querySelector('#panel-resumen')).not.toBeNull();
  });

  it('salir mientras guarda: si falla, el aviso pasa a hablar de cambios sin guardar', async () => {
    await encounter();
    await write();
    await app.press('Guardar notas');
    const pending = put();
    await section('resumen');
    pending.flush({}, { status: 500, statusText: 'x' });
    await app.settle();
    expect(app.dialogs()).toBe(1);
    expect(app.button('Salir y descartar')).toBeTruthy();
    await app.press('Continuar editando');
    expect(notes()).toBe(TEXT);
  });

  it('salir sin esperar no cancela el guardado ni lo repite', async () => {
    await encounter();
    await write();
    await app.press('Guardar notas');
    const pending = put();
    await section('resumen');
    await app.press('Salir sin esperar');
    expect(pending.cancelled).toBe(false);
    pending.flush({});
    await app.settle();
    app.http.expectNone(`${BASE}/encounters/e1`);
    expect(app.el.querySelector('#panel-resumen')).not.toBeNull();
  });

  it('guardar las notas no borra lo escrito en el examen ni lo que se escriba entretanto', async () => {
    await encounter();
    await write();
    await app.type('#exam-intraoral', 'Examen ficticio');
    await app.press('Guardar notas');
    await write(`${TEXT} ampliado`);
    detail = encounterDetail({ findings: TEXT, version: 4 });
    put().flush({});
    await app.settle();
    expect(app.field('#exam-intraoral').value).toBe('Examen ficticio');
    expect(notes()).toBe(`${TEXT} ampliado`);
    expect(app.button('Cerrar atención').disabled).toBe(true);
    await app.press('Guardar notas');
    expect(put().request.body.version).toBe(4);
  });

  it('si las notas cambiaron en otra parte no se sobrescriben: se envía la versión con la que se leyeron', async () => {
    await encounter();
    await write();
    await app.type('#exam-intraoral', 'Examen ficticio');
    await app.press('Guardar examen');
    detail = encounterDetail({ findings: 'Otra edición', version: 9 });
    app.http.expectOne((r) => r.method === 'PUT' && r.url.endsWith('/exam')).flush({});
    await app.settle();
    expect(notes()).toBe(TEXT);
    await app.press('Guardar notas');
    expect(put().request.body.version).toBe(3);
  });

  it('cancelar un procedimiento a medias pregunta y no toca las notas pendientes', async () => {
    await encounter();
    await write();
    await app.press('Registrar procedimiento');
    await app.press('Cancelar');
    expect(app.dialogs()).toBe(0);
    await app.press('Registrar procedimiento');
    await app.type('#proc-desc', 'Procedimiento ficticio');
    await app.press('Cancelar');
    expect(app.dialogs()).toBe(1);
    const text = app.el.querySelector('sn-unsaved-changes')!.textContent!;
    expect(text).toContain('el procedimiento');
    expect(text).not.toContain('las notas');
    await app.press('Salir y descartar');
    expect(app.el.querySelector('#proc-desc')).toBeNull();
    expect(notes()).toBe(TEXT);
  });

  const locks: [string, () => void][] = [
    ['inactividad', () => {
      const now = Date.now();
      vi.spyOn(Date, 'now').mockReturnValue(now + IDLE_MS);
      window.dispatchEvent(new Event('pageshow'));
    }],
    ['401', () => TestBed.inject(SessionLock).expire()],
  ];
  it.each(locks)('%s: el bloqueo no espera al aviso y no deja nada guardado en el navegador', async (_n, lock) => {
    await encounter();
    await write();
    await app.back();
    expect(app.dialogs()).toBe(1);
    lock();
    app.fixture.detectChanges();
    expect(app.el.querySelector('sn-encounter-panel, [role="dialog"]')).toBeNull();
    expect(app.unload()).toBe(false);
    await app.settle();
    await app.settle();
    expect(app.router.url).toMatch(/^\/login/);
    expect(JSON.stringify([{ ...localStorage }, { ...sessionStorage }, history.state, location.href, window.name])).not.toContain(TEXT);
  });

  it('el aviso también cubre «Cerrar sesión», que sigue disponible', async () => {
    await encounter();
    await write();
    app.el.querySelector<HTMLButtonElement>('.usermenu__toggle')!.click();
    await app.settle();
    await app.press('Cerrar sesión');
    expect(app.dialogs()).toBe(1);
    await app.press('Salir y descartar');
    expect(TestBed.inject(SessionService).isAuthenticated()).toBe(false);
  });

  it.each([['sin clinical:write', ['clinical:read'], '/pacientes/p1/historia'], ['sin permiso clínico', ['patient:read'], '/sin-acceso']])('%s: el acceso no cambia', async (_n, permissions, url) => {
    app = new FullApp({ '/api/patients/p1': PATIENT, [BASE]: summary() });
    await app.open(permissions, '/pacientes/p1/historia');
    expect(app.router.url).toBe(url);
  });
});
