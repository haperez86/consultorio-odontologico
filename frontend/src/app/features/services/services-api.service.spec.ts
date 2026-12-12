import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { ServicesApi } from './services-api.service';

describe('ServicesApi', () => {
  let api: ServicesApi;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    api = TestBed.inject(ServicesApi);
    http = TestBed.inject(HttpTestingController);
  });
  afterEach(() => http.verify());

  it('lista todos sin parámetro y filtra con active', () => {
    api.list().subscribe();
    const all = http.expectOne('/api/services');
    expect(all.request.params.has('active')).toBe(false);
    all.flush([]);

    api.list(false).subscribe();
    const inactive = http.expectOne((r) => r.url === '/api/services');
    expect(inactive.request.params.get('active')).toBe('false');
    inactive.flush([]);
  });

  it('crea, actualiza, activa y desactiva con los verbos del contrato', () => {
    api.create({ name: 'Servicio de prueba' }).subscribe();
    const create = http.expectOne('/api/services');
    expect(create.request.method).toBe('POST');
    expect(create.request.body).toEqual({ name: 'Servicio de prueba' });
    create.flush({});

    api.update('s1', { name: 'Otro' }).subscribe();
    const r1 = http.expectOne('/api/services/s1');
    expect(r1.request.method).toBe('PUT');
    r1.flush({});
  });

  it('activate y deactivate usan POST', () => {
    api.deactivate('s1').subscribe();
    const d = http.expectOne('/api/services/s1/deactivate');
    expect(d.request.method).toBe('POST');
    d.flush({});
    api.activate('s1').subscribe();
    const a = http.expectOne('/api/services/s1/activate');
    expect(a.request.method).toBe('POST');
    a.flush({});
  });
});
