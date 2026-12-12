import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { signInWith } from '../../../core/auth/testing';
import { TemplateCatalogEntry } from '../document.models';
import { CatalogPage, isDocx } from './catalog.page';

const entry = (o: Partial<TemplateCatalogEntry> = {}): TemplateCatalogEntry => ({
  id: 't1',
  code: 'CONS-001',
  name: 'Plantilla de prueba',
  docClass: 'PROCEDURE_CONSENT',
  active: true,
  currentVersionId: 'v1',
  currentVersionNo: 2,
  approvedAt: '2026-03-04T10:00:00Z',
  latestVersionId: 'v2',
  latestVersionNo: 3,
  latestStatus: 'DRAFT',
  ...o,
});

describe('CatalogPage', () => {
  let http: HttpTestingController;

  function setup(permissions: string[]) {
    TestBed.configureTestingModule({
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()],
    });
    http = TestBed.inject(HttpTestingController);
    signInWith(permissions);
    const fixture = TestBed.createComponent(CatalogPage);
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    const respond = (body: object, status = 200) => {
      http.expectOne('/api/document-templates').flush(body, { status, statusText: 'x' });
      fixture.detectChanges();
    };
    return { fixture, el, respond };
  }

  afterEach(() => http.verify());

  it('muestra carga y luego tarjetas y tabla con el mismo contenido', () => {
    const { el, respond } = setup(['template:manage']);
    expect(el.textContent).toContain('Cargando plantillas');
    respond([entry(), entry({ id: 't2', code: 'CONS-002', name: 'Otra plantilla', currentVersionNo: null, latestVersionNo: null, latestStatus: null })]);
    expect(el.querySelectorAll('ul.sn-cards > li').length).toBe(2);
    expect(el.querySelectorAll('table.sn-table tbody tr').length).toBe(2);
    expect(el.textContent).toContain('Consentimiento de procedimiento');
    expect(el.textContent).toContain('Borrador');
    expect(el.textContent).toContain('Sin versiones');
  });

  it('tiene un solo h1 y no menciona el nombre técnico', () => {
    const { el, respond } = setup(['template:manage']);
    respond([entry()]);
    expect(el.querySelectorAll('h1').length).toBe(1);
    expect(el.textContent).not.toContain('Sonrisa');
  });

  it('estado vacío invita a subir la primera plantilla', () => {
    const { el, respond } = setup(['template:manage']);
    respond([]);
    expect(el.textContent).toContain('Aún no hay plantillas');
  });

  it('error con reintento', () => {
    const { el, fixture, respond } = setup(['template:manage']);
    respond({}, 500);
    expect(el.querySelector('[role="alert"]')?.textContent).toContain('error en el servidor');
    el.querySelector<HTMLButtonElement>('sn-state button')!.click();
    fixture.detectChanges();
    respond([entry()]);
    expect(el.querySelectorAll('ul.sn-cards > li').length).toBe(1);
  });

  it('filtra por texto y por activas/inactivas', () => {
    const { el, fixture, respond } = setup(['template:manage']);
    respond([entry(), entry({ id: 't2', code: 'XR-9', name: 'Radiografía', active: false })]);
    const search = el.querySelector<HTMLInputElement>('#tpl-search')!;
    search.value = 'xr-9';
    search.dispatchEvent(new Event('input'));
    fixture.detectChanges();
    expect(el.querySelectorAll('ul.sn-cards > li').length).toBe(1);
    expect(el.querySelector('ul.sn-cards')?.textContent).toContain('Radiografía');

    search.value = '';
    search.dispatchEvent(new Event('input'));
    const select = el.querySelector<HTMLSelectElement>('#tpl-active')!;
    select.value = 'inactive';
    select.dispatchEvent(new Event('change'));
    fixture.detectChanges();
    expect(el.querySelectorAll('ul.sn-cards > li').length).toBe(1);
    select.value = 'active';
    select.dispatchEvent(new Event('change'));
    fixture.detectChanges();
    expect(el.querySelector('ul.sn-cards')?.textContent).toContain('Plantilla de prueba');
    expect(el.querySelector('ul.sn-cards')?.textContent).not.toContain('Radiografía');
  });

  it('mensaje cuando la búsqueda no coincide', () => {
    const { el, fixture, respond } = setup(['template:manage']);
    respond([entry()]);
    const search = el.querySelector<HTMLInputElement>('#tpl-search')!;
    search.value = 'zzz';
    search.dispatchEvent(new Event('input'));
    fixture.detectChanges();
    expect(el.textContent).toContain('Ninguna plantilla coincide');
  });

  it('sin template:manage no aparece "Subir plantilla"', () => {
    const { el, respond } = setup(['document:issue']);
    respond([entry()]);
    expect(el.textContent).not.toContain('Subir plantilla');
    expect(el.textContent).not.toContain('Reglas por servicio');
  });

  it('con template:manage aparece "Subir plantilla"', () => {
    const { el, respond } = setup(['template:manage']);
    respond([]);
    expect(Array.from(el.querySelectorAll('button')).some((b) => b.textContent?.includes('Subir plantilla'))).toBe(true);
  });

  it('sin manage el enlace abre la versión vigente y se omite si no existe', () => {
    const { el, respond } = setup(['document:read']);
    respond([entry(), entry({ id: 't2', currentVersionId: null, currentVersionNo: null })]);
    const links = el.querySelectorAll('ul.sn-cards a');
    expect(links.length).toBe(1);
    expect(links[0].getAttribute('href')).toContain('t1/versiones/v1');
  });

  describe('subir plantilla', () => {
    function open(permissions = ['template:manage']) {
      const ctx = setup(permissions);
      ctx.respond([entry()]);
      Array.from(ctx.el.querySelectorAll('button')).find((b) => b.textContent?.includes('Subir plantilla'))!.click();
      ctx.fixture.detectChanges();
      return ctx;
    }
    const pickFile = (el: HTMLElement, name: string): File => {
      const file = new File(['contenido ficticio'], name);
      const input = el.querySelector<HTMLInputElement>('#up-file')!;
      Object.defineProperty(input, 'files', { value: { item: () => file, length: 1 }, configurable: true });
      input.dispatchEvent(new Event('change'));
      return file;
    };
    const fill = (el: HTMLElement, code: string, name: string) => {
      const c = el.querySelector<HTMLInputElement>('#up-code')!;
      c.value = code;
      c.dispatchEvent(new Event('input'));
      const n = el.querySelector<HTMLInputElement>('#up-name')!;
      n.value = name;
      n.dispatchEvent(new Event('input'));
    };

    it('es un diálogo con campos etiquetados', () => {
      const { el } = open();
      expect(el.querySelector('[role="dialog"]')).not.toBeNull();
      expect(el.querySelector('label[for="up-code"]')).not.toBeNull();
      expect(el.querySelector('#up-file')?.getAttribute('accept')).toBe('.docx');
    });

    it('valida código, nombre y archivo sin llamar al backend', () => {
      const { el, fixture } = open();
      el.querySelector<HTMLFormElement>('form')!.dispatchEvent(new Event('submit'));
      fixture.detectChanges();
      expect(el.textContent).toContain('Este campo es obligatorio.');
      expect(el.textContent).toContain('Selecciona el archivo de la plantilla.');
      http.expectNone('/api/document-templates');
    });

    it('rechaza archivos que no son .docx', () => {
      const { el, fixture } = open();
      fill(el, 'C-1', 'Nombre');
      pickFile(el, 'plantilla.pdf');
      el.querySelector<HTMLFormElement>('form')!.dispatchEvent(new Event('submit'));
      fixture.detectChanges();
      expect(el.textContent).toContain('El archivo debe ser un documento Word (.docx).');
      http.expectNone('/api/document-templates');
    });

    it('envía multipart con los datos y recarga el catálogo', () => {
      const { el, fixture } = open();
      fill(el, ' C-1 ', ' Nombre ');
      const file = pickFile(el, 'Plantilla.DOCX');
      el.querySelector<HTMLFormElement>('form')!.dispatchEvent(new Event('submit'));
      fixture.detectChanges();
      const req = http.expectOne((r) => r.method === 'POST' && r.url === '/api/document-templates');
      const form = req.request.body as FormData;
      expect(form.get('code')).toBe('C-1');
      expect(form.get('name')).toBe('Nombre');
      expect(form.get('docClass')).toBe('PROCEDURE_CONSENT');
      expect(form.get('file')).toBeInstanceOf(File);
      expect((form.get('file') as File).name).toBe(file.name);
      req.flush({ templateId: 't9', version: { id: 'v9' } });
      fixture.detectChanges();
      http.expectOne((r) => r.method === 'GET' && r.url === '/api/document-templates').flush([entry()]);
    });

    it('muestra el detalle del backend cuando falla', () => {
      const { el, fixture } = open();
      fill(el, 'C-1', 'Nombre');
      pickFile(el, 'a.docx');
      el.querySelector<HTMLFormElement>('form')!.dispatchEvent(new Event('submit'));
      http
        .expectOne((r) => r.method === 'POST')
        .flush({ detail: 'Ya existe una plantilla con ese código.' }, { status: 409, statusText: 'Conflict' });
      fixture.detectChanges();
      expect(el.querySelector('[role="alert"]')?.textContent).toContain('Ya existe una plantilla con ese código.');
    });
  });

  it('isDocx acepta solo .docx sin importar mayúsculas', () => {
    expect(isDocx('a.docx')).toBe(true);
    expect(isDocx('A.DOCX')).toBe(true);
    expect(isDocx('a.doc')).toBe(false);
    expect(isDocx('a.docx.exe')).toBe(false);
  });
});
