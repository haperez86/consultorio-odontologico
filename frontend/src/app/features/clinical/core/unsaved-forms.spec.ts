import { TestBed } from '@angular/core/testing';
import { LOCK_KEY } from '../../../core/auth/browser-store';
import { SessionLock } from '../../../core/auth/session-lock.service';
import { SessionService } from '../../../core/auth/session.service';
import { IDLE_MS } from '../../../core/auth/user-activity.service';
import { ClinicalApp, DENTIST, record, screen } from './clinical-app.testing';
import { ClinicalSection } from './clinical-record.page';

const TEXT = 'Texto ficticio';

interface Case {
  section: ClinicalSection;
  /** Abre el formulario, sin escribir. */
  open: (app: ClinicalApp) => Promise<void>;
  /** Volver a abrirlo sin haber salido de la sección, si es distinto. */
  reopen?: (app: ClinicalApp) => Promise<void>;
  /** Campo de texto en el que se escribe y su valor al abrir. */
  field: string;
  initial?: string;
  save: string;
  url: string;
  /** Lo que falta para poder guardar, además del texto. */
  complete?: (app: ClinicalApp) => Promise<void>;
  openEncounter?: boolean;
  /** El formulario no es una hoja: se cierra eligiendo otra pieza. */
  inline?: boolean;
}

const CASES: Record<string, Case> = {
  hallazgo: {
    section: 'odontograma', open: (a) => a.tapSurface(16, 'O'), field: '#odo-notes', save: 'Registrar hallazgo', url: '/odontogram/findings',
    complete: (a) => a.choose('#odo-cond', 'CARIES'), inline: true,
  },
  'diagnóstico nuevo': { section: 'diagnosticos', open: (a) => a.press('Nuevo diagnóstico'), field: '#dx-desc', save: 'Guardar', url: '/diagnoses' },
  'diagnóstico revisado': {
    section: 'diagnosticos', open: (a) => a.press('Revisar'), field: '#dx-desc', initial: 'Diagnóstico ficticio', save: 'Guardar', url: '/diagnoses/dx1/revise',
  },
  'plan nuevo': { section: 'plan', open: (a) => a.press('Nuevo plan'), field: '#pl-title', save: 'Guardar plan', url: '/treatment-plans' },
  'plan editado': {
    section: 'plan', open: async (a) => { await a.press('Ver detalle: Plan ficticio B'); await a.press('Editar plan'); }, reopen: (a) => a.press('Editar plan'),
    field: '#pl-title', initial: 'Plan ficticio B', save: 'Guardar plan', url: '/treatment-plans/plB',
  },
  'ítem del plan': {
    section: 'plan', open: async (a) => { await a.press('Ver detalle: Plan ficticio B'); await a.press('Agregar ítem'); }, reopen: (a) => a.press('Agregar ítem'),
    field: '#it-desc', save: 'Guardar ítem', url: '/treatment-plans/plB/items',
  },
  'atención nueva': { section: 'atenciones', open: (a) => a.press('Abrir atención'), field: '#new-enc-reason', save: 'Abrir atención', url: '/encounters', openEncounter: false },
  alergia: {
    section: 'anamnesis', open: (a) => a.press('Agregar alergia'), field: '#allergies-detail', save: 'Guardar', url: '/allergies',
    complete: (a) => a.type('#allergies-name', 'Sustancia de prueba'),
  },
  'fin de una alergia': { section: 'anamnesis', open: (a) => a.press('Finalizar'), field: '#allergies-reason', save: 'Finalizar', url: '/allergies/al1/end' },
  medicamento: {
    section: 'anamnesis', open: (a) => a.press('Agregar medicamento'), field: '#medications-detail', save: 'Guardar', url: '/medications',
    complete: (a) => a.type('#medications-name', 'Medicamento de prueba'),
  },
  anamnesis: {
    section: 'anamnesis', open: (a) => a.press('Editar (nueva versión)'), field: '#an-hab', save: 'Guardar nueva versión', url: '/anamnesis',
  },
};
const ALL = Object.entries(CASES);

