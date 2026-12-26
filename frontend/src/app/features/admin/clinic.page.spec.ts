import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { ClinicPage } from './clinic.page';

const clinic = {
  displayName: 'Consultorio Sintetico', legalName: null, tagline: null, phone: null, email: null, address: null, city: null,
  primaryColor: '#101010', accentColor: '#C9A227', timezone: 'America/Bogota', updatedAt: '2026-12-26T10:00:00Z',
};

describe('ClinicPage', () => {
  let http: HttpTestingController;

  function open() {
    TestBed.configureTestingModule({ providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
    const fixture = TestBed.createComponent(ClinicPage);
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    const set = (id: string, value: string) => {
      const input = el.querySelector<HTMLInputElement>('#' + id)!;
      input.value = value;
      input.dispatchEvent(new Event('input'));
    };
    const submit = () => {
      el.querySelector<HTMLFormElement>('form')!.dispatchEvent(new Event('submit'));
      fixture.detectChanges();
    };
    const load = () => {
      http.expectOne('/api/clinic').flush(clinic);
      fixture.detectChanges();
      http.expectOne('/api/clinic/hours').flush({ ranges: [] });
      fixture.detectChanges();
    };
    return { fixture, el, set, submit, load };
  }

  afterEach(() => http.verify());

  it('muestra los datos guardados y deja vacío lo que no está definido', () => {
    const { el, load } = open();
    load();
    expect(el.querySelector<HTMLInputElement>('#clinic-name')!.value).toBe('Consultorio Sintetico');
    expect(el.querySelector<HTMLInputElement>('#clinic-phone')!.value).toBe('');
  });

  it('guarda los cambios y conserva los colores y la zona horaria que no se editan aquí', () => {
    const { fixture, el, set, submit, load } = open();
    load();
    set('clinic-phone', ' 3000000000 ');
    submit();
    const request = http.expectOne((r) => r.method === 'PUT' && r.url === '/api/clinic');
    expect(request.request.body).toEqual({
      displayName: 'Consultorio Sintetico', legalName: null, tagline: null, phone: '3000000000', email: null, address: null,
      city: null, primaryColor: '#101010', accentColor: '#C9A227', timezone: 'America/Bogota',
    });
    request.flush({ ...clinic, phone: '3000000000' });
    fixture.detectChanges();
    expect(el.querySelector('[role="status"]')?.textContent).toContain('guardados');
  });

  it('no envía nada si falta el nombre', () => {
    const { el, set, submit, load } = open();
    load();
    set('clinic-name', '  ');
    submit();
    expect(el.textContent).toContain('El nombre del consultorio es obligatorio.');
  });

  it('muestra el motivo del rechazo y conserva lo escrito', () => {
    const { fixture, el, set, submit, load } = open();
    load();
    set('clinic-phone', 'abc');
    submit();
    http.expectOne((r) => r.method === 'PUT').flush({ detail: 'El teléfono no es válido.' }, { status: 400, statusText: 'Bad Request' });
    fixture.detectChanges();
    expect(el.querySelector('[role="alert"]')?.textContent).toContain('El teléfono no es válido.');
    expect(el.querySelector<HTMLInputElement>('#clinic-phone')!.value).toBe('abc');
  });

  it('si la carga falla ofrece reintentar y no un formulario vacío', () => {
    const { fixture, el } = open();
    http.expectOne('/api/clinic').flush(null, { status: 500, statusText: 'Error' });
    fixture.detectChanges();
    expect(el.querySelector('form')).toBeNull();
    expect(el.textContent).toContain('Reintentar');
  });
});
