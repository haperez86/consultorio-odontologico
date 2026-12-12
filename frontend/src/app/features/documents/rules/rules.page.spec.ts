import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { signInWith } from '../../../core/auth/testing';
import { RuleView } from '../document.models';
import { RulesPage } from './rules.page';

const rule = (o: Partial<RuleView> = {}): RuleView => ({
  id: 'r1',
  serviceId: 's1',
  serviceName: 'Servicio de prueba',
  templateId: 't1',
  templateCode: 'CONS-001',
  templateName: 'Plantilla de prueba',
  level: 'REQUIRED',
  condition: 'ANY',
  active: true,
  templateActive: true,
  templateHasCurrentVersion: true,
  ...o,
});

describe('RulesPage', () => {
  let http: HttpTestingController;

  function setup(permissions = ['template:manage']) {
    TestBed.configureTestingModule({
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()],
    });
    http = TestBed.inject(HttpTestingController);
    signInWith(permissions);
    const fixture = TestBed.createComponent(RulesPage);
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    const respond = (body: object, status = 200) => {
      http.expectOne('/api/document-rules').flush(body, { status, statusText: 'x' });
      fixture.detectChanges();
    };
    return { fixture, el, respond };
  }

  afterEach(() => http.verify());

  it('lista reglas con etiquetas de condición y servicio genérico', () => {
    const { el, respond } = setup();
    respond([
      rule(),
      rule({ id: 'r2', serviceId: null, serviceName: null, condition: 'MINOR' }),
      rule({ id: 'r3', condition: 'SYSTEMIC_CONDITION', active: false }),
    ]);
    expect(el.querySelectorAll('ul.sn-cards > li').length).toBe(3);
    expect(el.querySelectorAll('table.sn-table tbody tr').length).toBe(3);
    const text = el.textContent ?? '';
    expect(text).toContain('Cualquier servicio');
    expect(text).toContain('Siempre');
    expect(text).toContain('Paciente menor de edad');
    expect(text).toContain('Paciente con condición sistémica');
    expect(text).toContain('Inactiva');
    expect(el.querySelectorAll('h1').length).toBe(1);
  });

  it('advierte cuando la plantilla está inactiva o sin versión vigente', () => {
    const { el, respond } = setup();
    respond([rule({ templateActive: false, templateHasCurrentVersion: false })]);
    expect(el.textContent).toContain('La plantilla está inactiva.');
    expect(el.textContent).toContain('La plantilla no tiene versión vigente.');
  });

  it('estado vacío y error con reintento', () => {
    const a = setup();
    a.respond([]);
    expect(a.el.textContent).toContain('Aún no hay reglas');
    TestBed.resetTestingModule();
    const b = setup();
    b.respond({}, 500);
    expect(b.el.querySelector('[role="alert"]')).not.toBeNull();
    b.el.querySelector<HTMLButtonElement>('sn-state button')!.click();
    b.fixture.detectChanges();
    b.respond([rule()]);
    expect(b.el.querySelectorAll('ul.sn-cards > li').length).toBe(1);
  });

  it('cambia el nivel de una regla y avisa', () => {
    const { el, fixture, respond } = setup();
    respond([rule()]);
    const select = el.querySelector<HTMLSelectElement>('#lvl-m-r1')!;
    select.value = 'OPTIONAL';
    select.dispatchEvent(new Event('change'));
    const req = http.expectOne('/api/document-rules/r1');
    expect(req.request.method).toBe('PUT');
    expect(req.request.body).toEqual({ level: 'OPTIONAL' });
    req.flush(rule({ level: 'OPTIONAL' }));
    fixture.detectChanges();
    expect(el.querySelector('[role="status"]')?.textContent).toContain('Nivel actualizado.');
  });

  it('activa y desactiva reglas', () => {
    const { el, fixture, respond } = setup();
    respond([rule()]);
    Array.from(el.querySelectorAll<HTMLButtonElement>('ul.sn-cards button')).find((b) => b.textContent?.includes('Desactivar'))!.click();
    const req = http.expectOne('/api/document-rules/r1/deactivate');
    req.flush(rule({ active: false }));
    fixture.detectChanges();
    expect(el.textContent).toContain('Regla desactivada');
    expect(Array.from(el.querySelectorAll('ul.sn-cards button')).some((b) => b.textContent?.includes('Activar'))).toBe(true);
  });

  it('muestra el detalle del backend si falla el cambio', () => {
    const { el, fixture, respond } = setup();
    respond([rule()]);
    el.querySelector<HTMLButtonElement>('ul.sn-cards button')!.click();
    http.expectOne('/api/document-rules/r1/deactivate').flush({ detail: 'No se puede desactivar.' }, { status: 409, statusText: 'x' });
    fixture.detectChanges();
    expect(el.querySelector('[role="alert"]')?.textContent).toContain('No se puede desactivar.');
  });

  it('sin template:manage no ofrece crear ni modificar', () => {
    const { el, respond } = setup(['document:read']);
    respond([rule()]);
    expect(el.textContent).not.toContain('Nueva regla');
    expect(el.querySelector('select')).toBeNull();
    expect(el.textContent).toContain('Obligatorio');
  });

  describe('crear regla', () => {
    function open() {
      const ctx = setup();
      ctx.respond([]);
      Array.from(ctx.el.querySelectorAll('button')).find((b) => b.textContent?.includes('Nueva regla'))!.click();
      ctx.fixture.detectChanges();
      http.expectOne((r) => r.url === '/api/services').flush([
        { id: 's1', name: 'Servicio de prueba', active: true },
      ]);
      http.expectOne('/api/document-templates').flush([
        { id: 't1', code: 'CONS-001', name: 'Plantilla de prueba', docClass: 'OTHER', active: true },
      ]);
      ctx.fixture.detectChanges();
      return ctx;
    }
    const choose = (el: HTMLElement, id: string, value: string) => {
      const s = el.querySelector<HTMLSelectElement>(id)!;
      s.value = value;
      s.dispatchEvent(new Event('change'));
    };

    it('exige plantilla; el servicio por defecto es «Cualquier servicio»', () => {
      const { el, fixture } = open();
      expect(el.querySelector<HTMLSelectElement>('#rule-service')!.value).toBe('ANY');
      el.querySelector<HTMLFormElement>('form')!.dispatchEvent(new Event('submit'));
      fixture.detectChanges();
      expect(el.textContent).toContain('Selecciona una opción.');
      http.expectNone('/api/document-rules');
    });

    it('crea una regla para cualquier servicio con serviceId null', () => {
      const { el } = open();
      choose(el, '#rule-template', 't1');
      el.querySelector<HTMLFormElement>('form')!.dispatchEvent(new Event('submit'));
      const req = http.expectOne((r) => r.method === 'POST' && r.url === '/api/document-rules');
      expect(req.request.body).toEqual({ serviceId: null, templateId: 't1', level: 'REQUIRED', condition: 'ANY' });
      req.flush(rule());
      http.expectOne((r) => r.method === 'GET' && r.url === '/api/document-rules').flush([]);
    });

    it('crea la regla con servicio, plantilla, nivel y condición y recarga la lista', () => {
      const { el, fixture } = open();
      choose(el, '#rule-service', 's1');
      choose(el, '#rule-template', 't1');
      choose(el, '#rule-level', 'RECOMMENDED');
      choose(el, '#rule-condition', 'MINOR');
      el.querySelector<HTMLFormElement>('form')!.dispatchEvent(new Event('submit'));
      const req = http.expectOne((r) => r.method === 'POST' && r.url === '/api/document-rules');
      expect(req.request.body).toEqual({ serviceId: 's1', templateId: 't1', level: 'RECOMMENDED', condition: 'MINOR' });
      req.flush(rule());
      fixture.detectChanges();
      http.expectOne((r) => r.method === 'GET' && r.url === '/api/document-rules').flush([rule()]);
      fixture.detectChanges();
      expect(el.textContent).toContain('Regla creada.');
      expect(el.querySelectorAll('ul.sn-cards > li').length).toBe(1);
    });

    it('muestra el detalle del backend si no se puede crear', () => {
      const { el, fixture } = open();
      choose(el, '#rule-service', 's1');
      choose(el, '#rule-template', 't1');
      el.querySelector<HTMLFormElement>('form')!.dispatchEvent(new Event('submit'));
      http.expectOne((r) => r.method === 'POST').flush({ detail: 'Ya existe esa regla.' }, { status: 409, statusText: 'x' });
      fixture.detectChanges();
      expect(el.querySelector('[role="alert"]')?.textContent).toContain('Ya existe esa regla.');
    });
  });
});
