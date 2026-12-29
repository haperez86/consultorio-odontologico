import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { AUTHOR, OPEN_ENCOUNTER, encounterDetail } from './clinical-fixtures';
import { EncountersSectionComponent } from './encounters-section.component';

const BASE = '/api/patients/p1/clinical-record';
const PAGE = (items: object[]) => ({ items, page: 0, size: 10, totalElements: items.length, totalPages: 1 });

describe('EncountersSectionComponent', () => {
  let http: HttpTestingController;

  function setup(canWrite = true) {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
    const fixture = TestBed.createComponent(EncountersSectionComponent);
    fixture.componentRef.setInput('patientId', 'p1');
    fixture.componentRef.setInput('canWrite', canWrite);
    fixture.componentRef.setInput('canClose', true);
    fixture.componentRef.setInput('userId', AUTHOR.id);
    fixture.detectChanges();
    return { fixture, el: fixture.nativeElement as HTMLElement };
  }

  const appointments = (list: object[] = []) => http.expectOne(`${BASE}/encounters/appointment-options`).flush(list);

  afterEach(() => {
    http.match((r) => r.url.endsWith('/consent-status'));
    http.verify();
  });

  it('lista vacía ofrece abrir una atención', () => {
    const { fixture, el } = setup();
    http.expectOne((r) => r.url === `${BASE}/encounters`).flush(PAGE([]));
    fixture.detectChanges();
    expect(el.textContent).toContain('Aún no hay atenciones registradas');
    expect(el.textContent).toContain('Abrir atención');
  });

  it('sin clinical:write no se puede abrir atención', () => {
    const { fixture, el } = setup(false);
    http.expectOne((r) => r.url === `${BASE}/encounters`).flush(PAGE([]));
    fixture.detectChanges();
    expect(el.querySelector('.sn-btn--gold')).toBeNull();
  });

  it('abre una atención con su motivo y entra al panel "Atención en curso"', () => {
    const { fixture, el } = setup();
    http.expectOne((r) => r.url === `${BASE}/encounters`).flush(PAGE([]));
    fixture.detectChanges();
    el.querySelector<HTMLButtonElement>('.sn-btn--gold')!.click();
    appointments();
    fixture.detectChanges();
    const textarea = el.querySelector<HTMLTextAreaElement>('#new-enc-reason')!;
    textarea.value = 'Dolor en molar';
    textarea.dispatchEvent(new Event('input'));
    el.querySelector<HTMLFormElement>('sn-sheet form')!.dispatchEvent(new Event('submit'));
    const post = http.expectOne((r) => r.method === 'POST' && r.url === `${BASE}/encounters`);
    expect(post.request.body).toEqual({ reason: 'Dolor en molar' });
    post.flush(OPEN_ENCOUNTER);
    fixture.detectChanges();
    http.expectOne(`${BASE}/encounters/e1`).flush(encounterDetail());
    fixture.detectChanges();
    expect(el.textContent).toContain('Atención en curso');
  });

  it.each([
    ['una sola cita se liga sola', [{ id: 'a1', startsAt: '2026-12-28T14:00:00Z', serviceName: 'Resina' }], null, 'a1'],
    ['con varias hay que elegir', [{ id: 'a1', startsAt: '2026-12-28T14:00:00Z', serviceName: null }, { id: 'a2', startsAt: '2026-12-28T15:00:00Z', serviceName: null }], 'a2', 'a2'],
  ])('%s', (_name, list, choose, sent) => {
    const { fixture, el } = setup();
    http.expectOne((r) => r.url === `${BASE}/encounters`).flush(PAGE([]));
    fixture.detectChanges();
    el.querySelector<HTMLButtonElement>('.sn-btn--gold')!.click();
    appointments(list);
    fixture.detectChanges();
    const textarea = el.querySelector<HTMLTextAreaElement>('#new-enc-reason')!;
    textarea.value = 'Control';
    textarea.dispatchEvent(new Event('input'));
    const submit = () => el.querySelector<HTMLFormElement>('sn-sheet form')!.dispatchEvent(new Event('submit'));
    if (choose) {
      submit();
      http.expectNone((r) => r.method === 'POST');
      const select = el.querySelector<HTMLSelectElement>('#new-enc-appointment')!;
      select.value = choose;
      select.dispatchEvent(new Event('change'));
      fixture.detectChanges();
    }
    submit();
    const post = http.expectOne((r) => r.method === 'POST');
    expect(post.request.body).toEqual({ reason: 'Control', appointmentId: sent });
    post.flush({ detail: 'x' }, { status: 409, statusText: 'Conflict' });
  });

  it('409 por atención ya abierta muestra el mensaje del backend', () => {
    const { fixture, el } = setup();
    http.expectOne((r) => r.url === `${BASE}/encounters`).flush(PAGE([]));
    fixture.detectChanges();
    el.querySelector<HTMLButtonElement>('.sn-btn--gold')!.click();
    appointments();
    fixture.detectChanges();
    const textarea = el.querySelector<HTMLTextAreaElement>('#new-enc-reason')!;
    textarea.value = 'Control';
    textarea.dispatchEvent(new Event('input'));
    el.querySelector<HTMLFormElement>('sn-sheet form')!.dispatchEvent(new Event('submit'));
    http.expectOne((r) => r.method === 'POST').flush(
      { detail: 'Ya hay una atención abierta para este paciente.' },
      { status: 409, statusText: 'Conflict' },
    );
    fixture.detectChanges();
    expect(el.querySelector('sn-sheet [role="alert"]')?.textContent).toContain('Ya hay una atención abierta para este paciente.');
  });

  it('lista atenciones y abre el detalle de una cerrada', () => {
    const { fixture, el } = setup();
    http.expectOne((r) => r.url === `${BASE}/encounters`).flush(
      PAGE([{ ...OPEN_ENCOUNTER, id: 'e9', status: 'CLOSED', closedAt: '2026-12-11T16:00:00Z' }]),
    );
    fixture.detectChanges();
    expect(el.textContent).toContain('Cerrada');
    el.querySelector<HTMLButtonElement>('.sn-item-card button')!.click();
    fixture.detectChanges();
    http.expectOne(`${BASE}/encounters/e9`).flush(encounterDetail({ id: 'e9', status: 'CLOSED', closedAt: '2026-12-11T16:00:00Z', closedBy: AUTHOR }));
    fixture.detectChanges();
    expect(el.textContent).toContain('Atención cerrada');
  });
});
