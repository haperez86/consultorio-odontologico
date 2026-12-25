import { TestRequest } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { SessionLock } from '../../../core/auth/session-lock.service';
import { SessionService } from '../../../core/auth/session.service';
import { IDLE_MS } from '../../../core/auth/user-activity.service';
import { ClinicalApp, DENTIST, record, screen } from './clinical-app.testing';
import { ClinicalWrites, WRITE_TIMEOUT_MS } from './clinical-writes.service';

const NOTE = 'Nota ficticia';
const WHAT = 'hallazgo de la pieza 16, Oclusal / incisal (O)';
const NOTICES = 'sn-clinical-notices';

/** I-07: el resultado de un guardado se conoce aunque el usuario ya no esté donde lo empezó. */
describe('Resultado de los guardados clínicos después de salir (R5.4-A2, I-07)', () => {
  let app: ClinicalApp;

  async function open(openEncounter = true): Promise<void> {
    screen(true);
    app = new ClinicalApp(openEncounter);
    await app.open(DENTIST, '/sin-acceso', '/pacientes/p1/historia');
  }
  const notices = () => app.text(NOTICES);
  const alerts = () => app.el.querySelectorAll(`${NOTICES} [role="alert"] sn-notice`).length;

  /** Escribe un hallazgo en la 16, lo envía y deja la petición sin responder. */
  async function sendFinding(): Promise<TestRequest> {
    await open();
    await app.section('odontograma');
    await app.tapSurface(16, 'O');
    await app.choose('#odo-cond', 'CARIES');
    await app.type('#odo-notes', NOTE);
    await app.press('Registrar hallazgo');
    expect(app.button('Guardando…').disabled).toBe(true);
    return app.write();
  }
  async function leave(to: () => Promise<unknown> = () => app.section('diagnosticos')): Promise<void> {
    await to();
    expect(app.dialogs()).toBe(1);
    expect(app.text('sn-unsaved-changes [role="dialog"]')).not.toMatch(/descartar/i);
    await app.press('Salir sin esperar');
  }
  const go = (url: string) => async () => {
    void app.router.navigateByUrl(url);
    await app.settle();
  };
  const fail = async (r: TestRequest, status = 500) => {
    r.flush({}, { status, statusText: 'x' });
    await app.settle();
  };
  const cut = async (r: TestRequest) => {
    r.error(new ProgressEvent('error'));
    await app.settle();
  };

  beforeAll(() => Promise.all([import('../../shell/layout/shell.component'), import('./clinical-record.page')]), 60_000);
  beforeEach(() => {
    vi.stubGlobal('scrollTo', () => undefined);
    localStorage.clear();
    sessionStorage.clear();
  });
  afterEach(() => {
    vi.useRealTimers();
    vi.restoreAllMocks();
    vi.unstubAllGlobals();
  });

  it('salir sin esperar no cancela ni repite el envío, y dice que sigue guardando', async () => {
    const post = await sendFinding();
    await leave();
    expect(post.cancelled).toBe(false);
    expect(app.at('diagnosticos')).toBe(true);
    expect(notices()).toContain(`Guardando: ${WHAT}`);
    expect(notices()).not.toMatch(/Guardado|descart/i);
    expect(app.unload()).toBe(true); // cerrar la pestaña dejaría sin conocer el resultado
    app.noWrites();
  });

  it('error del servidor en otra sección: se avisa con la pieza original, sin decir que se guardó', async () => {
    const post = await sendFinding();
    await leave();
    const panel = app.el.querySelector('#panel-diagnosticos')!.innerHTML;
    await fail(post);
    expect(alerts()).toBe(1);
    expect(notices()).toContain(`No se guardó: ${WHAT}`);
    expect(notices()).not.toContain('Guardado');
    expect(notices()).not.toContain(NOTE);
    expect(app.el.querySelector('#panel-diagnosticos')!.innerHTML).toBe(panel);
    app.noWrites();
    await app.section('linea'); // sigue visible hasta que se atienda
    expect(alerts()).toBe(1);
  });

  it('volver al registro abre la misma pieza y superficie con lo escrito, y se puede reintentar una sola vez', async () => {
    const post = await sendFinding();
    await leave();
    await fail(post);
    await app.press('Volver al registro');
    expect(app.router.url).toBe('/pacientes/p1/historia?seccion=odontograma');
    expect(app.text('.tp__title')).toBe('Pieza 16');
    expect(app.field<HTMLSelectElement>('#odo-surface').value).toBe('O');
    expect(app.field('#odo-cond').value).toBe('CARIES');
    expect(app.field('#odo-notes').value).toBe(NOTE);
    expect(app.text('.tp [role="alert"]')).toContain('Ocurrió un error');
    expect(notices()).toBe('');
    expect(app.unload()).toBe(true);
    app.noWrites();
    await app.press('Registrar hallazgo');
    const again = app.write();
    expect(again.request.body).toEqual(post.request.body);
    again.flush({});
    await app.settle();
    expect(app.unload()).toBe(false);
  });

  it('la pieza que está en pantalla no recibe el error ni los datos de la otra', async () => {
    const post = await sendFinding();
    await leave();
    await app.section('odontograma');
    await app.tapTooth(26);
    await app.type('#odo-notes', 'De la 26');
    await fail(post);
    expect(app.text('.tp__title')).toBe('Pieza 26');
    expect(app.el.querySelector('.tp [role="alert"]')).toBeNull();
    expect(app.field('#odo-notes').value).toBe('De la 26');
    await app.press('Volver al registro'); // lo de la 26 también se protege
    expect(app.dialogs()).toBe(1);
    await app.press('Continuar editando');
    expect(app.field('#odo-notes').value).toBe('De la 26');
    expect(notices()).toContain(WHAT);
    await app.press('Volver al registro');
    await app.press('Salir y descartar');
    expect(app.text('.tp__title')).toBe('Pieza 16');
    expect(app.field('#odo-notes').value).toBe(NOTE);
  });

  it('éxito tardío: se informa con su identidad, no toca la pantalla nueva y actualiza el resumen', async () => {
    const post = await sendFinding();
    await leave();
    const panel = app.el.querySelector('#panel-diagnosticos')!.innerHTML;
    let summaries = 0;
    app.replies[record()] = ((reply) => (r: TestRequest) => { summaries++; r.flush(reply as object); })(app.replies[record()]);
    post.flush({});
    await app.settle();
    expect(notices()).toContain(`Guardado: ${WHAT}`);
    expect(alerts()).toBe(0);
    expect(app.at('diagnosticos')).toBe(true);
    expect(app.el.querySelector('#panel-diagnosticos')!.innerHTML).toBe(panel);
    expect(summaries).toBe(1);
    expect(app.unload()).toBe(false);
    app.noWrites();
    await app.press('Cerrar aviso');
    expect(notices()).toBe('');
  });

  it.each([['pérdida de conexión', cut], ['504', (r: TestRequest) => fail(r, 504)]])('%s: resultado sin confirmar, ni error ni éxito', async (_n, lost) => {
    const post = await sendFinding();
    await leave();
    await lost(post);
    expect(notices()).toContain(`Sin confirmar: ${WHAT}`);
    expect(notices()).toMatch(/Comprueba el registro/);
    expect(notices()).not.toMatch(/No se guardó|Guardado:/);
    app.noWrites();
  });

  it('con el formulario a la vista, la pérdida de conexión tampoco se presenta como fallo y conserva lo escrito', async () => {
    const post = await sendFinding();
    await cut(post);
    expect(app.text('.tp [role="alert"]')).toMatch(/No se pudo confirmar/);
    expect(app.field('#odo-notes').value).toBe(NOTE);
    expect(app.unload()).toBe(true);
    app.noWrites();
  });

  it('sin respuesta en el plazo queda sin confirmar, no se cancela ni se repite; si llega después, se informa', async () => {
    await sendFinding().then((r) => r.flush({})); // primera carga con tiempo real
    await app.settle();
    await app.choose('#odo-cond', 'CARIES');
    await app.type('#odo-notes', NOTE);
    vi.useFakeTimers();
    app.button('Registrar hallazgo').click();
    const post = app.write();
    vi.advanceTimersByTime(WRITE_TIMEOUT_MS - 1);
    app.fixture.detectChanges();
    expect(app.button('Guardando…').disabled).toBe(true);
    vi.advanceTimersByTime(1);
    vi.useRealTimers();
    await app.settle();
    expect(app.text('.tp [role="alert"]')).toMatch(/No se pudo confirmar/);
    expect(app.field('#odo-notes').value).toBe(NOTE);
    expect(post.cancelled).toBe(false);
    app.noWrites();
    post.flush({});
    await app.settle();
    expect(notices()).toContain(`Guardado: ${WHAT}`);
    expect(app.field('#odo-notes').value).toBe(''); // ya consta: no queda listo para duplicarse
    expect(app.el.querySelector('.tp [role="alert"]')).toBeNull();
  });

  it('pulsar varias veces no duplica, tampoco al volver a la pieza mientras sigue guardando', async () => {
    const post = await sendFinding();
    const form = app.field('#odo-notes').closest('form')!;
    form.dispatchEvent(new Event('submit'));
    form.dispatchEvent(new Event('submit'));
    await leave();
    await app.section('odontograma');
    await app.tapSurface(16, 'O');
    expect(app.field('#odo-notes').value).toBe('');
    app.noWrites();
    expect(notices()).toContain(`Guardando: ${WHAT}`);
    post.flush({});
  });

  describe('fuera de la historia de ese paciente', () => {
    const PRIVATE = /PAT-001|pieza|16|Oclusal|hallazgo|p1/;

    it.each([['otro paciente', '/pacientes/p2/historia'], ['el listado', '/pacientes'], ['su ficha', '/pacientes/p1']])(
      'en %s el error es neutro, no navega solo y permite abrir el registro', async (_n, url) => {
        const post = await sendFinding();
        await leave(go(url));
        expect(notices()).not.toMatch(PRIVATE);
        await fail(post);
        expect(app.router.url).toBe(url);
        expect(alerts()).toBe(1);
        expect(notices()).toMatch(/requiere revisión/);
        expect(app.el.querySelector(`${NOTICES} a[href]`)).toBeNull();
        await app.press('Abrir el registro');
        expect(app.text('.sn-page-head__sub')).toContain('PAT-001');
        expect(app.text('.tp__title')).toBe('Pieza 16');
        expect(app.field('#odo-notes').value).toBe(NOTE);
      });

    it('un éxito tardío no se anuncia ni se consulta nada en la historia de otro paciente', async () => {
      const post = await sendFinding();
      await leave(go('/pacientes/p2/historia'));
      const page = app.el.querySelector('app-clinical-record-page')!.innerHTML;
      post.flush({});
      await app.settle();
      expect(notices()).toBe('');
      expect(app.el.querySelector('app-clinical-record-page')!.innerHTML).toBe(page);
    });

    it('un resultado incierto es neutro y no afirma nada', async () => {
      const post = await sendFinding();
      await leave(go('/pacientes/p2/historia'));
      await cut(post);
      expect(notices()).toMatch(/No se pudo confirmar/);
      expect(notices()).not.toMatch(PRIVATE);
    });
  });

  describe('la sesión tiene prioridad', () => {
    const locks: [string, () => void][] = [
      ['inactividad', () => {
        const now = Date.now();
        vi.spyOn(Date, 'now').mockReturnValue(now + IDLE_MS);
        window.dispatchEvent(new Event('pageshow'));
      }],
      ['401 de otra consulta', () => TestBed.inject(SessionLock).expire()],
      ['cierre manual', () => TestBed.inject(SessionLock).logout()],
    ];
    const clean = async () => {
      app.fixture.detectChanges();
      expect(app.el.querySelector(`${NOTICES} sn-notice, [role="dialog"], app-clinical-record-page`)).toBeNull();
      await app.settle();
      await app.settle();
      expect(app.router.url).toMatch(/^\/login/);
      expect(TestBed.inject(ClinicalWrites).notices()).toEqual([]);
      expect(app.unload()).toBe(false);
      expect(JSON.stringify([{ ...localStorage }, { ...sessionStorage }, history.state, location.href, window.name])).not.toMatch(/ficticia|CARIES|hallazgo/);
    };

    it.each(locks)('%s con un guardado en curso o un aviso abierto: cierra al momento y no conserva nada', async (_n, lock) => {
      const post = await sendFinding();
      await leave();
      lock();
      await clean();
      expect(post.cancelled).toBe(true);
    });

    it('un aviso de error tampoco sobrevive al bloqueo', async () => {
      const post = await sendFinding();
      await leave();
      await fail(post);
      expect(alerts()).toBe(1);
      TestBed.inject(SessionLock).expire();
      await clean();
    });

    it('un 401 en el propio guardado cierra la sesión sin aviso posterior', async () => {
      const post = await sendFinding();
      await leave();
      post.flush({}, { status: 401, statusText: 'x' });
      await clean();
      expect(TestBed.inject(SessionService).isAuthenticated()).toBe(false);
    });
  });

  // ---- Los otros cinco formularios usan el mismo mecanismo ----
  const others: [string, string, string, (a: ClinicalApp) => Promise<void>, string, () => string, boolean?][] = [
    ['diagnóstico', 'diagnosticos', 'diagnóstico nuevo', async (a) => {
      await a.press('Nuevo diagnóstico');
      await a.type('#dx-desc', NOTE);
      await a.press('Guardar');
    }, '#dx-desc', () => NOTE],
    ['plan', 'plan', 'cambios de un plan de tratamiento', async (a) => {
      await a.press('Ver detalle: Plan ficticio B');
      await a.press('Editar plan');
      await a.type('#pl-title', NOTE);
      await a.press('Guardar plan');
    }, '#pl-title', () => NOTE],
    ['ítem', 'plan', 'ítem nuevo de un plan de tratamiento', async (a) => {
      await a.press('Ver detalle: Plan ficticio B');
      await a.press('Agregar ítem');
      await a.type('#it-desc', NOTE);
      await a.press('Guardar ítem');
    }, '#it-desc', () => NOTE],
    ['atención nueva', 'atenciones', 'apertura de una atención', async (a) => {
      await a.press('Abrir atención');
      await a.type('#new-enc-reason', NOTE);
      await a.press('Abrir atención');
    }, '#new-enc-reason', () => NOTE, false],
    ['alergia', 'anamnesis', 'alergia nueva', async (a) => {
      await a.press('Agregar alergia');
      await a.type('#allergies-name', NOTE);
      await a.press('Guardar');
    }, '#allergies-name', () => NOTE],
    ['anamnesis', 'anamnesis', 'nueva versión de la anamnesis', async (a) => {
      await a.press('Editar (nueva versión)');
      await a.type('#an-hab', NOTE);
      await a.press('Guardar nueva versión');
    }, '#an-hab', () => NOTE],
  ];
  it.each(others)('%s: el error tardío se avisa y se recupera lo escrito en su formulario', async (_n, section, what, send, field, text, encounter = true) => {
    await open(encounter);
    await app.section(section as never);
    await send(app);
    const post = app.write();
    await leave(() => app.section('linea'));
    expect(notices()).toContain(`Guardando: ${what}`);
    await fail(post);
    expect(notices()).toContain(`No se guardó: ${what}`);
    expect(notices()).not.toContain(NOTE);
    app.noWrites();
    await app.press('Volver al registro');
    expect(app.at(section as never)).toBe(true);
    expect(app.field(field).value).toBe(text());
    expect(app.text('[role="dialog"] [role="alert"]')).toContain('Ocurrió un error');
    expect(app.unload()).toBe(true);
    app.noWrites();
  });

  it.each(others)('%s: cerrar la hoja sin esperar no deja el error en silencio ni en otro formulario', async (_n, section, _what, send, field, text, encounter = true) => {
    await open(encounter);
    await app.section(section as never);
    await send(app);
    const post = app.write();
    await leave(() => app.press('Cancelar'));
    expect(app.field(field)).toBeNull();
    await fail(post);
    expect(app.at(section as never)).toBe(true);
    expect(app.el.querySelectorAll('[role="alert"]').length).toBe(1);
    expect(app.text('[role="alert"]')).toContain('No se guardó');
    await app.press('Volver al registro');
    expect(app.field(field).value).toBe(text());
  });

  it.each(others)('%s: sin confirmar, conserva lo escrito y vuelve a consultar el registro sin reenviar', async (_n, section, _what, send, field, text, encounter = true) => {
    await open(encounter);
    await app.section(section as never);
    await send(app);
    const post = app.write();
    const urls: string[] = [];
    const match = app.http.match.bind(app.http);
    vi.spyOn(app.http, 'match').mockImplementation((q) => {
      const found = match(q);
      urls.push(...found.map((r) => r.request.url));
      return found;
    });
    await cut(post);
    expect(app.text('[role="dialog"] [role="alert"]')).toMatch(/No se pudo confirmar/);
    expect(app.field(field).value).toBe(text());
    expect(urls.some((u) => u.startsWith(record()))).toBe(true);
    app.noWrites();
  });

  it('un guardado tardío no cierra ni marca como guardado el formulario que se abrió después', async () => {
    await open();
    await app.section('diagnosticos');
    await others[0][3](app);
    const post = app.write();
    await leave(() => app.press('Cancelar'));
    await app.press('Revisar');
    await app.type('#dx-desc', 'Otro texto');
    post.flush({});
    await app.settle();
    expect(app.field('#dx-desc').value).toBe('Otro texto');
    expect(app.unload()).toBe(true);
    expect(notices()).toContain('Guardado: diagnóstico nuevo');
  });

  it('una atención abierta tarde no saca al usuario de donde está', async () => {
    await open(false);
    await app.section('atenciones');
    await others[3][3](app);
    const post = app.write();
    await leave(() => app.section('linea'));
    post.flush({ id: 'e1' });
    await app.settle();
    expect(app.at('linea')).toBe(true);
    expect(app.router.url).not.toContain('atencion=');
  });
});
