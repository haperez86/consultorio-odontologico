import { provideHttpClient, HttpErrorResponse } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { summary } from './clinical-fixtures';
import { SummarySectionComponent } from './summary-section.component';
import { ClinicalSummary } from '../clinical-record.models';

const URL = '/api/patients/p1/clinical-record/number';

describe('SummarySectionComponent · número de historia clínica', () => {
  const settle = async (f: { detectChanges(): void; whenStable(): Promise<unknown> }) => {
    f.detectChanges();
    await f.whenStable();
    f.detectChanges();
  };

  let http: HttpTestingController;

  function setup(overrides: Partial<ClinicalSummary>, canAssign = true) {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
    const fixture = TestBed.createComponent(SummarySectionComponent);
    fixture.componentRef.setInput('summary', summary(overrides));
    fixture.componentRef.setInput('patientId', 'p1');
    fixture.componentRef.setInput('canAssignNumber', canAssign);
    fixture.detectChanges();
    return { fixture, el: fixture.nativeElement as HTMLElement };
  }

  afterEach(() => http.verify());

  it('muestra el número y su origen, sin acción de asignar', () => {
    const { el } = setup({ recordNumber: 'H-4521', recordNumberSource: 'PHYSICAL' });
    expect(el.querySelector('[data-testid="record-number"]')!.textContent).toContain('H-4521');
    expect(el.textContent).toContain('De la historia física');
    expect(el.textContent).not.toContain('Asignar número');
  });

  it('una historia antigua queda «Sin número asignado» y el número no se inventa', () => {
    const { el } = setup({ recordNumber: null, recordNumberSource: null });
    expect(el.querySelector('[data-testid="record-number"]')!.textContent).toContain('Sin número asignado');
    http.expectNone(URL);
  });

  it('quien no puede escribir en la historia no ve la acción de asignar', () => {
    const { el } = setup({ recordNumber: null, recordNumberSource: null }, false);
    expect(el.textContent).toContain('Sin número asignado');
    expect(el.textContent).not.toContain('Asignar número…');
  });

  it('exige confirmar explícitamente antes de asignar el número automático', async () => {
    const { fixture, el } = setup({ recordNumber: null, recordNumberSource: null });
    (Array.from(el.querySelectorAll('button')).find((b) => b.textContent?.includes('Asignar número…')) as HTMLButtonElement).click();
    await settle(fixture);
    const submit = Array.from(el.querySelectorAll<HTMLButtonElement>('button[type="submit"]'))[0];
    expect(submit.disabled).toBe(true);
    el.querySelector<HTMLInputElement>('input[name="confirm"]')!.click();
    await settle(fixture);
    expect(submit.disabled).toBe(false);
    submit.click();
    const req = http.expectOne(URL);
    expect(req.request.body).toEqual({ mode: 'SEQUENCE', number: null, confirmed: true });
    req.flush(summary({ recordNumber: 'HC-000001', recordNumberSource: 'SEQUENCE' }));
  });

  it('el número físico no admite espacios y se envía tal cual con la confirmación', async () => {
    const { fixture, el } = setup({ recordNumber: null, recordNumberSource: null });
    (Array.from(el.querySelectorAll('button')).find((b) => b.textContent?.includes('Asignar número…')) as HTMLButtonElement).click();
    await settle(fixture);
    el.querySelector<HTMLInputElement>('input[value="PHYSICAL"]')!.click();
    await settle(fixture);
    const text = el.querySelector<HTMLInputElement>('input[name="number"]')!;
    const submit = el.querySelector<HTMLButtonElement>('button[type="submit"]')!;
    el.querySelector<HTMLInputElement>('input[name="confirm"]')!.click();
    text.value = 'H 4521';
    text.dispatchEvent(new Event('input'));
    await settle(fixture);
    expect(submit.disabled).toBe(true);
    text.value = 'H-4521';
    text.dispatchEvent(new Event('input'));
    await settle(fixture);
    expect(submit.disabled).toBe(false);
    submit.click();
    const req = http.expectOne(URL);
    expect(req.request.body).toEqual({ mode: 'PHYSICAL', number: 'H-4521', confirmed: true });
    req.flush({ detail: 'Ese número ya pertenece a otra historia clínica.' }, { status: 409, statusText: 'Conflict' });
    await settle(fixture);
    expect(el.querySelector('[role="alert"]')!.textContent).toContain('Ese número ya pertenece a otra historia clínica.');
    expect(HttpErrorResponse).toBeDefined();
  });

  it('declara una altura mínima táctil de 44 px para filas de opción, campos y botones (incluido el pequeño)', () => {
    const css = ((SummarySectionComponent as unknown as { ɵcmp: { styles: string[] } }).ɵcmp.styles ?? []).join('\n');
    expect(css).toMatch(/label[^{]*\{[^}]*min-height:\s*44px/);
    expect(css).toMatch(/\.sn-btn[^{]*\{[^}]*min-height:\s*44px/);
  });
});
