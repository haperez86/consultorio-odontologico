import { HttpRequest } from '@angular/common/http';
import { TestRequest } from '@angular/common/http/testing';
import { ErrorHandler } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { OPEN_ENCOUNTER, PATIENT, encounterDetail, summary } from '../../features/clinical/core/clinical-fixtures';
import { METHOD, account, labBalance, labOrder, order, payment } from '../../features/finance/finance-fixtures';
import { SessionLock } from '../auth/session-lock.service';
import { FullApp } from './testing';

/**
 * H-12: al pasar de un paciente a otro sin salir de la pantalla no puede quedar nada del anterior ni escribirse en otro.
 * Rutas, historial, menú y permisos reales; Ana y Carlos son personas ficticias.
 */
const ALL = [
  'patient:read', 'patient:write', 'patient:deactivate', 'clinical:read', 'clinical:write', 'clinical:close', 'document:read', 'document:issue', 'document:sign',
  'finance:read', 'finance:order:write', 'finance:payment:write', 'finance:payment:void', 'finance:refund', 'finance:lab:read', 'finance:lab:write',
  'finance:lab:pay', 'finance:lab:void',
];
const ANA = { ...PATIENT, id: 'p1', firstName: 'Ana', lastName: 'Martínez', documentNumber: 'PAT-001', phone: '3000000001' };
const CARLOS = { ...PATIENT, id: 'p2', firstName: 'Carlos', lastName: 'Rodríguez', documentNumber: 'PAT-002', phone: '3000000002' };
const OF_ANA = /Ana Martínez|PAT-001|Penicilina|3000000001|OT-ANA|LAB-ANA/;
const OF_CARLOS = /Carlos Rodríguez|PAT-002|Látex|3000000002|OT-CARLOS|LAB-CARLOS/;

const allergy = (substance: string) => ({ ...summary().alerts.allergies[0], id: substance, substance });
const record = (substance: string, over = {}) => summary({ alerts: { allergies: [allergy(substance)], medications: [], conditions: [] }, ...over });
const one = (items: object[]) => ({ items, page: 0, size: 10, totalElements: items.length, totalPages: 1 });
const rec = (id: string) => `/api/patients/${id}/clinical-record`;

