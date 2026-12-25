import { TestRequest } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { LOCK_KEY } from '../../core/auth/browser-store';
import { SessionLock } from '../../core/auth/session-lock.service';
import { IDLE_MS } from '../../core/auth/user-activity.service';
import { FullApp } from '../../core/navigation/testing';

/** Rediseño de Documentos (R5.2) con las rutas, el menú y los permisos reales. Todos los datos son ficticios. */
const READER = ['patient:read', 'document:read'];
const DENTIST = [...READER, 'document:issue', 'document:sign', 'document:annul', 'template:manage', 'template:approve'];

const person = (id: string, firstName: string, documentNumber: string) => ({
  id, firstName, lastName: 'Ficticio', documentType: 'CC', documentNumber, birthDate: '1990-01-31', age: 36, minor: false,
  needsRepresentative: false, status: 'ACTIVE', phone: '3000000000',
});
const P1 = person('p1', 'Paciente', '000012345');
const P2 = person('p2', 'Segundo', '000067890');

const signer = (role: string, fullName: string, status: string, over: object = {}) => ({
  id: role, role, fullName, documentType: role === 'PATIENT' ? 'CC' : null, documentNumber: role === 'PATIENT' ? '000012345' : null,
  relationship: null, required: true, position: 1, status, decidedAt: null, userId: null, representation: null, ...over,
});
const row = (id: string, status: string, templateName: string, templateCode: string, over: object = {}) => ({
  id, status, templateName, templateCode, versionNo: 1, createdAt: '2026-12-01T15:00:00Z', issuedAt: status === 'BORRADOR' ? null : '2026-12-02T15:00:00Z',
  completedAt: status === 'FIRMADO' ? '2026-12-03T15:00:00Z' : null, documentSetId: null, participants: [], ...over,
});
const ROWS = [
  row('d0', 'BORRADOR', 'Consentimiento de prótesis', 'A'),
  row('d1', 'PENDIENTE_FIRMA', 'Consentimiento de extracción', 'A', {
    participants: [signer('PATIENT', 'Paciente Ficticio', 'SIGNED'), signer('DENTIST', 'Usuario de prueba', 'PENDING'), signer('WITNESS', 'Testigo', 'PENDING', { required: false })],
  }),
  row('d3', 'FIRMADO', 'Autorización de fotografías', 'B'),
  row('d6', 'ANULADO', 'Formulario ficticio', 'C', { annulledAt: '2026-12-05T15:00:00Z' }),
];
const template = (id: string, code: string, name: string, docClass: string, over: object = {}) => ({
  id, code, name, docClass, active: true, currentVersionId: 'v' + id, currentVersionNo: 1, approvedAt: '2026-11-01T15:00:00Z', latestVersionId: 'v' + id,
  latestVersionNo: 1, latestStatus: 'CURRENT', linkScope: 'PATIENT', itemRequired: false, ...over,
});
const CATALOG = [
  template('t1', 'A', 'Consentimiento de prótesis', 'PROCEDURE_CONSENT'),
  template('t2', 'B', 'Autorización de fotografías', 'COMPLEMENTARY_AUTH', { active: false }),
  template('t3', 'C', 'Formulario ficticio', 'HISTORY_FORM', { currentVersionId: null, currentVersionNo: null, approvedAt: null, latestStatus: 'DRAFT' }),
];
const full = (id: string, over: object = {}) => ({
  ...ROWS.find((d) => d.id === id)!, patientId: 'p1', templateId: 't2', encounterId: null, treatmentItemId: null, annulReason: null,
  unsignedPdfSha256: 'b'.repeat(64), finalPdfSha256: null, fieldValues: {}, events: [], decisions: [], sessionEntries: [], fields: [],
  participants: [signer('PATIENT', 'Paciente Ficticio', id === 'd3' ? 'SIGNED' : 'PENDING')], ...over,
});
const SIGNED = full('d3', { finalPdfSha256: 'a'.repeat(64) });
const DRAFT = full('d0', {
  templateId: 't1', unsignedPdfSha256: null,
  fields: [{ key: 'obs', label: 'Observaciones', type: 'TEXT', required: true, source: 'MANUAL', options: null }],
});
const NO_APPROVAL = {
  state: 'NOT_REQUIRED', required: false, message: '', canDecide: false, blockers: [], checklist: [], automaticChecks: [], current: null, integrityOk: true,
  changed: [], clinicTimeZone: 'America/Bogota', signingEnabled: true,
};
const PDF = new Blob(['ficticio'], { type: 'application/pdf' });
const PDF_URL = '/api/patient-documents/d3/pdf';
const fail = (status: number, detail?: string) => (r: TestRequest) => r.flush(r.request.responseType === 'blob' ? new Blob(['{}']) : detail ? { detail } : {}, { status, statusText: 'x' });

