import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { signInWith } from '../../../core/auth/testing';
import { PatientDocument, SelectionConfirm, SelectionView } from '../document.models';
import { DocumentDetailPage } from './document-detail.page';
import { DocumentSelectionsComponent } from './document-selections.component';

function group(over: Partial<SelectionView> = {}): SelectionView {
  return {
    key: 'arch', label: 'Arcada', required: true, multiple: false,
    options: [
      { code: 'UPPER', label: 'Superior', exclusive: false, otherText: false },
      { code: 'LOWER', label: 'Inferior', exclusive: false, otherText: false },
    ],
    confirmed: [], otherText: null, suggested: [], suggestionSource: null, ...over,
  };
}

const MULTI = group({
  key: 'tech', label: 'Técnica', required: false, multiple: true,
  options: [
    { code: 'A', label: 'Opción A', exclusive: false, otherText: false },
    { code: 'B', label: 'Opción B', exclusive: false, otherText: false },
    { code: 'NONE', label: 'No se consideran necesarias inicialmente', exclusive: true, otherText: false },
    { code: 'OTHER', label: 'Otro', exclusive: false, otherText: true },
  ],
});

describe('Selecciones clínicas del formato', () => {
  function mount(selections: SelectionView[], editable = true) {
    TestBed.configureTestingModule({});
    const fixture = TestBed.createComponent(DocumentSelectionsComponent);
    const sent: SelectionConfirm[] = [];
    fixture.componentInstance.confirmed.subscribe((c) => sent.push(c));
    fixture.componentRef.setInput('selections', selections);
    fixture.componentRef.setInput('editable', editable);
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    const inputs = () => Array.from(el.querySelectorAll<HTMLInputElement>('.sel__opt input'));
    const button = (text: string) =>
      Array.from(el.querySelectorAll<HTMLButtonElement>('button')).find((b) => b.textContent?.includes(text))!;
    const click = (i: number) => {
      inputs()[i].click();
      fixture.detectChanges();
    };
    return { fixture, el, sent, inputs, button, click };
  }

  it('no marca ninguna opción al cargar aunque haya sugerencia, y «Usar sugerencia» solo marca localmente', () => {
    const { fixture, el, sent, inputs, button } = mount([group({ suggested: ['UPPER'], suggestionSource: 'PLAN' })]);
    expect(inputs().every((i) => !i.checked)).toBe(true);
    expect(el.textContent).toContain('Sugerido desde la historia clínica: Superior');
    expect(button('Confirmar selección').disabled).toBe(true);
    button('Usar sugerencia').click();
    fixture.detectChanges();
    expect(inputs()[0].checked).toBe(true);
    expect(sent.length).toBe(0);
    expect(el.textContent).toContain('Cambios sin confirmar');
    expect(button('Confirmar selección').disabled).toBe(false);
  });

  it('confirmar emite solo ese grupo con los códigos marcados', () => {
    const { fixture, el, sent, button, click } = mount([group(), MULTI]);
    click(1);
    button('Confirmar selección').click();
    expect(sent).toEqual([{ key: 'arch', codes: ['LOWER'], other: null }]);
    fixture.detectChanges();
    expect(el.querySelectorAll('fieldset').length).toBe(2);
  });

  it('un grupo de elección única usa radios y uno múltiple usa casillas', () => {
    const { el } = mount([group(), MULTI]);
    const groups = Array.from(el.querySelectorAll('fieldset'));
    expect(groups[0].querySelectorAll('input[type=radio]').length).toBe(2);
    expect(groups[0].querySelectorAll('input[type=checkbox]').length).toBe(0);
    expect(groups[1].querySelectorAll('input[type=checkbox]').length).toBe(4);
  });

  it('una opción exclusiva desmarca las demás y se desmarca al marcar otra', () => {
    const { inputs, click } = mount([MULTI]);
    click(0);
    click(1);
    expect(inputs().map((i) => i.checked)).toEqual([true, true, false, false]);
    click(2);
    expect(inputs().map((i) => i.checked)).toEqual([false, false, true, false]);
    click(0);
    expect(inputs().map((i) => i.checked)).toEqual([true, false, false, false]);
  });

  it('«Otro» exige texto (máx. 80) y lo borra al desmarcar', () => {
    const { fixture, el, sent, inputs, button, click } = mount([MULTI]);
    click(3);
    const text = el.querySelector<HTMLInputElement>('input[type=text]')!;
    expect(text.getAttribute('maxlength')).toBe('80');
    expect(button('Confirmar selección').disabled).toBe(true);
    text.value = 'Descripción sintética';
    text.dispatchEvent(new Event('input'));
    fixture.detectChanges();
    expect(button('Confirmar selección').disabled).toBe(false);
    button('Confirmar selección').click();
    expect(sent).toEqual([{ key: 'tech', codes: ['OTHER'], other: 'Descripción sintética' }]);
    click(3);
    expect(el.querySelector('input[type=text]')).toBeNull();
    click(3);
    expect((el.querySelector('input[type=text]') as HTMLInputElement).value).toBe('');
    expect(inputs()[3].checked).toBe(true);
  });

  it('un grupo requerido sin responder deshabilita confirmar y muestra «Falta confirmar»', () => {
    const { el, button } = mount([group()]);
    expect(button('Confirmar selección').disabled).toBe(true);
    expect(el.textContent).toContain('Falta confirmar');
  });

  it('lo confirmado muestra «Confirmado» y, fuera de borrador, solo lectura', () => {
    const confirmed = group({ confirmed: ['UPPER'] });
    const a = mount([confirmed]);
    expect(a.el.textContent).toContain('Confirmado');
    expect(a.inputs()[0].checked).toBe(true);
    TestBed.resetTestingModule();
    const b = mount([confirmed], false);
    expect(b.inputs().length).toBe(0);
    expect(b.el.textContent).toContain('Superior');
    expect(b.el.querySelector('button')).toBeNull();
  });
});

