import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { AUTHOR } from './clinical-fixtures';
import { AnamnesisSectionComponent } from './anamnesis-section.component';

const URL = '/api/patients/p1/clinical-record/anamnesis';
const ANAMNESIS = {
  id: 'an2', version: 2, chiefComplaint: 'Control', currentIllness: null, medicalHistory: 'Hipertensión', surgicalHistory: null,
  familyHistory: null, dentalHistory: null, habits: null, occupation: null, conditions: ['Hipertensión'], pregnancyWeeks: null,
  createdAt: '2026-12-02T10:00:00Z', author: AUTHOR,
};

describe('AnamnesisSectionComponent', () => {
  let http: HttpTestingController;
  let changed = 0;

  function setup(canWrite = true) {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
    const fixture = TestBed.createComponent(AnamnesisSectionComponent);
    fixture.componentRef.setInput('patientId', 'p1');
    fixture.componentRef.setInput('canWrite', canWrite);
    changed = 0;
    fixture.componentInstance.changed.subscribe(() => changed++);
    fixture.detectChanges();
    return { fixture, el: fixture.nativeElement as HTMLElement };
  }

  afterEach(() => http.verify());

  it('sin anamnesis invita a registrarla', () => {
    const { fixture, el } = setup();
    http.expectOne(URL).flush({ current: null, history: [] });
    fixture.detectChanges();
    expect(el.textContent).toContain('Aún no hay anamnesis registrada');
    expect(el.textContent).toContain('Registrar anamnesis');
  });

  it('muestra la versión actual y el historial de versiones', () => {
    const { fixture, el } = setup();
    http.expectOne(URL).flush({ current: ANAMNESIS, history: [ANAMNESIS, { ...ANAMNESIS, id: 'an1', version: 1 }] });
    fixture.detectChanges();
    expect(el.textContent).toContain('versión 2');
    expect(el.textContent).toContain('Historial de versiones (2)');
    expect(el.textContent).toContain('Versión 1');
  });

  it('editar crea una nueva versión (POST) y recarga', () => {
    const { fixture, el } = setup();
    http.expectOne(URL).flush({ current: ANAMNESIS, history: [ANAMNESIS] });
    fixture.detectChanges();
    el.querySelector<HTMLButtonElement>('.sn-btn--gold')!.click();
    fixture.detectChanges();
    const input = el.querySelector<HTMLTextAreaElement>('#an-ill')!;
    input.value = 'Dolor al masticar';
    input.dispatchEvent(new Event('input'));
    el.querySelector<HTMLFormElement>('sn-sheet form')!.dispatchEvent(new Event('submit'));
    const post = http.expectOne((r) => r.method === 'POST' && r.url === URL);
    expect(post.request.body).toEqual({
      chiefComplaint: 'Control', currentIllness: 'Dolor al masticar', medicalHistory: 'Hipertensión', conditions: ['Hipertensión'],
    });
    post.flush({ ...ANAMNESIS, version: 3 });
    http.expectOne((r) => r.method === 'GET' && r.url === URL).flush({ current: { ...ANAMNESIS, version: 3 }, history: [] });
    expect(changed).toBe(1);
  });

  it('exige al menos un campo con contenido', () => {
    const { fixture, el } = setup();
    http.expectOne(URL).flush({ current: null, history: [] });
    fixture.detectChanges();
    el.querySelector<HTMLButtonElement>('.sn-btn--gold')!.click();
    fixture.detectChanges();
    el.querySelector<HTMLFormElement>('sn-sheet form')!.dispatchEvent(new Event('submit'));
    fixture.detectChanges();
    http.expectNone((r) => r.method === 'POST');
    expect(el.querySelector('sn-sheet [role="alert"]')?.textContent).toContain('al menos un campo');
  });

  it('sin clinical:write no hay botón de edición', () => {
    const { fixture, el } = setup(false);
    http.expectOne(URL).flush({ current: ANAMNESIS, history: [] });
    fixture.detectChanges();
    expect(el.querySelector('.sn-btn--gold')).toBeNull();
  });
});