describe('Documentos: rediseño R5.2', () => {
  let app: FullApp;
  let live: Set<string>;
  let opened: ReturnType<typeof vi.fn>;
  let saved: string[];

  const text = (selector = 'main') => (app.el.querySelector(selector)?.textContent ?? '').replace(/\s+/g, ' ').trim();
  const rows = () => Array.from(app.el.querySelectorAll('.list .row'));
  const names = () => rows().map((r) => r.querySelector('a')!.textContent!.trim());
  const has = (label: string) => Array.from(app.el.querySelectorAll('main a, main button')).some((b) => b.textContent!.replace(/\s+/g, ' ').trim() === label);
  const viewer = () => app.el.querySelector('[data-testid="pdf-viewer"] iframe');
  const choose = async (id: string, value: string) => {
    const s = app.field<HTMLSelectElement>(id);
    s.value = value;
    s.dispatchEvent(new Event('change'));
    await app.settle();
  };

  function replies(over: Record<string, unknown> = {}): Record<string, unknown> {
    const docs: Record<string, unknown> = {};
    for (const d of [DRAFT, full('d1'), SIGNED, full('d6', { annulReason: 'Motivo ficticio' })]) {
      docs[`/api/patient-documents/${d.id}`] = d;
      docs[`/api/patient-documents/${d.id}/approval`] = NO_APPROVAL;
      docs[`/api/patient-documents/${d.id}/clinical-values`] = { applies: false, ready: false, missing: [], values: [], snapshot: null };
    }
    return {
      '/api/patients/p1': P1, '/api/patients/p2': P2, '/api/document-templates': CATALOG,
      '/api/patient-documents': (r: TestRequest) => r.flush(r.request.params.get('patientId') === 'p1' ? ROWS : []),
      ...docs, ...over,
    };
  }
  async function open(url: string, permissions = DENTIST, over: Record<string, unknown> = {}): Promise<void> {
    app = new FullApp(replies(over));
    await app.open(permissions, url);
  }
  const LIST = '/pacientes/p1/documentos';

  // La primera carga de las pantallas es lenta y no forma parte de lo que se mide.
  beforeAll(() => Promise.all([
    import('../shell/layout/shell.component'), import('./patient/patient-documents.page'), import('./patient/document-detail.page'),
    import('./patient/new-document.page'), import('./templates/catalog.page'), import('./templates/template-detail.page'),
  ]), 60_000);

  beforeEach(() => {
    live = new Set();
    saved = [];
    let n = 0;
    opened = vi.fn();
    vi.stubGlobal('scrollTo', () => undefined);
    vi.stubGlobal('open', opened);
    vi.stubGlobal('URL', Object.assign(URL, {
      createObjectURL: () => { const u = `blob:ficticio-${++n}`; live.add(u); return u; },
      revokeObjectURL: (u: string) => live.delete(u),
    }));
    const click = HTMLAnchorElement.prototype.click;
    vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(function (this: HTMLAnchorElement) {
      if (this.download) {
        saved.push(this.download);
      } else {
        click.call(this);
      }
    });
    localStorage.clear();
    sessionStorage.clear();
  });
  afterEach(() => {
    vi.restoreAllMocks();
    vi.unstubAllGlobals();
  });

  describe('lista', () => {
    it('identifica al paciente sin exponer su documento completo ni su teléfono', async () => {
      await open(LIST);
      expect(text('app-document-patient')).toBe('Paciente: Paciente Ficticio · CC terminado en 345 · 36 años');
      expect(text()).not.toContain('000012345');
      expect(text()).not.toContain('3000000000');
      expect(app.el.querySelectorAll('h1').length).toBe(1);
    });

    it('cada fila muestra nombre, tipo, fecha y estado, agrupada por lo que falta hacer', async () => {
      await open(LIST);
      expect(Array.from(app.el.querySelectorAll('.list h2')).map((h) => h.textContent)).toEqual(['Por completar (2)', 'Firmados (1)', 'Sin vigencia (1)']);
      const signed = rows()[2].textContent!.replace(/\s+/g, ' ');
      expect(signed).toContain('Autorización de fotografías');
      expect(signed).toContain('Autorización complementaria');
      expect(signed).toContain('Firmado el 03/12/2026');
      expect(rows()[2].querySelector('sn-status-badge')!.textContent).toContain('Firmado');
      expect(rows()[2].querySelector('sn-status-badge sn-icon, sn-status-badge svg')).not.toBeNull();
      expect(rows()[3].textContent).toContain('Anulado el 05/12/2026');
      expect(rows()[2].querySelector('a')!.getAttribute('href')).toMatch(/\/pacientes\/p1\/documentos\/d3$/);
    });

    it('en un documento abierto dice qué firma obligatoria falta, sin contar las opcionales', async () => {
      await open(LIST);
      expect(rows()[1].textContent).toContain('Falta la firma: odontólogo');
      expect(rows()[1].textContent).not.toContain('testigo');
    });

    it('busca sin distinguir tildes ni mayúsculas y no deja la búsqueda en la dirección ni en el navegador', async () => {
      await open(LIST);
      await app.type('#docs-q', 'PROTESIS');
      expect(names()).toEqual(['Consentimiento de prótesis']);
      expect(text('.summary')).toContain('1 de 4 documentos');
      const stored = JSON.stringify([{ ...localStorage }, { ...sessionStorage }, document.cookie, window.name, history.state, location.href]);
      expect(stored).not.toContain('PROTESIS');
      expect(stored).not.toContain('Ficticio');
    });

    it('filtra por estado y tipo con los valores presentes, los muestra aplicados y los limpia', async () => {
      await open(LIST);
      expect(Array.from(app.field<HTMLSelectElement>('#docs-status').options).map((o) => o.text.trim())).toEqual(['Todos', 'Borrador', 'Pendiente de firma', 'Firmado', 'Anulado']);
      await choose('#docs-status', 'FIRMADO');
      expect(names()).toEqual(['Autorización de fotografías']);
      expect(text('.summary')).toContain('1 de 4 documentos · Firmado');
      await app.press('Quitar filtros');
      expect(rows().length).toBe(4);
      await choose('#docs-type', 'PROCEDURE_CONSENT');
      expect(names()).toEqual(['Consentimiento de prótesis', 'Consentimiento de extracción']);
    });

    it('sin coincidencias lo distingue de la lista vacía y permite quitar los filtros', async () => {
      await open(LIST);
      await app.type('#docs-q', 'zzz');
      expect(text()).toContain('Ningún documento coincide con la búsqueda.');
      expect(text()).not.toContain('Aún no hay documentos');
      await app.press('Quitar búsqueda y filtros');
      expect(rows().length).toBe(4);
      expect(app.field<HTMLInputElement>('#docs-q').value).toBe('');
    });

    it('sin documentos lo explica y solo ofrece crear a quien puede', async () => {
      await open(LIST, READER, { '/api/patient-documents': [] });
      expect(text()).toContain('Aún no hay documentos para este paciente.');
      expect(has('Crear documento') || has('Nuevo documento')).toBe(false);
      expect(app.el.querySelector('sn-filter-bar')).toBeNull();
    });

    it('un error de carga no se confunde con una lista vacía y se puede reintentar', async () => {
      await open(LIST, DENTIST, { '/api/patient-documents': fail(500) });
      expect(text()).not.toContain('Aún no hay documentos');
      app.replies['/api/patient-documents'] = ROWS;
      await app.press('Reintentar');
      expect(rows().length).toBe(4);
    });

    it('sin permiso para el catálogo no lo pide ni ofrece el filtro de tipo', async () => {
      await open(LIST, READER, { '/api/document-templates': () => { throw new Error('no debía pedirse'); } });
      expect(rows().length).toBe(4);
      expect(app.el.querySelector('#docs-type')).toBeNull();
      expect(has('Nuevo documento')).toBe(false);
    });

    it('si fallan el catálogo o la ficha, la lista sigue disponible y se avisa que falta el paciente', async () => {
      await open(LIST, DENTIST, { '/api/document-templates': fail(500), '/api/patients/p1': fail(500), '/api/patient-documents': [ROWS[0]] });
      expect(rows().length).toBe(1);
      expect(text('app-document-patient')).toContain('No se pudo identificar al paciente.');
      app.replies['/api/patients/p1'] = P1;
      await app.press('Reintentar');
      expect(text('app-document-patient')).toContain('Paciente Ficticio');
    });

    it('al pasar a otro paciente no queda nada del anterior, aunque su respuesta llegue tarde', async () => {
      const late: TestRequest[] = [];
      await open(LIST, DENTIST, { '/api/patients/p1': (r: TestRequest) => late.push(r), '/api/patient-documents': (r: TestRequest) => (r.request.params.get('patientId') === 'p1' ? late.push(r) : r.flush([])) });
      await app.router.navigateByUrl('/pacientes/p2/documentos');
      await app.settle();
      expect(late.length).toBe(2);
      expect(late.every((r) => r.cancelled)).toBe(true);
      expect(text('app-document-patient')).toContain('Segundo Ficticio');
      expect(rows().length).toBe(0);
    });

    const others: [string, string[]][] = [['ADMIN', ['patient:read', 'template:manage']], ['ASSISTANT', ['patient:read', 'patient:write']]];
    it.each(others)('%s sin permisos de documentos no entra ni consulta nada', async (_r, permissions) => {
      await open(LIST, permissions);
      expect(app.router.url).toMatch(/^\/sin-acceso/);
      app.http.expectNone((r) => r.url.startsWith('/api/patient-documents'));
    });
  });

  describe('detalle', () => {
    it('el encabezado reúne documento, paciente, tipo, estado y fecha', async () => {
      await open(LIST + '/d3');
      expect(text('.head h1')).toBe('Autorización de fotografías');
      expect(text('.head')).toContain('Paciente Ficticio · CC terminado en 345');
      expect(text('.head sn-status-badge')).toContain('Firmado');
      expect(text('.head__meta')).toBe('Autorización complementaria · Firmado el 03/12/2026 · Versión 1');
      expect(text()).not.toContain('000012345');
    });

    it('nombra al paciente del documento aunque la dirección indique otro', async () => {
      await open('/pacientes/p2/documentos/d3');
      expect(text('.head')).toContain('Paciente Ficticio');
      expect(text('.head')).not.toContain('Segundo');
      expect(app.button('Volver a los documentos').getAttribute('href')).toMatch(/\/pacientes\/p1\/documentos$/);
    });

    it('vuelve a la lista del paciente', async () => {
      await open(LIST + '/d3');
      await app.press('Volver a los documentos');
      expect(app.router.url).toBe(LIST);
    });

    it('las acciones dependen del estado y del permiso', async () => {
      await open(LIST + '/d3');
      expect([has('Descargar PDF firmado'), has('Ver documento'), has('Anular documento'), has('Emitir documento'), has('Firmar en persona')]).toEqual([true, true, true, false, false]);
      await app.router.navigateByUrl(LIST + '/d0');
      await app.settle();
      expect([has('Descargar PDF firmado'), has('Ver documento'), has('Guardar borrador'), has('Emitir documento')]).toEqual([false, false, true, true]);
      await app.router.navigateByUrl(LIST + '/d6');
      await app.settle();
      expect(text()).toContain('Documento anulado. Motivo: Motivo ficticio');
      expect(has('Anular documento')).toBe(false);
    });

    it('solo con lectura consulta y descarga, pero no modifica', async () => {
      await open(LIST + '/d3', READER);
      expect([has('Descargar PDF firmado'), has('Ver documento'), has('Anular documento'), has('Registrar sesión'), has('Revocar autorización')]).toEqual([true, true, false, false, false]);
    });

    it('al pasar a otro documento descarta la respuesta del anterior', async () => {
      let late!: TestRequest;
      await open(LIST + '/d1', DENTIST, { '/api/patient-documents/d1': (r: TestRequest) => (late = r) });
      await app.router.navigateByUrl(LIST + '/d3');
      await app.settle();
      late.flush(full('d1'));
      await app.settle();
      expect(text('.head h1')).toBe('Autorización de fotografías');
    });

    const failures: [number, string | undefined][] = [[403, undefined], [404, 'El documento no existe.'], [500, undefined]];
    it.each(failures)('error %s: lo explica sin mostrar datos y permite volver', async (status, detail) => {
      await open(LIST + '/d3', DENTIST, { '/api/patient-documents/d3': fail(status, detail) });
      expect(app.el.querySelector('main [role="alert"]')!.textContent).toContain(detail ?? '');
      expect(text()).not.toContain('Ficticio');
      expect(text()).toContain('Volver a los documentos');
      expect(has('Descargar PDF firmado')).toBe(false);
    });
  });

  describe('PDF y descarga', () => {
    const pdfRequest = () => app.http.expectOne((r) => r.url === PDF_URL);

    it('«Ver documento» lo muestra dentro de la aplicación como consulta y no descarga nada', async () => {
      await open(LIST + '/d3');
      await app.press('Ver documento');
      expect(text('[data-testid="view-document"]')).toBe('Abriendo…');
      const r = pdfRequest();
      expect(r.request.params.get('file')).toBe('final');
      expect(r.request.params.get('disposition')).toBe('inline');
      r.flush(PDF);
      await app.settle();
      expect(viewer()).not.toBeNull();
      expect(opened).not.toHaveBeenCalled();
      expect(app.el.querySelector('main [target="_blank"]')).toBeNull();
      expect(saved).toEqual([]);
      app.el.querySelector<HTMLButtonElement>('[role="dialog"] [aria-label="Cerrar"]')!.click();
      await app.settle();
      expect(live.size).toBe(0);
    });

    const locks: [string, () => void][] = [
      ['inactividad', () => {
        vi.spyOn(Date, 'now').mockReturnValue(Date.now() + IDLE_MS);
        window.dispatchEvent(new Event('pageshow'));
      }],
      ['otra pestaña', () => {
        localStorage.setItem(LOCK_KEY, 'inactividad');
        window.dispatchEvent(new StorageEvent('storage', { key: LOCK_KEY, newValue: 'inactividad' }));
      }],
      ['401', () => TestBed.inject(SessionLock).expire()],
    ];
    it.each(locks)('bloqueo por %s: retira el visor y los datos, y revoca la URL', async (_n, lock) => {
      await open(LIST + '/d3');
      await app.press('Ver documento');
      pdfRequest().flush(PDF);
      await app.settle();
      expect(live.size).toBe(1);
      lock();
      app.fixture.detectChanges();
      expect(app.el.querySelector('iframe, [role="dialog"]')).toBeNull();
      expect(app.el.textContent).not.toContain('Ficticio');
      expect(live.size).toBe(0);
    });

    it('una respuesta que llega al salir de la pantalla no abre el visor', async () => {
      await open(LIST + '/d3');
      await app.press('Ver documento');
      const r = pdfRequest();
      await app.press('Volver a los documentos');
      expect(r.cancelled).toBe(true);
      expect(live.size).toBe(0);
    });

    it('si no se puede abrir, avisa y permite volver a intentarlo', async () => {
      await open(LIST + '/d3');
      await app.press('Ver documento');
      pdfRequest().flush(new Blob(['x']), { status: 500, statusText: 'x' });
      await app.settle();
      expect(viewer()).toBeNull();
      expect(text('[data-testid="action-error"]')).toContain('error en el servidor');
      expect(app.el.querySelector<HTMLButtonElement>('[data-testid="view-document"]')!.disabled).toBe(false);
    });

    it('la descarga está en el encabezado, dice qué archivo guarda, muestra su avance y no se duplica', async () => {
      await open(LIST + '/d3');
      const button = app.el.querySelector<HTMLButtonElement>('.head [data-testid="download-final"]')!;
      expect(text('.head')).toContain('La descarga guarda «documento-firmado.pdf» en este dispositivo.');
      button.click();
      button.click();
      await app.settle();
      expect(button.textContent!.trim()).toBe('Descargando…');
      expect(button.disabled).toBe(true);
      const r = pdfRequest();
      expect(r.request.params.get('disposition')).not.toBe('inline');
      expect(app.el.querySelector('.sn-feedback sn-notice')).toBeNull();
      r.flush(PDF);
      await app.settle();
      expect(saved).toEqual(['documento-firmado.pdf']);
      expect(text('.sn-feedback [role="status"]')).toContain('Descarga lista: documento-firmado.pdf');
      expect(button.textContent!.trim()).toBe('Descargar PDF firmado');
    });

    it('una descarga fallida no anuncia éxito ni guarda nada', async () => {
      await open(LIST + '/d3');
      await app.press('Descargar PDF firmado');
      pdfRequest().flush(new Blob(['x']), { status: 403, statusText: 'x' });
      await app.settle();
      expect(saved).toEqual([]);
      expect(text('.sn-feedback [role="status"]')).toBe('');
      expect(app.el.querySelectorAll('.sn-feedback [role="alert"]').length).toBe(1);
    });

    it('sin document:read no ofrece el PDF firmado', async () => {
      await open(LIST + '/d3', ['patient:read', 'document:sign']);
      expect(has('Descargar PDF firmado')).toBe(false);
      await app.press('Ver documento');
      expect(pdfRequest().request.params.get('file')).toBe('issued');
    });
  });

  describe('confirmaciones de guardado', () => {
    async function edit(): Promise<TestRequest> {
      await open(LIST + '/d0');
      await app.type('#f-obs', 'Texto ficticio');
      await app.press('Guardar borrador');
      return app.http.expectOne((r) => r.method === 'PUT');
    }

    it('confirma una sola vez, en la zona fija, y solo cuando el servidor responde', async () => {
      const r = await edit();
      expect(app.el.querySelector('.sn-feedback sn-notice')).toBeNull();
      r.flush({ ...DRAFT, fieldValues: { obs: 'Texto ficticio' } });
      await app.settle();
      expect(app.el.querySelectorAll('.sn-feedback sn-notice').length).toBe(1);
      expect(text('.sn-feedback')).toContain('Borrador guardado.');
      expect(app.unload()).toBe(false);
      await app.press('Cerrar aviso');
      expect(app.el.querySelector('.sn-feedback sn-notice')).toBeNull();
    });

    it('si falla conserva lo escrito, no anuncia éxito y sigue protegiendo la salida', async () => {
      (await edit()).flush({}, { status: 500, statusText: 'x' });
      await app.settle();
      expect(app.field<HTMLInputElement>('#f-obs').value).toBe('Texto ficticio');
      expect(text('.sn-feedback')).not.toContain('guardado');
      expect(app.el.querySelectorAll('.sn-feedback [role="alert"]').length).toBe(1);
      app.button('Volver a los documentos').click();
      await app.settle();
      expect(app.dialogs()).toBe(1);
    });

    it('la confirmación de un borrador recién creado no se repite al volver a abrirlo', async () => {
      await open(LIST);
      await app.router.navigate(['/pacientes', 'p1', 'documentos', 'd0'], { info: { documentCreated: true } });
      await app.settle();
      expect(text('.sn-feedback')).toContain('Borrador creado.');
      expect(JSON.stringify(history.state)).not.toContain('documentCreated');
      await app.press('Volver a los documentos');
      await app.back();
      expect(app.router.url).toBe(LIST + '/d0');
      expect(text('.sn-feedback')).not.toContain('Borrador creado.');
    });
  });

  describe('plantillas', () => {
    it('identifica cada plantilla con nombre, código, tipo, estado y fecha', async () => {
      await open('/documentos');
      const items = Array.from(app.el.querySelectorAll('ul.sn-cards > li')).map((l) => l.textContent!.replace(/\s+/g, ' '));
      expect(items.length).toBe(3);
      expect(items[0]).toMatch(/Consentimiento de prótesis.*A · Consentimiento de procedimiento.*Activa.*Aprobada el 01\/11\/2026/);
      expect(items[1]).toContain('Inactiva');
      expect(items[2]).toMatch(/Ninguna.*Borrador/);
      expect(text()).toContain('Los documentos de cada paciente están en su ficha.');
    });

    it('muestra el filtro aplicado y permite quitarlo', async () => {
      await open('/documentos');
      await choose('#tpl-active', 'inactive');
      expect(text('.count')).toContain('1 de 3 plantillas · Inactivas');
      await app.press('Quitar filtros');
      expect(text('.count')).toBe('3 plantillas');
    });

    it('sin template:approve no se puede activar ni desactivar', async () => {
      await open('/documentos/t1', ['patient:read', 'template:manage'], { '/api/document-templates/t1': { ...CATALOG[0], versions: [] } });
      expect(has('Subir nueva versión')).toBe(true);
      expect(has('Desactivar plantilla')).toBe(false);
      expect(text()).toContain('Esta plantilla aún no tiene versiones.');
    });

    it('confirma el cambio de estado en la zona fija', async () => {
      const t = { ...CATALOG[0], versions: [] };
      await open('/documentos/t1', DENTIST, { '/api/document-templates/t1': t });
      await app.press('Desactivar plantilla');
      Array.from(app.el.querySelectorAll<HTMLButtonElement>('[role="dialog"] button')).find((b) => b.textContent!.trim() === 'Desactivar')!.click();
      const r = app.http.expectOne((q) => q.method !== 'GET' && q.url.startsWith('/api/document-templates/t1'));
      expect(text('.sn-feedback')).toBe('');
      r.flush({ ...t, active: false });
      await app.settle();
      expect(text('.sn-feedback')).toContain('La plantilla quedó inactiva');
      expect(app.el.querySelectorAll('.sn-feedback sn-notice').length).toBe(1);
    });
  });
});
