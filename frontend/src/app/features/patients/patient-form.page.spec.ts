import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { signInWith } from '../../core/auth/testing';
import { PatientFormPage } from './patient-form.page';

const MATCH = {
  patient: {
    id: 'p9', firstName: 'Existente', lastName: 'Prueba', documentType: 'CC', documentNumber: '123',
    phone: null, birthDate: '2000-01-31', age: 26, minor: false, needsRepresentative: false, status: 'ACTIVE',
  },
  reason: 'DOCUMENT',
};

describe('PatientFormPage', () => {
  let http: HttpTestingController;
  let router: Router;

  async function setup(id?: string) {
    TestBed.configureTestingModule({
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()],
    });
    http = TestBed.inject(HttpTestingController);
    router = TestBed.inject(Router);
    signInWith(['patient:read', 'patient:write']);
    const fixture = TestBed.createComponent(PatientFormPage);
    if (id) {
      fixture.componentRef.setInput('id', id);
    }
    fixture.detectChanges();
    http.expectOne('/api/patients/document-types').flush([{ code: 'CC', name: 'Cédula de ciudadanía' }]);
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    const set = (sel: string, value: string, evt = 'input') => {
      const c = el.querySelector<HTMLInputElement | HTMLSelectElement>(sel)!;
      c.value = value;
      c.dispatchEvent(new Event(evt));
    };
    const fillValid = () => {
      set('#p-doctype', 'CC', 'change');
      set('#p-docnum', '123');
      set('#p-first', 'Paciente');
      set('#p-last', 'Prueba');
      set('#p-birth', '2000-01-31');
      set('#p-phone', '3000000000');
    };
    const submit = () => {
      el.querySelector('form')!.dispatchEvent(new Event('submit'));
      fixture.detectChanges();
    };
    return { fixture, el, set, fillValid, submit };
  }

  afterEach(() => http.verify());

  it('valida campos obligatorios y contacto sin llamar a la API', async () => {
    const { el, submit } = await setup();
    submit();
    expect(el.textContent).toContain('Este campo es obligatorio.');
    expect(el.textContent).toContain('Falta un teléfono o un correo');
    http.expectNone((r) => r.url.startsWith('/api/patients'));
  });

  it('sin coincidencias crea el paciente y navega a su ficha', async () => {
    const { fillValid, submit } = await setup();
    const nav = vi.spyOn(router, 'navigate').mockResolvedValue(true);
    fillValid();
    submit();
    const dup = http.expectOne((r) => r.url === '/api/patients/duplicates');
    expect(dup.request.params.get('documentNumber')).toBe('123');
    dup.flush({ matches: [] });
    const post = http.expectOne('/api/patients');
    expect(post.request.method).toBe('POST');
    expect(post.request.body.duplicateJustification).toBeUndefined();
    post.flush({ id: 'nuevo' });
    expect(nav).toHaveBeenCalledWith(['/pacientes', 'nuevo']);
  });

  it('con coincidencias las muestra, exige justificación y la envía', async () => {
    const { el, fixture, fillValid, submit, set } = await setup();
    const nav = vi.spyOn(router, 'navigate').mockResolvedValue(true);
    fillValid();
    submit();
    http.expectOne((r) => r.url === '/api/patients/duplicates').flush({ matches: [MATCH] });
    fixture.detectChanges();
    expect(el.querySelector('#dup-title')?.textContent).toContain('duplicado');
    expect(el.textContent).toContain('Existente Prueba');
    expect(el.textContent).toContain('Mismo tipo y número de documento');
    http.expectNone('/api/patients');

    set('#p-justification', 'corta');
    submit();
    expect(el.textContent).toContain('al menos 10 caracteres');
    http.expectNone('/api/patients');

    set('#p-justification', 'Homónimo confirmado con el paciente');
    submit();
    const post = http.expectOne('/api/patients');
    expect(post.request.body.duplicateJustification).toBe('Homónimo confirmado con el paciente');
    post.flush({ id: 'nuevo' });
    expect(nav).toHaveBeenCalled();
  });

  it('cambiar el documento descarta las coincidencias mostradas', async () => {
    const { el, fixture, fillValid, submit, set } = await setup();
    fillValid();
    submit();
    http.expectOne((r) => r.url === '/api/patients/duplicates').flush({ matches: [MATCH] });
    fixture.detectChanges();
    set('#p-docnum', '999');
    fixture.detectChanges();
    expect(el.querySelector('#dup-title')).toBeNull();
  });

  it('muestra el error del servidor al guardar', async () => {
    const { el, fillValid, submit, fixture } = await setup();
    fillValid();
    submit();
    http.expectOne((r) => r.url === '/api/patients/duplicates').flush({ matches: [] });
    http.expectOne('/api/patients').flush({ detail: 'Ya existe un paciente con ese documento.' }, { status: 409, statusText: 'Conflict' });
    fixture.detectChanges();
    expect(el.querySelector('[role="alert"]')?.textContent).toContain('Ya existe un paciente');
  });

  it('en edición precarga los datos y hace PUT sin consultar duplicados', async () => {
    const { el, fixture, submit } = await setup('p1');
    http.expectOne('/api/patients/p1').flush({
      id: 'p1', documentType: 'CC', documentNumber: '123', firstName: 'Paciente', lastName: 'Prueba',
      birthDate: '2000-01-31', sex: null, phone: '3000000000', secondaryPhone: null, email: null, address: null, city: null,
    });
    fixture.detectChanges();
    expect(el.querySelector<HTMLInputElement>('#p-first')!.value).toBe('Paciente');
    const nav = vi.spyOn(router, 'navigate').mockResolvedValue(true);
    submit();
    http.expectNone((r) => r.url === '/api/patients/duplicates');
    const put = http.expectOne('/api/patients/p1');
    expect(put.request.method).toBe('PUT');
    put.flush({ id: 'p1' });
    expect(nav).toHaveBeenCalledWith(['/pacientes', 'p1']);
  });
});