describe('Formularios clínicos con cambios sin guardar (R5.4-A2, I-06)', () => {
  let app: ClinicalApp;

  async function form(c: Case, wide = true): Promise<void> {
    screen(wide);
    app = new ClinicalApp(c.openEncounter ?? true);
    await app.open(DENTIST, '/sin-acceso', '/pacientes/p2/historia', '/pacientes/p1/historia');
    await app.section(c.section);
    await c.open(app);
  }
  const value = (c: Case) => app.field(c.field)?.value;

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

  describe.each(ALL)('%s', (_name, c) => {
    it('abrirlo sin cambios, o deshacer lo escrito, permite salir sin aviso', async () => {
      await form(c);
      expect(value(c)).toBe(c.initial ?? '');
      expect(app.unload()).toBe(false);
      await app.type(c.field, TEXT);
      expect(app.unload()).toBe(true); // recargar o cerrar la pestaña: aviso propio del navegador
      await app.type(c.field, `${c.initial ?? ''} `);
      expect(app.unload()).toBe(false);
      await app.back();
      expect(app.dialogs()).toBe(0);
      expect(app.at(c.section)).toBe(false);
    });

    it('cambiar de sección pregunta una vez, conserva el formulario o lo descarta', async () => {
      await form(c);
      await app.type(c.field, TEXT);
      await app.section('resumen');
      expect(app.dialogs()).toBe(1);
      expect(app.button('Salir y descartar')).toBeTruthy();
      await app.press('Continuar editando');
      expect(app.dialogs()).toBe(0);
      expect(app.at(c.section)).toBe(true);
      expect(value(c)).toBe(TEXT);
      await app.section('resumen'); // no queda bloqueado
      await app.press('Salir y descartar');
      expect(app.at('resumen')).toBe(true);
      expect(app.dialogs()).toBe(0);
      expect(app.unload()).toBe(false);
      app.noWrites();
      await app.section(c.section);
      await c.open(app);
      expect(value(c)).toBe(c.initial ?? '');
    });

    it('un error del servidor conserva lo escrito y sigue protegido; al guardar bien queda limpio', async () => {
      await form(c);
      await app.type(c.field, TEXT);
      await c.complete?.(app);
      await app.press(c.save);
      const first = app.write();
      expect(first.request.url).toBe(record() + c.url);
      expect(app.button('Guardando…').disabled).toBe(true);
      first.flush({}, { status: 500, statusText: 'x' });
      await app.settle();
      expect(value(c)).toBe(TEXT);
      expect(app.text('[role="dialog"] [role="alert"], .tp [role="alert"]')).toContain('Ocurrió un error en el servidor');
      expect(app.unload()).toBe(true);
      await app.press(c.save);
      const second = app.write();
      expect(second.request.body).toEqual(first.request.body);
      second.flush({ id: 'nuevo' });
      await app.settle();
      expect(app.unload()).toBe(false);
      await app.section('resumen');
      expect(app.dialogs()).toBe(0);
      expect(app.at('resumen')).toBe(true);
    });

    if (!c.inline) {
      it('Cancelar, Escape y el fondo preguntan solo si hay cambios', async () => {
        await form(c);
        const reopen = c.reopen ?? c.open;
        const cancel = () => app.press('Cancelar');
        await cancel();
        expect(app.field(c.field)).toBeNull();
        await reopen(app);
        await app.type(c.field, TEXT);
        const exits = [
          cancel,
          async () => {
            app.field(c.field).dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
            await app.settle();
          },
          async () => {
            app.el.querySelector<HTMLElement>('sn-sheet .backdrop')!.click();
            await app.settle();
          },
        ];
        for (const exit of exits) {
          await exit();
          expect(app.dialogs()).toBe(1);
          await app.press('Continuar editando');
          expect(value(c)).toBe(TEXT);
        }
        await cancel();
        await app.press('Salir y descartar');
        expect(app.field(c.field)).toBeNull();
        expect(app.unload()).toBe(false);
        await reopen(app);
        expect(value(c)).toBe(c.initial ?? '');
        await app.type(c.field, TEXT); // sigue vigilado después de descartar
        expect(app.unload()).toBe(true);
      });
    }
  });

  const exits: [string, () => Promise<void>, () => boolean][] = [
    ['Atrás', () => app.back(), () => !app.at('odontograma')],
    ['el menú', () => app.press('Pacientes'), () => app.router.url === '/pacientes'],
    ['volver a la ficha', () => app.press('Volver a la ficha del paciente'), () => app.router.url === '/pacientes/p1'],
    ['otro paciente', async () => { void app.router.navigateByUrl('/pacientes/p2/historia'); await app.settle(); }, () => app.text('.sn-page-head__sub').includes('PAT-002')],
    ['cerrar sesión', async () => {
      if (!app.el.querySelector('#user-menu')) {
        app.el.querySelector<HTMLButtonElement>('.usermenu__toggle')!.click();
        await app.settle();
      }
      await app.press('Cerrar sesión');
    }, () => !TestBed.inject(SessionService).isAuthenticated()],
  ];
  it.each(exits)('%s: un solo aviso, se puede seguir o descartar', async (_n, leave, left) => {
    await form(CASES['hallazgo']);
    await app.type('#odo-notes', TEXT);
    await leave();
    expect(app.dialogs()).toBe(1);
    await app.press('Continuar editando');
    expect(left()).toBe(false);
    expect(app.field('#odo-notes').value).toBe(TEXT);
    await leave();
    await app.press('Salir y descartar');
    expect(app.dialogs()).toBe(0);
    expect(left()).toBe(true);
    expect(app.el.textContent).not.toContain(TEXT);
  });

  it('Adelante también pregunta', async () => {
    await form(CASES['diagnóstico nuevo']);
    await app.press('Cancelar');
    await app.section('linea');
    await app.back();
    await app.press('Nuevo diagnóstico');
    await app.type('#dx-desc', TEXT);
    await app.forward();
    expect(app.dialogs()).toBe(1);
    await app.press('Continuar editando');
    expect(app.field('#dx-desc').value).toBe(TEXT);
    expect(app.at('diagnosticos')).toBe(true);
  });

  describe('hallazgos', () => {
    it('ver piezas y superficies no es un cambio; elegir una condición sí', async () => {
      await form(CASES['hallazgo']);
      await app.tapTooth(26);
      await app.tapSurface(16, 'M');
      expect(app.dialogs()).toBe(0);
      expect(app.unload()).toBe(false);
      await app.choose('#odo-cond', 'CARIES');
      expect(app.unload()).toBe(true);
    });

    it('otra pieza: pregunta por la que se deja, y ninguna recibe los datos de la otra', async () => {
      await form(CASES['hallazgo']);
      await app.choose('#odo-cond', 'CARIES');
      await app.type('#odo-notes', TEXT);
      await app.tapSurface(16, 'M'); // misma pieza: conserva lo escrito
      expect(app.dialogs()).toBe(0);
      await app.tapTooth(26);
      expect(app.dialogs()).toBe(1);
      expect(app.text('sn-unsaved-changes [role="dialog"]')).toContain('pieza 16');
      await app.press('Continuar editando');
      expect(app.text('.tp__title')).toBe('Pieza 16');
      expect(app.field('#odo-notes').value).toBe(TEXT);
      expect(app.field('#odo-cond').value).toBe('CARIES');
      await app.tapTooth(26);
      await app.press('Salir y descartar');
      expect(app.text('.tp__title')).toBe('Pieza 26');
      expect(app.field('#odo-notes').value).toBe('');
      await app.type('#odo-notes', 'De la 26'); // sigue vigilado
      expect(app.unload()).toBe(true);
      await app.press('Temporal');
      expect(app.dialogs()).toBe(1);
      await app.press('Salir y descartar');
      await app.press('Adulta');
      await app.tapTooth(16);
      expect(app.field('#odo-notes').value).toBe('');
    });

    it('en móvil, cerrar la hoja de la pieza pregunta', async () => {
      await form(CASES['hallazgo'], false);
      await app.type('#odo-notes', TEXT);
      app.el.querySelector<HTMLButtonElement>('sn-odontogram-section .sheet__close')!.click();
      await app.settle();
      expect(app.dialogs()).toBe(1);
      await app.press('Continuar editando');
      expect(app.field('#odo-notes').value).toBe(TEXT);
    });
  });

  it('planes: descartar los cambios de B no toca A, que se edita y se guarda con su identidad', async () => {
    await form(CASES['plan editado']);
    await app.type('#pl-title', TEXT);
    await app.press('Cancelar');
    await app.press('Salir y descartar');
    await app.press('Volver a los planes');
    await app.press('Ver detalle: Plan ficticio A');
    await app.press('Editar plan');
    expect(app.field('#pl-title').value).toBe('Plan ficticio A');
    await app.type('#pl-title', 'Plan A editado');
    await app.press('Guardar plan');
    const put = app.write();
    expect(put.request.url).toBe(`${record()}/treatment-plans/plA`);
    expect(put.request.body.title).toBe('Plan A editado');
  });

  it('planes: el motivo de cancelación escrito también se protege', async () => {
    await form(CASES['plan editado']);
    await app.press('Cancelar');
    await app.press('Cancelar plan');
    await app.type('#cn-reason', TEXT);
    await app.press('Volver');
    expect(app.dialogs()).toBe(1);
  });

  it('anamnesis: quitar una condición o dejar una a medio escribir son cambios', async () => {
    await form(CASES['anamnesis']);
    await app.type('#an-cond', 'A medio escribir');
    expect(app.unload()).toBe(true);
    await app.type('#an-cond', '');
    expect(app.unload()).toBe(false);
    app.el.querySelector<HTMLButtonElement>('.sn-chip__remove')!.click();
    await app.settle();
    expect(app.unload()).toBe(true);
    await app.type('#an-cond', 'Condición ficticia');
    app.field('#an-cond').dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter' }));
    await app.settle();
    expect(app.unload()).toBe(false);
  });

  const locks: [string, () => void][] = [
    ['inactividad', () => {
      const now = Date.now();
      vi.spyOn(Date, 'now').mockReturnValue(now + IDLE_MS);
      window.dispatchEvent(new Event('pageshow'));
    }],
    ['401', () => TestBed.inject(SessionLock).expire()],
    ['otra pestaña', () => {
      localStorage.setItem(LOCK_KEY, 'manual');
      window.dispatchEvent(new StorageEvent('storage'));
    }],
  ];
  it.each(locks)('%s: el bloqueo no espera al aviso y nada queda en el navegador', async (_n, lock) => {
    await form(CASES['hallazgo']);
    await app.type('#odo-notes', TEXT);
    await app.back();
    expect(app.dialogs()).toBe(1);
    lock();
    app.fixture.detectChanges();
    expect(app.el.querySelector('sn-odontogram-section, [role="dialog"]')).toBeNull();
    expect(app.unload()).toBe(false);
    await app.settle();
    await app.settle();
    expect(app.router.url).toMatch(/^\/login/);
    expect(JSON.stringify([{ ...localStorage }, { ...sessionStorage }, history.state, location.href, window.name])).not.toContain(TEXT);
  });
});
