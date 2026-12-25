import { TestBed } from '@angular/core/testing';
import { ApprovalView, PatientDocument, TrailEntry } from '../document.models';
import { DocumentApprovalComponent } from './document-approval.component';

const KEYS = Array.from({ length: 12 }, (_, i) => ({ key: `K${i + 1}`, label: `Confirmación ${i + 1}` }));

function entry(over: Partial<TrailEntry>): TrailEntry {
  return {
    id: 1, type: 'DOCUMENT_REVIEW_REQUESTED', outcome: 'SUCCESS', occurredAt: '2026-12-15T15:00:00Z', actorUserId: null,
    actorName: null, reason: null, checklist: {}, evidence: {}, ...over,
  };
}

function view(over: Partial<ApprovalView> = {}): ApprovalView {
  return {
    state: 'PENDING_REVIEW', required: true, message: 'Pendiente de revisión del odontólogo.', canDecide: true, blockers: [],
    checklist: KEYS, automaticChecks: [{ code: 'PDF_OK', label: 'El PDF es verificable', passed: true, detail: 'Huella coincide' }],
    current: null, integrityOk: true, changed: [], clinicTimeZone: 'America/Bogota', signingEnabled: false, ...over,
  };
}

const DOC = {
  id: 'd1', templateName: 'Formato sintetico', versionNo: 3,
  participants: [
    { id: 'a', role: 'PATIENT', fullName: 'Paciente Sintetico' },
    { id: 'b', role: 'DENTIST', fullName: 'Odontologa Sintetica' },
  ],
} as unknown as PatientDocument;

