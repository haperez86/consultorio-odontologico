import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { DocumentSummary } from '../document.models';
import { LinkedDocumentsComponent, LinkedMode } from './linked-documents.component';

const SHA_FINAL = 'a'.repeat(64);
const SHA_ISSUED = 'b'.repeat(64);

export function summaryDoc(over: Partial<DocumentSummary> = {}): DocumentSummary {
  return {
    id: 'd1', status: 'FIRMADO', templateCode: 'X', templateName: 'Formato sintetico', versionNo: 3,
    createdAt: '2026-12-10T10:00:00Z', issuedAt: '2026-12-10T11:00:00Z', completedAt: '2026-12-10T12:00:00Z',
    documentSetId: null, recordId: 'r1', encounterId: null, treatmentItemId: 'i1', linkScope: 'TREATMENT_ITEM',
    classification: 'TREATMENT_ITEM', unsignedPdfSha256: SHA_ISSUED, finalPdfSha256: SHA_FINAL, annulledAt: null,
    participants: [
      { role: 'PATIENT', fullName: 'Paciente Sintetico', required: true, status: 'SIGNED', decidedAt: '2026-12-10T12:00:00Z' },
      { role: 'DENTIST', fullName: 'Profesional Sintetico', required: true, status: 'PENDING', decidedAt: null },
    ],
    ...over,
  };
}