describe('H-12: identidad del paciente al navegar', () => {
  let app: FullApp;
  let errors: unknown[];
  let asked: HttpRequest<unknown>[];
  let late: TestRequest[];

  const text = () => app.el.querySelector('main')!.textContent!.replace(/\s+/g, ' ');
  const answer = (body: object) => (r: TestRequest) => {
    asked.push(r.request);
    r.flush(body);
  };
  const hold = (r: TestRequest) => void late.push(r);

  function replies(over: Record<string, unknown> = {}): Record<string, unknown> {
    const all: Record<string, unknown> = {
      '/api/patients/document-types': [{ code: 'CC', label: 'Cédula de ciudadanía' }],
      '/api/document-templates': [], '/api/services': [], '/api/finance/payment-methods': [METHOD],
      '/api/finance/laboratories': [{ id: 'l1', name: 'LAB-ANA', active: true }, { id: 'l2', name: 'LAB-CARLOS', active: true }],
      '/api/finance/lab-payments': [], '/api/finance/lab-orders': [],
      '/api/finance/orders/o1': order({ id: 'o1', number: 'OT-ANA', patientId: 'p1' }),
      '/api/finance/orders/o2': order({ id: 'o2', number: 'OT-CARLOS', patientId: 'p2' }),
      '/api/finance/laboratories/l1/balance': labBalance({ orders: [labOrder({ id: 'lo1', workOrderNumber: 'OT-ANA' })] }),
      '/api/finance/laboratories/l2/balance': labBalance({ orders: [labOrder({ id: 'lo2', workOrderNumber: 'OT-CARLOS' })] }),
    };
    for (const [id, person, substance, number] of [['p1', ANA, 'Penicilina', 'OT-ANA'], ['p2', CARLOS, 'Látex', 'OT-CARLOS']] as const) {
      all[`/api/patients/${id}`] = answer(person);
      all[`/api/patients/${id}/representatives`] = answer([]);
      all[rec(id)] = answer(record(substance, id === 'p1' ? { openEncounter: OPEN_ENCOUNTER } : {}));
      all[`${rec(id)}/allergies`] = answer([allergy(substance)]);
      all[`${rec(id)}/encounters`] = answer(one(id === 'p1' ? [OPEN_ENCOUNTER] : []));
      all[`${rec(id)}/encounters/e1`] = answer(encounterDetail());
      all[`${rec(id)}/plans`] = answer([]);
      all[`${rec(id)}/treatment-plans`] = answer([]);
      all[`/api/finance/patients/${id}/account`] = answer(account({
        patientId: id, orders: [{ ...account().orders[0], number }],
        payments: [payment({ id: 'pay-' + id, unapplied: '50000', allocations: [] })],
      }));
    }
    return { ...all, ...over };
  }

  async function open(url: string, over: Record<string, unknown> = {}): Promise<void> {
    app = new FullApp(replies(over));
    TestBed.configureTestingModule({ providers: [{ provide: ErrorHandler, useValue: { handleError: (e: unknown) => errors.push(e) } }] });
    await app.open(ALL, '/sin-acceso', url);
  }
  async function go(url: string): Promise<void> {
    void app.router.navigateByUrl(url);
    await app.settle();
  }
  /** Salto del historial, como al mantener presionado «Atrás» y elegir una entrada. */
  async function jump(delta: number): Promise<void> {
    history.go(delta);
    await new Promise((resolve) => setTimeout(resolve, 40));
    await app.settle();
  }
  const tab = async (id: string) => {
    app.el.querySelector<HTMLButtonElement>(`#tab-${id}`)!.click();
    await app.settle();
  };
  const writes = () => app.http.match((r) => r.method !== 'GET');
  const sheets = () => app.el.querySelectorAll('sn-sheet').length;

  // La primera carga de las pantallas es lenta y no forma parte de lo que se mide.
  beforeAll(() => Promise.all([
    import('../../features/shell/layout/shell.component'), import('../../features/clinical/core/clinical-record.page'),
    import('../../features/patients/patient-form.page'), import('../../features/patients/patient-detail.page'),
    import('../../features/documents/patient/new-document.page'), import('../../features/finance/account/patient-account.page'),
    import('../../features/finance/orders/order-detail.page'), import('../../features/finance/labs/laboratory-detail.page'),
  ]), 60_000);

  beforeEach(() => {
    vi.stubGlobal('scrollTo', () => undefined);
    localStorage.clear();
    sessionStorage.clear();
    errors = [];
    asked = [];
    late = [];
  });
  afterEach(() => {
    expect(errors).toEqual([]);
    vi.restoreAllMocks();
    vi.unstubAllGlobals();
  });

  // ---- Recorrido común a todas las pantallas que dependen de un identificador ----
  const field = (id: string) => app.field<HTMLInputElement>(id)?.value ?? '';
  const screens: { name: string; a: string; b: string; url: RegExp; shown?: () => string }[] = [
    { name: 'Historia clínica', a: '/pacientes/p1/historia', b: '/pacientes/p2/historia', url: /p1/ },
    { name: 'Ficha del paciente', a: '/pacientes/p1', b: '/pacientes/p2', url: /p1/ },
    {
      name: 'Edición de paciente', a: '/pacientes/p1/editar', b: '/pacientes/p2/editar', url: /p1/,
      shown: () => `${text()} ${field('#p-first')} ${field('#p-last')} ${field('#p-docnum')} ${field('#p-phone')}`,
    },
    { name: 'Nuevo documento', a: '/pacientes/p1/documentos/nuevo', b: '/pacientes/p2/documentos/nuevo', url: /p1/ },
    { name: 'Cuenta del paciente', a: '/pacientes/p1/cuenta', b: '/pacientes/p2/cuenta', url: /p1/ },
    { name: 'Detalle de orden', a: '/finanzas/ordenes/o1', b: '/finanzas/ordenes/o2', url: /o1/ },
    { name: 'Detalle de laboratorio', a: '/finanzas/laboratorios/l1', b: '/finanzas/laboratorios/l2', url: /l1/ },
  ];

  for (const s of screens) {
    describe(s.name, () => {
      const shown = () => (s.shown ? s.shown() : text());
      const onlyAna = () => {
        expect(shown()).toMatch(OF_ANA);
        expect(shown()).not.toMatch(OF_CARLOS);
      };
      const onlyCarlos = () => {
        expect(shown()).toMatch(OF_CARLOS);
        expect(shown()).not.toMatch(OF_ANA);
      };

      it('abrir a otra persona, volver y avanzar muestra siempre a quien corresponde', async () => {
        await open(s.a);
        onlyAna();
        await go(s.b);
        onlyCarlos();
        await app.back();
        onlyAna();
        await app.forward();
        onlyCarlos();
      });

      it('también con saltos del historial y cambios rápidos', async () => {
        await open(s.a);
        await go('/sin-acceso');
        await go(s.b);
        onlyCarlos();
        await jump(-2);
        onlyAna();
        await jump(2);
        onlyCarlos();
        for (const url of [s.a, s.b, s.a, s.b]) {
          void app.router.navigateByUrl(url);
        }
        await app.settle();
        onlyCarlos();
        // Sin esperar entre pasos no está fijado en qué entrada se detiene el navegador; sí que se vea a quien dice la dirección.
        await go(s.a);
        await go(s.b);
        history.back();
        history.forward();
        history.back();
        await new Promise((resolve) => setTimeout(resolve, 60));
        await app.settle();
        expect(location.pathname).toBe(app.router.url);
        expect([s.a, s.b]).toContain(app.router.url);
        if (app.router.url === s.a) {
          onlyAna();
        } else {
          onlyCarlos();
        }
      });

      it('lo que quedó pendiente de la primera persona se descarta aunque llegue después', async () => {
        const held: Record<string, unknown> = {};
        for (const url of Object.keys(replies())) {
          if (s.url.test(url)) {
            held[url] = hold;
          }
        }
        await open(s.a, held);
        expect(late.length).toBeGreaterThan(0);
        await go(s.b);
        onlyCarlos();
        const before = app.el.querySelector('main')!.innerHTML;
        for (const r of late) {
          expect(r.cancelled, r.request.url).toBe(true);
        }
        await app.settle();
        expect(app.el.querySelector('main')!.innerHTML).toBe(before);
      });
    });
  }

  // ---- Historia clínica ----
  it('todas las secciones de la segunda persona consultan solo su historia', async () => {
    await open('/pacientes/p1/historia');
    await go('/pacientes/p2/historia');
    asked = [];
    app.http.match(() => true);
    for (const id of ['anamnesis', 'atenciones', 'odontograma', 'diagnosticos', 'plan', 'ortodoncia', 'documentos', 'linea', 'resumen']) {
      await tab(id);
      expect(app.el.querySelector(`#panel-${id}`), id).not.toBeNull();
      expect(text(), id).not.toMatch(OF_ANA);
    }
    const urls = [...asked, ...app.http.match(() => true).map((r) => r.request)].map((r) => r.urlWithParams);
    expect(urls.length).toBeGreaterThan(8);
    expect(urls.filter((u) => /p1/.test(u))).toEqual([]);
  });

  it('un formulario abierto no pasa a la otra persona y lo nuevo se guarda en quien está en pantalla', async () => {
    await open('/pacientes/p1/historia');
    await tab('anamnesis');
    await app.press('Agregar alergia');
    await app.type('#allergies-name', 'Sustancia ficticia');
    const oldForm = app.el.querySelector('sn-sheet form')!;
    const oldSave = oldForm.querySelector<HTMLButtonElement>('[type=submit]')!;
    await go('/pacientes/p2/historia');
    expect(app.dialogs()).toBe(1); // desde R5.4-A2 se pregunta antes de perder lo escrito
    await app.press('Salir y descartar');
    expect(sheets()).toBe(0);
    oldSave.click();
    oldForm.dispatchEvent(new Event('submit'));
    await app.settle();
    expect(writes()).toEqual([]);

    await tab('anamnesis');
    await app.press('Agregar alergia');
    expect(app.field<HTMLInputElement>('#allergies-name').value).toBe('');
    await app.type('#allergies-name', 'Otra sustancia');
    await app.press('Guardar');
    expect(writes().map((r) => r.request.url)).toEqual([`${rec('p2')}/allergies`]);
  });

  it('la respuesta tardía de un guardado conserva su paciente y no toca al que está en pantalla', async () => {
    for (const fails of [false, true]) {
      TestBed.resetTestingModule();
      await open('/pacientes/p1/historia');
      await tab('anamnesis');
      await app.press('Agregar alergia');
      await app.type('#allergies-name', 'Sustancia ficticia');
      await app.press('Guardar');
      const [saving, ...more] = writes();
      expect(more).toEqual([]);
      expect(saving.request.url).toBe(`${rec('p1')}/allergies`);
      await go('/pacientes/p2/historia');
      await app.press('Salir sin esperar');
      expect(saving.cancelled).toBe(false);
      expect(text()).toMatch(OF_CARLOS);
      const page = () => app.el.querySelector('app-clinical-record-page')!.innerHTML;
      const before = page();
      asked = [];
      if (fails) {
        saving.flush({ detail: 'Falla ficticia' }, { status: 500, statusText: 'x' });
      } else {
        saving.flush(allergy('Sustancia ficticia'));
      }
      await app.settle();
      expect(page()).toBe(before);
      expect(asked).toEqual([]);
      expect(writes()).toEqual([]);
      // Un fallo se avisa sin decir de quién ni de qué es; un éxito ajeno no se anuncia.
      expect(app.el.querySelector('sn-clinical-notices')!.textContent!.trim()).toMatch(fails ? /^Un guardado anterior no se completó y requiere revisión\./ : /^$/);
      expect(text()).not.toMatch(OF_ANA);
    }
  });

  it('con notas sin guardar pregunta, y al confirmar deja solo a la otra persona', async () => {
    await open('/pacientes/p1/historia');
    await tab('atenciones');
    await app.press('Continuar atención');
    await app.type('#enc-find', 'Nota ficticia');
    await go('/pacientes/p2/historia');
    expect(app.dialogs()).toBe(1);
    expect(text()).toMatch(OF_ANA);
    await app.press('Continuar editando');
    expect(app.field('#enc-find').value).toBe('Nota ficticia');
    expect(app.router.url).toMatch(/p1/);
    await go('/pacientes/p2/historia');
    await app.press('Salir');
    expect(text()).toMatch(OF_CARLOS);
    expect(text()).not.toMatch(OF_ANA);
    expect(app.el.querySelector('#enc-find')).toBeNull();
    expect(writes()).toEqual([]);
  });

  it('abrir la historia de la primera persona no aparece como abierta en la segunda', async () => {
    await open('/pacientes/p1/historia', { [rec('p1')]: { opened: false }, [rec('p2')]: { opened: false } });
    await app.press('Abrir historia clínica');
    const [opening] = writes();
    await go('/pacientes/p2/historia');
    opening.flush(record('Penicilina'));
    await app.settle();
    expect(text()).toContain('aún no está abierta');
    expect(text()).not.toMatch(OF_ANA);
  });

  // ---- Pacientes ----
  it('Edición: guarda en la persona de su formulario y su respuesta no saca de la siguiente', async () => {
    await open('/pacientes/p1/editar');
    await go('/pacientes/p2/editar');
    await app.type('#p-phone', '3000000009');
    await app.press('Guardar');
    const [saving] = writes();
    expect(saving.request.url).toBe('/api/patients/p2');
    expect(saving.request.body).toMatchObject({ firstName: 'Carlos', documentNumber: 'PAT-002' });
    await go('/pacientes/p1/editar');
    if (app.dialogs()) {
      await app.press('Salir');
    }
    saving.flush({ ...CARLOS, phone: '3000000009' });
    await app.settle();
    expect(app.router.url).toBe('/pacientes/p1/editar');
    expect(field('#p-first')).toBe('Ana');
  });

  it('Ficha: el diálogo de desactivar no actúa sobre la persona siguiente', async () => {
    await open('/pacientes/p1');
    await app.press('Desactivar');
    expect(sheets()).toBe(1);
    await go('/pacientes/p2');
    expect(sheets()).toBe(0);
    expect(writes()).toEqual([]);
  });

  it('Ficha: una escritura en curso no cambia a la persona siguiente', async () => {
    await open('/pacientes/p1', { '/api/patients/p1': { ...ANA, status: 'INACTIVE' } });
    await app.press('Reactivar');
    const [saving] = writes();
    expect(saving.request.url).toContain('/p1/');
    await go('/pacientes/p2');
    saving.flush(ANA);
    await app.settle();
    expect(text()).toMatch(OF_CARLOS);
    expect(text()).not.toMatch(OF_ANA);
  });

  // ---- Documentos ----
  it('Nuevo documento: crear uno y cambiar de persona no devuelve a la anterior', async () => {
    const template = {
      id: 't1', code: 'A', name: 'Formato ficticio', docClass: 'COMPLEMENTARY_AUTH', active: true, currentVersionId: 'v1', currentVersionNo: 1,
      approvedAt: '2026-11-01T15:00:00Z', latestVersionId: 'v1', latestVersionNo: 1, latestStatus: 'CURRENT', linkScope: 'PATIENT', itemRequired: false,
    };
    await open('/pacientes/p1/documentos/nuevo', {
      '/api/document-templates': [template],
      '/api/document-templates/t1/versions/v1': { signers: [{ role: 'PATIENT', required: true, position: 1 }] },
    });
    app.el.querySelector<HTMLInputElement>('main [type=radio]')!.click();
    await app.settle();
    app.el.querySelector<HTMLButtonElement>('main form [type=submit]')!.click();
    await app.settle();
    const [saving] = writes();
    expect(saving.request.body).toMatchObject({ patientId: 'p1' });
    await go('/pacientes/p2/documentos/nuevo');
    saving.flush({ id: 'd1' });
    await app.settle();
    expect(app.router.url).toBe('/pacientes/p2/documentos/nuevo');
    expect(text()).toMatch(OF_CARLOS);
  });

  // ---- Finanzas ----
  it('Cuenta: los diálogos y las respuestas de la primera persona no llegan a la segunda', async () => {
    await open('/pacientes/p1/cuenta');
    await app.press('Revertir');
    await app.type('sn-sheet textarea', 'Motivo ficticio');
    app.el.querySelector<HTMLButtonElement>('sn-sheet [type=submit]')!.click();
    await app.settle();
    const [saving] = writes();
    expect(saving.request.url).toContain('pay-p1');
    await go('/pacientes/p2/cuenta');
    expect(sheets()).toBe(0);
    asked = [];
    saving.flush(payment({ status: 'REVERSED' }));
    await app.settle();
    expect(asked).toEqual([]);
    expect(text()).toMatch(OF_CARLOS);
    expect(text()).not.toMatch(OF_ANA);
  });

  it('Orden: el diálogo se cierra y el resultado tardío no reemplaza la orden en pantalla', async () => {
    await open('/finanzas/ordenes/o1');
    await app.press('Cancelar orden');
    await app.type('sn-sheet textarea', 'Motivo ficticio');
    app.el.querySelector<HTMLButtonElement>('sn-sheet [type=submit]')!.click();
    await app.settle();
    const [saving] = writes();
    expect(saving.request.url).toBe('/api/finance/orders/o1/cancel');
    await go('/finanzas/ordenes/o2');
    expect(sheets()).toBe(0);
    saving.flush(order({ id: 'o1', number: 'OT-ANA', status: 'CANCELADA' }));
    await app.settle();
    expect(text()).toMatch(OF_CARLOS);
    expect(text()).not.toMatch(OF_ANA);
  });

  it('Laboratorio: el diálogo de pago no pasa al laboratorio siguiente', async () => {
    await open('/finanzas/laboratorios/l1');
    await app.press('Registrar pago');
    expect(sheets()).toBe(1);
    await go('/finanzas/laboratorios/l2');
    expect(sheets()).toBe(0);
    expect(writes()).toEqual([]);
  });

  // ---- Límites de la corrección ----
  it('la misma persona conserva su pantalla: solo cambia de contexto quien cambia de identificador', async () => {
    await open('/pacientes/p1/historia');
    await tab('anamnesis');
    const page = app.el.querySelector('app-clinical-record-page');
    asked = [];
    await go('/pacientes/p1/historia?seccion=anamnesis');
    expect(app.el.querySelector('app-clinical-record-page')).toBe(page);
    expect(asked.map((r) => r.url)).not.toContain('/api/patients/p1');
    await go('/pacientes/p2/historia');
    expect(app.el.querySelector('app-clinical-record-page')).not.toBe(page);
  });

  it('el bloqueo de sesión retira al paciente sin esperar y no deja respuestas pendientes a la vista', async () => {
    await open('/pacientes/p1/historia', { [rec('p1')]: hold });
    TestBed.inject(SessionLock).expire();
    await app.settle();
    for (const r of late) {
      if (!r.cancelled) {
        r.flush(record('Penicilina'));
      }
    }
    await app.settle();
    expect(app.el.textContent).not.toMatch(OF_ANA);
  });
});