describe('DocumentApprovalComponent', () => {
  beforeEach(() => {
    (URL as unknown as { createObjectURL: () => string }).createObjectURL = () => 'blob:test';
    (URL as unknown as { revokeObjectURL: () => void }).revokeObjectURL = () => undefined;
  });

  function open(approval: ApprovalView, extra: { history?: TrailEntry[] | null; canIssue?: boolean } = {}) {
    TestBed.configureTestingModule({});
    const fixture = TestBed.createComponent(DocumentApprovalComponent);
    fixture.componentRef.setInput('doc', DOC);
    fixture.componentRef.setInput('approval', approval);
    fixture.componentRef.setInput('canIssue', extra.canIssue ?? true);
    fixture.componentRef.setInput('pdf', new Blob(['x'], { type: 'application/pdf' }));
    if (extra.history !== undefined) {
      fixture.componentRef.setInput('history', extra.history);
    }
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    const btn = (testid: string) => el.querySelector<HTMLButtonElement>(`[data-testid="${testid}"]`)!;
    const boxes = () => Array.from(el.querySelectorAll<HTMLInputElement>('[data-testid="checklist"] input[type="checkbox"]'));
    return { fixture, el, btn, boxes };
  }

  it('lista las 12 casillas sin marcar, separadas de las validaciones automáticas de solo lectura', () => {
    const { el, boxes } = open(view());
    expect(boxes().length).toBe(12);
    expect(boxes().every((b) => !b.checked)).toBe(true);
    expect(el.querySelector('[data-testid="automatic-checks"] input')).toBeNull();
    expect(el.querySelector('[data-testid="automatic-checks"]')!.textContent).toContain('El PDF es verificable');
    expect(el.querySelector('[data-testid="automatic-checks"]')!.textContent).toContain('Cumple');
    expect(el.querySelector('[data-testid="approval-pdf"] iframe')).not.toBeNull();
    expect(el.querySelector('a[target="_blank"]')).toBeNull();
    expect(el.textContent).toContain('Odontologa Sintetica');
    expect(el.textContent).toContain('Pendiente de revisión');
  });

  it('«Aprobar para firma» queda deshabilitado hasta marcar las 12 y se explica por qué', () => {
    const { fixture, el, btn, boxes } = open(view());
    expect(btn('approve').disabled).toBe(true);
    expect(el.querySelector('[data-testid="approval-why"]')!.textContent).toContain('0 de 12');
    boxes().slice(0, 11).forEach((b) => b.click());
    fixture.detectChanges();
    expect(btn('approve').disabled).toBe(true);
    boxes()[11].click();
    fixture.detectChanges();
    expect(btn('approve').disabled).toBe(false);
  });

  it('una validación automática fallida o canDecide=false bloquean la aprobación y muestran los bloqueos', () => {
    const failed = open(view({ automaticChecks: [{ code: 'X', label: 'Representante vigente', passed: false, detail: 'Vencido' }] }));
    failed.boxes().forEach((b) => b.click());
    failed.fixture.detectChanges();
    expect(failed.btn('approve').disabled).toBe(true);
    expect(failed.el.textContent).toContain('No cumple');
    expect(failed.el.textContent).toContain('validaciones automáticas');
    TestBed.resetTestingModule();

    const blocked = open(view({ canDecide: false, blockers: ['Solo el odontólogo responsable puede aprobar.'] }));
    blocked.boxes().forEach((b) => b.click());
    blocked.fixture.detectChanges();
    expect(blocked.btn('approve').disabled).toBe(true);
    expect(blocked.el.textContent).toContain('Solo el odontólogo responsable puede aprobar.');
  });

  it('aprobar emite las 12 confirmaciones en true', () => {
    const { fixture, btn, boxes } = open(view());
    const emitted: Record<string, boolean>[] = [];
    fixture.componentInstance.approved.subscribe((v) => emitted.push(v));
    boxes().forEach((b) => b.click());
    fixture.detectChanges();
    btn('approve').click();
    expect(emitted.length).toBe(1);
    expect(Object.keys(emitted[0]).length).toBe(12);
    expect(Object.values(emitted[0]).every((v) => v === true)).toBe(true);
  });

  it('devolver exige un motivo de 5 a 500 caracteres', () => {
    const { fixture, el, btn } = open(view());
    const reasons: string[] = [];
    fixture.componentInstance.returned.subscribe((r) => reasons.push(r));
    btn('return').click();
    fixture.detectChanges();
    const confirm = () => el.querySelector<HTMLButtonElement>('[data-testid="confirm-return"]')!;
    const area = () => el.querySelector<HTMLTextAreaElement>('#appr-reason')!;
    expect(confirm().disabled).toBe(true);
    area().value = 'corto';
    area().dispatchEvent(new Event('input'));
    area().value = '   ab  ';
    area().dispatchEvent(new Event('input'));
    fixture.detectChanges();
    expect(confirm().disabled).toBe(true);
    area().value = '  Falta el nombre del representante.  ';
    area().dispatchEvent(new Event('input'));
    fixture.detectChanges();
    expect(confirm().disabled).toBe(false);
    confirm().click();
    expect(reasons).toEqual(['Falta el nombre del representante.']);
  });

  it('sin document:issue no ofrece aprobar ni devolver', () => {
    const { el, boxes } = open(view(), { canIssue: false });
    expect(el.querySelector('[data-testid="approve"]')).toBeNull();
    expect(el.querySelector('[data-testid="return"]')).toBeNull();
    expect(boxes().every((b) => b.closest('fieldset')!.disabled)).toBe(true);
  });

  it('el historial lista todos los eventos, el más reciente primero, y pide la carga', () => {
    const { fixture, el, btn } = open(view());
    let requested = 0;
    fixture.componentInstance.historyRequested.subscribe(() => requested++);
    btn('show-history').click();
    fixture.detectChanges();
    expect(requested).toBe(1);
    expect(el.querySelector('[data-testid="history"]')!.textContent).toContain('Cargando historial');
    fixture.componentRef.setInput('history', [
      entry({ id: 1, type: 'DOCUMENT_REVIEW_REQUESTED', occurredAt: '2026-12-15T10:00:00Z' }),
      entry({ id: 3, type: 'DOCUMENT_APPROVED', occurredAt: '2026-12-15T12:00:00Z', actorName: 'Odontologa Sintetica' }),
      entry({ id: 2, type: 'DOCUMENT_CORRECTION_REQUESTED', occurredAt: '2026-12-15T11:00:00Z', reason: 'Falta un dato.' }),
    ]);
    fixture.detectChanges();
    const items = Array.from(el.querySelectorAll('[data-testid="history"] li')).map((li) => li.textContent ?? '');
    expect(items.length).toBe(3);
    expect(items[0]).toContain('Aprobado para firma');
    expect(items[1]).toContain('Devuelto para corrección');
    expect(items[1]).toContain('Falta un dato.');
    expect(items[2]).toContain('Revisión solicitada');
  });

  it('«Consultar aprobación» muestra responsable, fecha en la zona del consultorio y las huellas', () => {
    const current = entry({
      id: 9, type: 'DOCUMENT_APPROVED', occurredAt: '2026-12-15T15:30:00Z', actorName: 'Odontologa Sintetica',
      checklist: { K1: true }, evidence: { filledPdfSha256: 'a'.repeat(64), fieldmapSha256: 'b'.repeat(64), basePdfSha256: 'c'.repeat(64) },
    });
    const { fixture, el, btn } = open(view({ state: 'APPROVED', signingEnabled: true, current }));
    expect(btn('show-current').disabled).toBe(false);
    btn('show-current').click();
    fixture.detectChanges();
    const text = el.querySelector('[data-testid="current-detail"]')!.textContent!;
    expect(text).toContain('Odontologa Sintetica');
    expect(text).toContain('10:30');
    expect(text).toContain('a'.repeat(64));
    expect(text).toContain('b'.repeat(64));
    expect(text).toContain('c'.repeat(64));
    expect(el.querySelector('[data-testid="integrity"]')!.textContent).toContain('Integridad verificada');
    expect(el.querySelector('[data-testid="approve"]')).toBeNull();
  });

  it('INVALIDADA muestra lo que cambió y no ofrece firmar', () => {
    const { el } = open(view({ state: 'INVALIDATED', integrityOk: false, changed: ['Representantes legales', 'PDF diligenciado'], current: entry({ type: 'DOCUMENT_APPROVAL_INVALIDATED' }) }));
    const changed = el.querySelector('[data-testid="changed"]')!.textContent!;
    expect(changed).toContain('Representantes legales');
    expect(changed).toContain('PDF diligenciado');
    expect(el.querySelector('[data-testid="approval-state"]')!.textContent).toContain('Aprobación invalidada');
    expect(el.textContent).toContain('La firma permanece bloqueada');
  });

  it('devuelto para corrección muestra el motivo registrado', () => {
    const { el } = open(view({ state: 'REQUIRES_CORRECTION', current: entry({ type: 'DOCUMENT_CORRECTION_REQUESTED', reason: 'Datos del paciente incorrectos.' }) }));
    expect(el.querySelector('[data-testid="return-reason"]')!.textContent).toContain('Datos del paciente incorrectos.');
    expect(el.querySelector('[data-testid="approval-state"]')!.textContent).toContain('Requiere corrección');
  });
});
