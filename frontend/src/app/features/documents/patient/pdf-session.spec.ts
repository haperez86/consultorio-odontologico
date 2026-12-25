import { TestRequest } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { LOCK_KEY } from '../../../core/auth/browser-store';
import { SessionLock } from '../../../core/auth/session-lock.service';
import { IDLE_MS } from '../../../core/auth/user-activity.service';
import { FullApp } from '../../../core/navigation/testing';
import { PATIENT, summary } from '../../clinical/core/clinical-fixtures';

const DENTIST = ['patient:read', 'clinical:read', 'clinical:write', 'document:read', 'document:issue'];
const SUMMARY_DOC = {
  id: 'd1', status: 'FIRMADO', templateCode: 'X', templateName: 'Formato ficticio', versionNo: 1, createdAt: '2026-12-12T10:00:00Z',
  issuedAt: '2026-12-12T10:00:00Z', completedAt: '2026-12-12T10:00:00Z', documentSetId: null, classification: 'HISTORY', linkScope: 'HISTORY',
  finalPdfSha256: 'a'.repeat(64), unsignedPdfSha256: 'b'.repeat(64), participants: [],
};
const DRAFT = {
  id: 'd2', patientId: 'p1', status: 'BORRADOR', templateId: 't1', templateCode: 'X', templateName: 'Borrador ficticio', versionNo: 1,
  createdAt: '2026-12-12T10:00:00Z', fieldValues: {}, participants: [], events: [], decisions: [], sessionEntries: [], fields: [],
};
const PDF = new Blob(['ficticio'], { type: 'application/pdf' });
const PDF_URL = '/api/patient-documents/d1/pdf';

