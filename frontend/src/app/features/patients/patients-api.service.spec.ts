import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { PatientsApi } from './patients-api.service';

describe('PatientsApi', () => {
  let api: PatientsApi;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    api = TestBed.inject(PatientsApi);
    http = TestBed.inject(HttpTestingController);
  });
  afterEach(() => http.verify());

  it('list envía q, status, page y size; omite q vacío', () => {
    api.list({ q: '  ana  ', status: 'ALL', page: 2, size: 10 }).subscribe();
    const req = http.expectOne((r) => r.url === '/api/patients');
    expect(req.request.params.get('q')).toBe('ana');
    expect(req.request.params.get('status')).toBe('ALL');
    expect(req.request.params.get('page')).toBe('2');
    expect(req.request.params.get('size')).toBe('10');
    req.flush({ items: [], page: 2, size: 10, totalElements: 0, totalPages: 0 });

    api.list({ q: '' }).subscribe();
    const bare = http.expectOne((r) => r.url === '/api/patients');
    expect(bare.request.params.has('q')).toBe(false);
    expect(bare.request.params.get('page')).toBe('0');
    bare.flush({});
  });

  it('duplicates envía los cinco criterios como query', () => {
    api
      .duplicates({ documentType: 'CC', documentNumber: '123', firstName: 'Ana', lastName: 'Prueba', birthDate: '2000-01-31' })
      .subscribe();
    const req = http.expectOne((r) => r.url === '/api/patients/duplicates');
    expect(req.request.params.get('documentType')).toBe('CC');
    expect(req.request.params.get('birthDate')).toBe('2000-01-31');
    req.flush({ matches: [] });
  });

  it('crea, edita y cambia estado con los verbos del contrato', () => {
    const body = { documentType: 'CC', documentNumber: '1', firstName: 'A', lastName: 'B', birthDate: '2000-01-01' };
    api.create(body).subscribe();
    const r1 = http.expectOne('/api/patients');
    expect(r1.request.method).toBe('POST');
    r1.flush({});

    api.update('p1', body).subscribe();
    const r2 = http.expectOne('/api/patients/p1');
    expect(r2.request.method).toBe('PUT');
    r2.flush({});

    api.deactivate('p1', 'Motivo de prueba').subscribe();
    const d = http.expectOne('/api/patients/p1/deactivate');
    expect(d.request.body).toEqual({ reason: 'Motivo de prueba' });
    d.flush({});

    api.reactivate('p1').subscribe();
    http.expectOne('/api/patients/p1/reactivate').flush({});
  });

  it('representantes, consentimientos y preferencias apuntan a sus rutas', () => {
    api.representatives('p1').subscribe();
    http.expectOne('/api/patients/p1/representatives').flush([]);
    api.setRepresentativeActive('p1', 'r1', false).subscribe();
    http.expectOne('/api/patients/p1/representatives/r1/deactivate').flush({});
    api.setRepresentativeActive('p1', 'r1', true).subscribe();
    http.expectOne('/api/patients/p1/representatives/r1/activate').flush({});
    api.updateRepresentative('p1', 'r1', { fullName: 'X', documentType: 'CC', documentNumber: '1', relationship: 'Madre' }).subscribe();
    const r3 = http.expectOne('/api/patients/p1/representatives/r1');
    expect(r3.request.method).toBe('PUT');
    r3.flush({});
    api.privacyConsents('p1').subscribe();
    http.expectOne('/api/patients/p1/privacy-consents').flush({ history: [], current: null });
    api.recordPrivacyConsent('p1', { decision: 'ACCEPTED', policyVersion: 'v-prueba', channel: 'IN_PERSON', givenBy: 'PATIENT' }).subscribe();
    const r4 = http.expectOne('/api/patients/p1/privacy-consents');
    expect(r4.request.method).toBe('POST');
    r4.flush({});
    api.communicationPreferences('p1').subscribe();
    http.expectOne('/api/patients/p1/communication-preferences').flush({});
    api.recordCommunicationPreference('p1', { channel: 'WHATSAPP', status: 'OPT_IN', source: 'IN_PERSON' }).subscribe();
    const r5 = http.expectOne('/api/patients/p1/communication-preferences');
    expect(r5.request.method).toBe('POST');
    r5.flush({});
    api.documentTypes().subscribe();
    http.expectOne('/api/patients/document-types').flush([]);
  });
});
