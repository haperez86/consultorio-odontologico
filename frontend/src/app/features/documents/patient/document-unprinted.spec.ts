import { FullApp } from '../../../core/navigation/testing';

const DOC = '/api/patient-documents/d1';
const field = (key: string, label: string, printed: boolean) => ({ key, label, type: 'TEXT', required: false, source: 'MANUAL', options: null, printed });
const draft = {
  id: 'd1', patientId: 'p1', status: 'BORRADOR', templateId: 't1', templateCode: 'X', templateName: 'Formato ficticio', versionNo: 1,
  createdAt: '2026-12-12T10:00:00Z', fieldValues: { diag: 'Dato ficticio', ok: 'Impreso' }, participants: [], events: [], decisions: [], sessionEntries: [],
  fields: [field('diag', 'Diagnóstico ficticio', false), field('ok', 'Dato impreso', true), field('empty', 'Sin llenar', false)],
  selections: [],
};

describe('Datos capturados que el formato no imprime', () => {
  beforeAll(() => Promise.all([import('../../shell/layout/shell.component'), import('./document-detail.page')]), 60_000);
  beforeEach(() => vi.stubGlobal('scrollTo', () => undefined));
  afterEach(() => vi.unstubAllGlobals());

  it('avisa antes de emitir y en la confirmación, solo de los que tienen dato', async () => {
    const app = new FullApp({
      [DOC]: draft,
      [`${DOC}/clinical-values`]: { applies: false, ready: false, missing: [], values: [], snapshot: null },
      '/api/patient-documents': [],
    });
    await app.open(['patient:read', 'document:read', 'document:issue'], '/pacientes/p1/documentos', '/pacientes/p1/documentos/d1');
    const notice = () => app.el.querySelector('[data-testid="unprinted"]')?.textContent ?? '';

    expect(notice()).toContain('Diagnóstico ficticio');
    expect(notice()).not.toContain('Dato impreso');
    expect(notice()).not.toContain('Sin llenar');

    await app.press('Emitir documento');
    expect(app.el.querySelector('[data-testid="unprinted-confirm"]')?.textContent).toContain('Diagnóstico ficticio');
  });

  it('dice cómo imprimir el testigo, que sale del firmante y no de lo escrito', async () => {
    const app = new FullApp({
      [DOC]: { ...draft, fieldValues: { witness_name: 'Testigo ficticio' }, fields: [field('witness_name', 'Nombre', false)] },
      [`${DOC}/clinical-values`]: { applies: false, ready: false, missing: [], values: [], snapshot: null },
      '/api/patient-documents': [],
    });
    await app.open(['patient:read', 'document:read', 'document:issue'], '/pacientes/p1/documentos', '/pacientes/p1/documentos/d1');
    const notice = () => app.el.querySelector('[data-testid="witness-note"]')?.textContent ?? '';

    expect(notice()).toContain('Incluir testigo');
    expect(app.el.querySelector('[data-testid="unprinted"]')).toBeNull();

    await app.press('Emitir documento');
    expect(app.el.querySelector('[data-testid="witness-note-confirm"]')?.textContent).toContain('Incluir testigo');
  });
});
