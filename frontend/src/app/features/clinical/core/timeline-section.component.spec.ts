import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { AUTHOR } from './clinical-fixtures';
import { TimelineSectionComponent } from './timeline-section.component';

const URL = '/api/patients/p1/clinical-record/timeline';
const item = (title: string, type = 'ENCOUNTER') => ({
  type, at: '2026-12-11T15:00:00Z', author: AUTHOR, title, refType: null, refId: null, encounterId: null,
});

describe('TimelineSectionComponent', () => {
  let http: HttpTestingController;

  function setup() {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
    const fixture = TestBed.createComponent(TimelineSectionComponent);
    fixture.componentRef.setInput('patientId', 'p1');
    fixture.detectChanges();
    return { fixture, el: fixture.nativeElement as HTMLElement };
  }

  afterEach(() => http.verify());

  it('carga la primera página sin filtros y filtra por tipo', () => {
    const { fixture, el } = setup();
    const first = http.expectOne((r) => r.url === URL);
    expect(first.request.params.get('page')).toBe('0');
    expect(first.request.params.get('size')).toBe('20');
    expect(first.request.params.has('types')).toBe(false);
    first.flush({ items: [item('Evolución cerrada'), item('Anamnesis v3', 'ANAMNESIS')], page: 0, size: 20, totalElements: 2, totalPages: 1 });
    fixture.detectChanges();
    expect(el.textContent).toContain('Evolución cerrada');

    const boxes = Array.from(el.querySelectorAll<HTMLInputElement>('input[type="checkbox"]'));
    boxes.find((b) => b.parentElement?.textContent?.includes('Atenciones'))!.click();
    boxes.find((b) => b.parentElement?.textContent?.includes('Adendas'))!.click();
    const filtered = http.match((r) => r.url === URL);
    expect(filtered.length).toBe(2);
    expect(filtered[1].request.params.get('types')).toBe('ENCOUNTER,ADDENDUM');
    expect(filtered[1].request.params.get('page')).toBe('0');
    filtered[1].flush({ items: [], page: 0, size: 20, totalElements: 0, totalPages: 0 });
    fixture.detectChanges();
    expect(el.textContent).toContain('No hay movimientos para mostrar con estos filtros');
  });

  it('pagina con el paginador', () => {
    const { fixture, el } = setup();
    http.expectOne((r) => r.url === URL).flush({ items: [item('A')], page: 0, size: 20, totalElements: 30, totalPages: 2 });
    fixture.detectChanges();
    Array.from(el.querySelectorAll<HTMLButtonElement>('sn-pager button')).find((b) => b.textContent?.includes('Siguiente'))!.click();
    const next = http.expectOne((r) => r.url === URL);
    expect(next.request.params.get('page')).toBe('1');
    next.flush({ items: [item('B')], page: 1, size: 20, totalElements: 30, totalPages: 2 });
  });

  it('error con reintento', () => {
    const { fixture, el } = setup();
    http.expectOne((r) => r.url === URL).flush({}, { status: 500, statusText: 'Error' });
    fixture.detectChanges();
    expect(el.querySelector('[role="alert"]')).not.toBeNull();
  });
});
