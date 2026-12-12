import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { ConsentSectionComponent } from './consent-section.component';
import { PreferencesSectionComponent } from './preferences-section.component';

describe('privacidad y comunicación', () => {
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
  });
  afterEach(() => http.verify());

  it('registra consentimiento dado por representante solo si se elige uno', () => {
    const fixture = TestBed.createComponent(ConsentSectionComponent);
    fixture.componentRef.setInput('patientId', 'p1');
    fixture.componentRef.setInput('canWrite', true);
    fixture.componentRef.setInput('representatives', [
      { id: 'r1', fullName: 'Representante Prueba', relationship: 'Madre', active: true },
      { id: 'r2', fullName: 'Inactivo Prueba', relationship: 'Tío', active: false },
    ]);
    fixture.detectChanges();
    http.expectOne('/api/patients/p1/privacy-consents').flush({ history: [], current: null });
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    el.querySelector<HTMLButtonElement>('.sn-page-head button')!.click();
    fixture.detectChanges();
    const set = (sel: string, v: string, e = 'input') => {
      const c = el.querySelector<HTMLInputElement>(sel)!;
      c.value = v;
      c.dispatchEvent(new Event(e));
    };
    set('#c-version', 'v-prueba-1');
    set('#c-givenby', 'REPRESENTATIVE', 'change');
    fixture.detectChanges();
    expect(el.querySelectorAll('#c-rep option').length).toBe(2); // "Selecciona…" + 1 activo
    el.querySelector('sn-sheet form')!.dispatchEvent(new Event('submit'));
    fixture.detectChanges();
    http.expectNone('/api/patients/p1/privacy-consents');
    expect(el.textContent).toContain('Selecciona el representante');

    set('#c-rep', 'r1', 'change');
    el.querySelector('sn-sheet form')!.dispatchEvent(new Event('submit'));
    const post = http.expectOne('/api/patients/p1/privacy-consents');
    expect(post.request.body).toMatchObject({ decision: 'ACCEPTED', policyVersion: 'v-prueba-1', givenBy: 'REPRESENTATIVE', representativeId: 'r1', channel: 'IN_PERSON' });
    post.flush({});
    http.expectOne('/api/patients/p1/privacy-consents').flush({ history: [], current: null });
  });

  it('sin privacy:write no hay botón de registro y el historial no se edita', () => {
    const fixture = TestBed.createComponent(PreferencesSectionComponent);
    fixture.componentRef.setInput('patientId', 'p1');
    fixture.detectChanges();
    http.expectOne('/api/patients/p1/communication-preferences').flush({
      current: { WHATSAPP: { id: 'a', channel: 'WHATSAPP', status: 'OPT_OUT', source: 'PHONE', note: null, recordedAt: '2026-01-01T15:00:00Z', recordedByName: 'Usuario de Prueba' }, PHONE: null, EMAIL: null },
      history: [],
    });
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    expect(el.textContent).toContain('No desea recibir mensajes');
    expect(el.textContent).toContain('Sin registro');
    expect(el.querySelector('.sn-page-head button')).toBeNull();
  });
});
