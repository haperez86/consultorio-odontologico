import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap, provideRouter } from '@angular/router';
import { signInWith } from '../../../core/auth/testing';
import { TemplateDetail } from '../document.models';
import { TemplateDetailPage } from './template-detail.page';

const URL = '/api/document-templates/t1';

const tpl = (o: Partial<TemplateDetail> = {}): TemplateDetail => ({
  id: 't1',
  code: 'CONS-001',
  name: 'Plantilla de prueba',
  docClass: 'PROCEDURE_CONSENT',
  active: true,
  versions: [
    {
      id: 'v2', versionNo: 2, status: 'CURRENT', originalSha256: 'c'.repeat(64), contentSha256: 'd'.repeat(64),
      uploadedAt: '2026-03-01T10:00:00Z', approvedAt: '2026-03-02T10:00:00Z', approvedByName: 'Aprobador de prueba',
      validFrom: '2026-03-02', validUntil: null,
    },
    {
      id: 'v1', versionNo: 1, status: 'INACTIVE', originalSha256: 'e'.repeat(64), contentSha256: 'f'.repeat(64),
      uploadedAt: '2026-02-01T10:00:00Z', approvedAt: null, approvedByName: null, validFrom: null, validUntil: null,
    },
  ],
  ...o,
});

describe('TemplateDetailPage', () => {
  let http: HttpTestingController;

  function setup(permissions: string[], body: TemplateDetail = tpl()) {
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        provideHttpClient(),
        provideHttpClientTesting(),
        { provide: ActivatedRoute, useValue: { snapshot: { paramMap: convertToParamMap({ id: 't1' }) } } },
      ],
    });
    http = TestBed.inject(HttpTestingController);
    signInWith(permissions);
    const fixture = TestBed.createComponent(TemplateDetailPage);
    fixture.detectChanges();
    http.expectOne(URL).flush(body);
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    const button = (text: string) =>
      Array.from(el.querySelectorAll<HTMLButtonElement>('button')).find((b) => b.textContent?.trim().startsWith(text));
    return { fixture, el, button };
  }

  afterEach(() => http.verify());

  it('lista versiones con estado, aprobador y huellas cortas', () => {
    const { el } = setup(['template:manage']);
    expect(el.querySelectorAll('ul.sn-cards > li').length).toBe(2);
    expect(el.querySelectorAll('table.sn-table tbody tr').length).toBe(2);
    expect(el.textContent).toContain('Vigente');
    expect(el.textContent).toContain('Aprobador de prueba');
    const code = el.querySelector('table code')!;
    expect(code.textContent?.trim()).toBe('c'.repeat(12));
    expect(code.getAttribute('title')).toBe('c'.repeat(64));
    expect(el.querySelectorAll('h1').length).toBe(1);
  });

  it('desactivar la plantilla pide confirmación y avisa el resultado', () => {
    const { el, fixture, button } = setup(['template:manage', 'template:approve']);
    button('Desactivar plantilla')!.click();
    fixture.detectChanges();
    expect(el.querySelector('[role="dialog"]')?.textContent).toContain('No podrá usarse para emitir documentos nuevos');
    http.expectNone(`${URL}/deactivate`);
    Array.from(el.querySelectorAll<HTMLButtonElement>('[role="dialog"] button')).find((b) => b.textContent?.trim() === 'Desactivar')!.click();
    http.expectOne(`${URL}/deactivate`).flush(tpl({ active: false }));
    fixture.detectChanges();
    expect(el.querySelector('[role="status"]')?.textContent).toContain('inactiva');
    expect(el.querySelector('[role="dialog"]')).toBeNull();
  });

  it('sin template:approve no se puede activar ni desactivar', () => {
    const { button } = setup(['template:manage']);
    expect(button('Desactivar plantilla')).toBeUndefined();
  });

  it('subir nueva versión valida .docx y envía el archivo', () => {
    const { el, fixture, button } = setup(['template:manage']);
    button('Subir nueva versión')!.click();
    fixture.detectChanges();
    const input = el.querySelector<HTMLInputElement>('#ver-file')!;
    const pick = (name: string) => {
      const file = new File(['x'], name);
      Object.defineProperty(input, 'files', { value: { item: () => file, length: 1 }, configurable: true });
      input.dispatchEvent(new Event('change'));
      fixture.detectChanges();
    };
    pick('mala.pdf');
    expect(el.textContent).toContain('El archivo debe ser un documento Word (.docx).');
    pick('buena.docx');
    Array.from(el.querySelectorAll<HTMLButtonElement>('[role="dialog"] button')).find((b) => b.textContent?.includes('Subir versión'))!.click();
    const req = http.expectOne(`${URL}/versions`);
    expect((req.request.body as FormData).get('file')).toBeInstanceOf(File);
    req.flush({ templateId: 't1', version: { id: 'v3', versionNo: 3 } });
    fixture.detectChanges();
    http.expectOne(URL).flush(tpl());
    fixture.detectChanges();
    expect(el.querySelector('[role="status"]')?.textContent).toContain('versión 3');
  });

  it('error de carga con reintento', () => {
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        provideHttpClient(),
        provideHttpClientTesting(),
        { provide: ActivatedRoute, useValue: { snapshot: { paramMap: convertToParamMap({ id: 't1' }) } } },
      ],
    });
    http = TestBed.inject(HttpTestingController);
    signInWith(['template:manage']);
    const fixture = TestBed.createComponent(TemplateDetailPage);
    fixture.detectChanges();
    http.expectOne(URL).flush({}, { status: 500, statusText: 'x' });
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelector('[role="alert"]')).not.toBeNull();
    el.querySelector<HTMLButtonElement>('sn-state button')!.click();
    http.expectOne(URL).flush(tpl());
  });
});