describe('Selecciones en el detalle del documento', () => {
  let http: HttpTestingController;

  function doc(over: Partial<PatientDocument> = {}): PatientDocument {
    return {
      id: 'd1', patientId: 'p1', status: 'BORRADOR', templateId: 't1', templateCode: 'X', templateName: 'Formato sintetico',
      versionNo: 1, documentSetId: null, encounterId: null, treatmentItemId: null, createdAt: '2026-12-12T10:00:00Z',
      issuedAt: null, unsignedPdfSha256: null, finalPdfSha256: null, completedAt: null, annulledAt: null, annulReason: null,
      fieldValues: {}, participants: [], events: [], decisions: [], sessionEntries: [], fields: [],
      selections: [group({ suggested: ['UPPER'] })], ...over,
    };
  }

  function open(permissions: string[], d: PatientDocument) {
    TestBed.configureTestingModule({ providers: [provideRouter([{ path: '**', children: [] }]), provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
    signInWith(permissions);
    const fixture = TestBed.createComponent(DocumentDetailPage);
    fixture.componentRef.setInput('id', 'p1');
    fixture.componentRef.setInput('docId', 'd1');
    fixture.detectChanges();
    http.expectOne('/api/patient-documents/d1').flush(d);
    http.expectOne('/api/patient-documents/d1/clinical-values').flush({ applies: false, ready: false, missing: [], values: [], snapshot: null });
    fixture.detectChanges();
    return { fixture, el: fixture.nativeElement as HTMLElement };
  }

  afterEach(() => {
    // La lista y el detalle consultan además el catálogo para nombrar el tipo (se comprueba en documents-redesign.spec.ts).
    http.match('/api/document-templates');
    http.verify();
  });

  it('confirma con PUT /selections y bloquea emitir mientras falte un grupo requerido', () => {
    const { fixture, el } = open(['document:issue', 'document:read'], doc());
    const buttons = () => Array.from(el.querySelectorAll<HTMLButtonElement>('button'));
    expect(buttons().find((b) => b.textContent?.includes('Emitir documento'))!.disabled).toBe(true);
    expect(el.textContent).toContain('Faltan selecciones clínicas');
    el.querySelectorAll<HTMLInputElement>('.sel__opt input')[0].click();
    fixture.detectChanges();
    buttons().find((b) => b.textContent?.includes('Confirmar selección'))!.click();
    const req = http.expectOne((r) => r.method === 'PUT' && r.url === '/api/patient-documents/d1/selections');
    expect(req.request.body).toEqual({ selections: { arch: { codes: ['UPPER'], other: null } } });
    req.flush(doc({ selections: [group({ confirmed: ['UPPER'] })] }));
    fixture.detectChanges();
    expect(el.textContent).toContain('Selección confirmada.');
    expect(el.textContent).not.toContain('Faltan selecciones clínicas');
    expect(buttons().find((b) => b.textContent?.includes('Emitir documento'))!.disabled).toBe(false);
  });

  it('sin document:issue o fuera de borrador se muestra solo lectura', () => {
    const { el } = open(['document:read'], doc({ selections: [group({ confirmed: ['LOWER'] })] }));
    expect(el.textContent).toContain('Selecciones clínicas del formato');
    expect(el.textContent).toContain('Inferior');
    expect(el.textContent).not.toContain('Confirmar selección');
  });

  it('declara una altura mínima táctil de 44 px para botones y campos de texto (medida real en Chrome a 360/390/768/1366)', () => {
    const css = ((DocumentSelectionsComponent as unknown as { ɵcmp: { styles: string[] } }).ɵcmp.styles ?? []).join('\n');
    expect(css).toMatch(/\.sn-btn[^{]*\{[^}]*min-height:\s*44px/);
    expect(css).toMatch(/input[^{]*:not\([^)]*radio[^)]*\)[^{]*\{[^}]*min-height:\s*44px/);
  });
});