describe('PDF clínicos y cierre de sesión', () => {
  let app: FullApp;
  let live: Set<string>;
  let opened: ReturnType<typeof vi.fn>;

  const viewer = () => app.el.querySelector('[data-testid="pdf-viewer"] iframe');

  async function documents(): Promise<void> {
    app = new FullApp({
      '/api/patients/p1': PATIENT,
      '/api/patients/p1/clinical-record': summary(),
      '/api/patient-documents': [SUMMARY_DOC],
      '/api/patient-documents/d2': DRAFT,
      '/api/patient-documents/d2/clinical-values': { applies: false, ready: false, missing: [], values: [], snapshot: null },
    });
    await app.open(DENTIST, '/pacientes/p1/historia');
    await app.press('Documentos');
    app.el.querySelector<HTMLButtonElement>('#tab-documentos')!.click();
    await app.settle();
  }
  async function request(): Promise<TestRequest> {
    await app.press('Ver PDF');
    return app.http.expectOne((r) => r.url === PDF_URL);
  }
  async function openViewer(): Promise<void> {
    (await request()).flush(PDF);
    await app.settle();
    expect(viewer()).not.toBeNull();
    expect(live.size).toBe(1);
  }
  function expectHidden(): void {
    app.fixture.detectChanges();
    expect(app.el.querySelector('iframe, [role="dialog"], app-clinical-record-page')).toBeNull();
    expect(live.size).toBe(0);
    expect(app.el.textContent).not.toContain('Formato ficticio');
  }

  // La primera carga de las pantallas es lenta y no forma parte de lo que se mide.
  beforeAll(() => Promise.all([import('../../shell/layout/shell.component'), import('../../clinical/core/clinical-record.page')]), 60_000);

  beforeEach(() => {
    live = new Set();
    let n = 0;
    opened = vi.fn();
    vi.stubGlobal('scrollTo', () => undefined);
    vi.stubGlobal('open', opened);
    vi.stubGlobal('URL', Object.assign(URL, {
      createObjectURL: () => { const u = `blob:ficticio-${++n}`; live.add(u); return u; },
      revokeObjectURL: (u: string) => live.delete(u),
    }));
    localStorage.clear();
    sessionStorage.clear();
  });
  afterEach(() => {
    vi.restoreAllMocks();
    vi.unstubAllGlobals();
  });

  it('se abre dentro de la aplicación, como consulta, y al cerrarlo se revoca su URL', async () => {
    await documents();
    const r = await request();
    expect(r.request.params.get('disposition')).toBe('inline');
    r.flush(PDF);
    await app.settle();
    expect(viewer()).not.toBeNull();
    expect(opened).not.toHaveBeenCalled();
    app.el.querySelector<HTMLButtonElement>('[role="dialog"] [aria-label="Cerrar"]')!.click();
    await app.settle();
    expect(viewer()).toBeNull();
    expect(live.size).toBe(0);
  });

  const locks: [string, () => void | Promise<void>][] = [
    ['cierre de sesión desde el menú', async () => {
      app.el.querySelector<HTMLButtonElement>('.usermenu__toggle')!.click();
      await app.settle();
      app.button('Cerrar sesión').click();
    }],
    ['inactividad', () => {
      const now = Date.now();
      vi.spyOn(Date, 'now').mockReturnValue(now + IDLE_MS);
      window.dispatchEvent(new Event('pageshow'));
    }],
    ['bloqueo iniciado en otra pestaña', () => {
      localStorage.setItem(LOCK_KEY, 'inactividad');
      window.dispatchEvent(new StorageEvent('storage', { key: LOCK_KEY, newValue: 'inactividad' }));
    }],
    ['401 de otra petición', () => {
      TestBed.inject(SessionLock).expire();
    }],
  ];
  it.each(locks)('%s: el PDF desaparece, se revoca su URL y Atrás o Adelante no lo recuperan', async (_n, lock) => {
    await documents();
    await openViewer();
    await lock();
    expectHidden();
    await app.settle();
    await app.settle();
    expect(app.router.url).toMatch(/^\/login/);
    await app.back();
    expectHidden();
    await app.forward();
    expectHidden();
    await app.router.navigateByUrl('/pacientes/p1/historia');
    await app.settle();
    expect(app.router.url).toMatch(/^\/login/);
    expectHidden();
    app.http.expectNone((r) => r.url === PDF_URL);
  });

  it('401 al pedir el PDF: cierra la sesión y no se abre nada', async () => {
    await documents();
    (await request()).flush(new Blob(['{}']), { status: 401, statusText: 'Unauthorized' });
    await app.settle();
    expectHidden();
    expect(app.router.url).toMatch(/^\/login/);
  });

  it('una respuesta pendiente se cancela con el bloqueo y no muestra el documento', async () => {
    await documents();
    const r = await request();
    TestBed.inject(SessionLock).expire();
    expect(r.cancelled).toBe(true);
    await app.settle();
    expectHidden();
  });

  it('una respuesta pendiente se cancela al salir de la pantalla', async () => {
    await documents();
    const r = await request();
    await app.router.navigateByUrl('/sin-acceso');
    await app.settle();
    expect(r.cancelled).toBe(true);
    expect(viewer()).toBeNull();
    expect(live.size).toBe(0);
  });

  it('si el PDF no se puede cargar muestra el error y permite reintentar', async () => {
    await documents();
    (await request()).flush(new Blob(['x']), { status: 500, statusText: 'x' });
    await app.settle();
    expect(viewer()).toBeNull();
    expect(app.el.querySelector('.ld__card [role="alert"]')!.textContent).toBeTruthy();
    await openViewer();
  });

  it('la vista previa de un borrador también se muestra dentro y se retira con el bloqueo', async () => {
    await documents();
    await app.router.navigateByUrl('/pacientes/p1/documentos/d2');
    await app.settle();
    await app.press('Ver vista previa (PDF)');
    app.http.expectOne('/api/patient-documents/d2/preview').flush(PDF);
    await app.settle();
    expect(viewer()).not.toBeNull();
    expect(opened).not.toHaveBeenCalled();
    TestBed.inject(SessionLock).expire();
    expectHidden();
  });

  it('no deja rastro del documento en el navegador ni en la dirección', async () => {
    await documents();
    await openViewer();
    const stored = JSON.stringify([{ ...localStorage }, { ...sessionStorage }, document.cookie, window.name, history.state, location.href]);
    for (const secret of ['blob:', 'Formato ficticio', 'd1', PATIENT.firstName, PATIENT.documentNumber]) {
      expect(stored).not.toContain(secret);
    }
  });
});
