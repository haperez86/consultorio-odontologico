import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { AUTHOR } from './clinical-fixtures';
import { ClinicalEntriesSectionComponent } from './clinical-entries-section.component';

const URL = '/api/patients/p1/clinical-record/allergies';
const ALLERGY = { id: 'a1', substance: 'Penicilina', reaction: 'Urticaria', notes: null, createdAt: '2026-12-01T10:00:00Z', author: AUTHOR, endedAt: null, endReason: null };

describe('ClinicalEntriesSectionComponent (alergias)', () => {
  let http: HttpTestingController;

  function setup() {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
    const fixture = TestBed.createComponent(ClinicalEntriesSectionComponent);
    fixture.componentRef.setInput('patientId', 'p1');
    fixture.componentRef.setInput('kind', 'allergies');
    fixture.componentRef.setInput('canWrite', true);
    fixture.detectChanges();
    return { fixture, el: fixture.nativeElement as HTMLElement };
  }

  afterEach(() => http.verify());

  it('lista las vigentes, agrega una y la finaliza con motivo', () => {
    const { fixture, el } = setup();
    const get = http.expectOne((r) => r.url === URL);
    expect(get.request.params.get('active')).toBe('true');
    get.flush([ALLERGY]);
    fixture.detectChanges();
    expect(el.textContent).toContain('Penicilina');

    // Agregar
    el.querySelector<HTMLButtonElement>('.sn-btn--sm')!.click();
    fixture.detectChanges();
    const name = el.querySelector<HTMLInputElement>('#allergies-name')!;
    name.value = 'Látex';
    name.dispatchEvent(new Event('input'));
    el.querySelector<HTMLFormElement>('sn-sheet form')!.dispatchEvent(new Event('submit'));
    const post = http.expectOne((r) => r.method === 'POST' && r.url === URL);
    expect(post.request.body).toEqual({ substance: 'Látex' });
    post.flush({ ...ALLERGY, id: 'a2', substance: 'Látex' });
    http.expectOne((r) => r.method === 'GET').flush([ALLERGY]);
    fixture.detectChanges();

    // Finalizar exige motivo (5+)
    Array.from(el.querySelectorAll<HTMLButtonElement>('.sn-item-card button')).find((b) => b.textContent?.trim() === 'Finalizar')!.click();
    fixture.detectChanges();
    el.querySelector<HTMLFormElement>('sn-sheet form')!.dispatchEvent(new Event('submit'));
    http.expectNone((r) => r.url.endsWith('/end'));
    const reason = el.querySelector<HTMLTextAreaElement>('#allergies-reason')!;
    reason.value = 'Descartada por pruebas';
    reason.dispatchEvent(new Event('input'));
    el.querySelector<HTMLFormElement>('sn-sheet form')!.dispatchEvent(new Event('submit'));
    const end = http.expectOne(`${URL}/a1/end`);
    expect(end.request.body).toEqual({ reason: 'Descartada por pruebas' });
    end.flush({ ...ALLERGY, endedAt: '2026-12-11T10:00:00Z', endReason: 'Descartada por pruebas' });
    http.expectOne((r) => r.method === 'GET').flush([]);
  });
});