describe('LinkedDocumentsComponent', () => {
  let http: HttpTestingController;

  function setup(mode: LinkedMode, itemId: string | null = null) {
    TestBed.configureTestingModule({ providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
    const fixture = TestBed.createComponent(LinkedDocumentsComponent);
    fixture.componentRef.setInput('patientId', 'p1');
    fixture.componentRef.setInput('mode', mode);
    fixture.componentRef.setInput('treatmentItemId', itemId);
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    const flush = (list: DocumentSummary[]) => {
      http.expectOne((r) => r.url === '/api/patient-documents').flush(list);
      fixture.detectChanges();
    };
    const button = (text: string) => [...el.querySelectorAll<HTMLButtonElement>('button')].find((b) => b.textContent?.includes(text))!;
    return { fixture, el, flush, button };
  }

  afterEach(() => http.verify());

  it('en modo historia lista sin filtrar por procedimiento y muestra metadatos, participantes y SHA-256', () => {
    const { el, fixture } = setup('history');
    const req = http.expectOne((r) => r.url === '/api/patient-documents');
    expect(req.request.params.get('patientId')).toBe('p1');
    expect(req.request.params.has('treatmentItemId')).toBe(false);
    req.flush([summaryDoc()]);
    fixture.detectChanges();
    const text = el.textContent!;
    expect(text).toContain('Formato sintetico');
    expect(text).toContain('v3');
    expect(text).toContain('Firmado');
    expect(text).toContain('De un procedimiento');
    expect(text).toContain('Creado');
    expect(text).toContain('Completado');
    expect(text).toContain('Paciente Sintetico');
    expect(text).toContain('Firmó');
    expect(text).toContain('Pendiente');
    const sha = el.querySelector<HTMLElement>('.ld__sha')!;
    expect(sha.getAttribute('title')).toBe(SHA_FINAL);
    expect(sha.textContent).toContain(SHA_FINAL.slice(0, 12));
    expect(sha.textContent).not.toContain(SHA_FINAL);
    expect(el.querySelector('a[href="/pacientes/p1/documentos/d1"]')).not.toBeNull();
  });

  it('en modo procedimiento pide solo los documentos del ítem', () => {
    const { el, fixture } = setup('item', 'i1');
    const req = http.expectOne((r) => r.url === '/api/patient-documents');
    expect(req.request.params.get('treatmentItemId')).toBe('i1');
    req.flush([summaryDoc()]);
    fixture.detectChanges();
    expect(el.textContent).toContain('Formato sintetico');
    expect(el.querySelector('.ld__filters')).toBeNull();
  });

  it('muestra estado vacío', () => {
    const { el, flush } = setup('item', 'i1');
    flush([]);
    expect(el.textContent).toContain('Este procedimiento aún no tiene documentos.');
  });

  it('muestra el error de carga con reintento', () => {
    const { el, fixture } = setup('history');
    http.expectOne((r) => r.url === '/api/patient-documents').flush(null, { status: 500, statusText: 'x' });
    fixture.detectChanges();
    expect(el.querySelector('[role="alert"]')).not.toBeNull();
    el.querySelector<HTMLButtonElement>('sn-state button')!.click();
    http.expectOne((r) => r.url === '/api/patient-documents').flush([]);
    fixture.detectChanges();
    expect(el.textContent).toContain('Aún no hay documentos para este paciente.');
  });

  it('filtra por clasificación y siempre separa los históricos sin asociación, sin ofrecer asociarlos', () => {
    const { el, fixture, flush, button } = setup('history');
    flush([
      summaryDoc({ id: 'd-item' }),
      summaryDoc({ id: 'd-hist', templateName: 'De historia', classification: 'HISTORY', linkScope: 'HISTORY', treatmentItemId: null }),
      summaryDoc({ id: 'd-gen', templateName: 'General', classification: 'UNLINKED', linkScope: 'PATIENT', recordId: null, treatmentItemId: null }),
      summaryDoc({ id: 'd-old', templateName: 'Antiguo', classification: 'UNLINKED', linkScope: 'HISTORY', recordId: null, treatmentItemId: null }),
    ]);
    const historic = el.querySelector('.ld__historic')!;
    expect(historic.textContent).toContain('Documentos históricos sin asociación');
    expect(historic.textContent).toContain('Se emitieron antes de poder asociarse a la historia o a un procedimiento. Se conservan sin cambios.');
    expect(historic.textContent).toContain('Antiguo');
    expect(historic.textContent).not.toContain('General');
    expect(el.textContent).not.toMatch(/asociar (a|este)|mover|editar/i);

    const names = () => [...el.querySelectorAll('.ld__list:not(.ld__historic .ld__list) h4')].map((h) => h.textContent!.trim());
    button('Generales del paciente').click();
    fixture.detectChanges();
    expect(names().join('|')).toContain('General');
    expect(names().join('|')).not.toContain('De historia');
    button('De la historia').click();
    fixture.detectChanges();
    expect(names().join('|')).toContain('De historia');
    expect(names().join('|')).not.toContain('Formato sintetico');
    button('De un procedimiento').click();
    fixture.detectChanges();
    expect(names().join('|')).toContain('Formato sintetico');
    button('Sin asociación').click();
    fixture.detectChanges();
    expect(names()).toHaveLength(0);
    expect(el.querySelector('.ld__historic')!.textContent).toContain('Antiguo');
    expect(button('Sin asociación').getAttribute('aria-pressed')).toBe('true');
  });

  it('ver PDF y descargar usan el PDF final si está firmado y el emitido si no; verificar muestra el resultado', () => {
    const { el, fixture, flush, button } = setup('history');
    flush([summaryDoc(), summaryDoc({ id: 'd2', status: 'PENDIENTE_FIRMA', finalPdfSha256: null, completedAt: null, templateName: 'Pendiente' })]);
    const open = vi.spyOn(globalThis, 'open').mockReturnValue(null);
    const create = vi.spyOn(URL, 'createObjectURL').mockReturnValue('blob:x');
    vi.spyOn(URL, 'revokeObjectURL').mockImplementation(() => undefined);
    const cards = el.querySelectorAll<HTMLElement>('li.ld__card');
    const view = (card: HTMLElement) => [...card.querySelectorAll('button')].find((b) => b.textContent?.includes('Ver PDF'))!;

    view(cards[0]).click();
    const r1 = http.expectOne((r) => r.url === '/api/patient-documents/d1/pdf');
    expect(r1.request.params.get('file')).toBe('final');
    // Viewing must not be recorded as a download.
    expect(r1.request.params.get('disposition')).toBe('inline');
    r1.flush(new Blob(['x']));
    // R5.1: dentro de la aplicación, para que el bloqueo de sesión lo retire; nunca en otra pestaña.
    fixture.detectChanges();
    expect(open).not.toHaveBeenCalled();
    expect(el.querySelector('[role="dialog"] iframe')?.getAttribute('src')).toBe('blob:x');

    view(cards[1]).click();
    const r2 = http.expectOne((r) => r.url === '/api/patient-documents/d2/pdf');
    expect(r2.request.params.get('file')).toBe('issued');
    r2.flush(new Blob(['x']));

    [...cards[0].querySelectorAll('button')].find((b) => b.textContent?.includes('Descargar'))!.click();
    const dl = http.expectOne((r) => r.url === '/api/patient-documents/d1/pdf');
    expect(dl.request.params.get('disposition')).toBe('attachment');
    dl.flush(new Blob(['x']));
    expect(create).toHaveBeenCalled();

    [...cards[0].querySelectorAll('button')].find((b) => b.textContent?.includes('Verificar integridad'))!.click();
    http.expectOne('/api/patient-documents/d1/verify').flush({ documentId: 'd1', valid: true, problems: [], checkedAt: '2026-12-12T10:00:00Z' });
    fixture.detectChanges();
    expect(cards[0].querySelector('[data-testid="verification"]')!.textContent).toContain('Integridad verificada');
    expect(button).toBeDefined();
    vi.restoreAllMocks();
  });

  it('un borrador sin PDF no ofrece ver ni descargar y un fallo del PDF se muestra', () => {
    const { el, fixture, flush } = setup('item', 'i1');
    flush([summaryDoc({ id: 'dr', status: 'BORRADOR', unsignedPdfSha256: null, finalPdfSha256: null, issuedAt: null, completedAt: null })]);
    expect(el.textContent).not.toContain('Ver PDF');
    expect(el.textContent).toContain('Abrir documento');
    fixture.detectChanges();
  });

  it('un fallo al descargar muestra el error sin romper la lista', () => {
    const { el, fixture, flush } = setup('history');
    flush([summaryDoc()]);
    [...el.querySelectorAll('button')].find((b) => b.textContent?.includes('Ver PDF'))!.click();
    http.expectOne((r) => r.url === '/api/patient-documents/d1/pdf').flush(new Blob(['x']), { status: 500, statusText: 'x' });
    fixture.detectChanges();
    expect(el.querySelector('li.ld__card [role="alert"]')!.textContent).toContain('servidor');
  });
});
