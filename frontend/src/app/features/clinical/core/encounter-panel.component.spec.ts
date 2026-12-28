import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { AUTHOR, encounterDetail } from './clinical-fixtures';
import { EncounterPanelComponent } from './encounter-panel.component';

const BASE = '/api/patients/p1/clinical-record';

function type(el: HTMLElement, selector: string, value: string): void {
  const input = el.querySelector<HTMLInputElement | HTMLTextAreaElement>(selector)!;
  input.value = value;
  input.dispatchEvent(new Event('input'));
}

describe('EncounterPanelComponent', () => {
  let http: HttpTestingController;

  function setup(opts: { canWrite?: boolean; canClose?: boolean; userId?: number } = {}) {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
    const fixture = TestBed.createComponent(EncounterPanelComponent);
    fixture.componentRef.setInput('patientId', 'p1');
    fixture.componentRef.setInput('encounterId', 'e1');
    fixture.componentRef.setInput('canWrite', opts.canWrite ?? true);
    fixture.componentRef.setInput('canClose', opts.canClose ?? true);
    fixture.componentRef.setInput('userId', opts.userId ?? AUTHOR.id);
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    const flushDetail = (body: object) => {
      http.expectOne(`${BASE}/encounters/e1`).flush(body);
      fixture.detectChanges();
    };
    return { fixture, el, flushDetail };
  }

  afterEach(() => {
    http.match((r) => r.url.endsWith('/consent-status'));
    http.verify();
  });

  it('atención abierta del autor: panel "Atención en curso" con formularios por bloques', () => {
    const { el, flushDetail } = setup();
    flushDetail(encounterDetail());
    expect(el.textContent).toContain('Atención en curso');
    expect(el.querySelector('#enc-reason')).not.toBeNull();
    expect(el.querySelector('#exam-extraoral')).not.toBeNull();
    expect(el.textContent).toContain('Cerrar atención');
  });

  it('guarda las notas con la versión vigente y recarga la atención', () => {
    const { fixture, el, flushDetail } = setup();
    flushDetail(encounterDetail());
    type(el, '#enc-find', 'Caries oclusal');
    fixture.detectChanges();
    el.querySelector<HTMLFormElement>('form')!.dispatchEvent(new Event('submit'));
    const put = http.expectOne((r) => r.method === 'PUT' && r.url === `${BASE}/encounters/e1`);
    expect(put.request.body).toEqual({ reason: 'Dolor en molar', findings: 'Caries oclusal', version: 3 });
    put.flush({});
    flushDetail(encounterDetail({ version: 4, findings: 'Caries oclusal' }));
    expect(el.textContent).toContain('Notas guardadas.');
  });

  it('409 al guardar muestra el mensaje del backend', () => {
    const { fixture, el, flushDetail } = setup();
    flushDetail(encounterDetail());
    type(el, '#enc-find', 'x');
    el.querySelector<HTMLFormElement>('form')!.dispatchEvent(new Event('submit'));
    http.expectOne((r) => r.method === 'PUT').flush(
      { detail: 'El registro cambió mientras lo editabas. Recarga e inténtalo de nuevo.' },
      { status: 409, statusText: 'Conflict' },
    );
    fixture.detectChanges();
    expect(el.querySelector('[role="alert"]')?.textContent).toContain('El registro cambió mientras lo editabas');
  });

  it('cierra la atención con confirmación y queda bloqueada para edición', () => {
    const { fixture, el, flushDetail } = setup();
    flushDetail(encounterDetail({ findings: 'Caries' }));
    const closeBtn = Array.from(el.querySelectorAll<HTMLButtonElement>('button')).find((b) => b.textContent?.trim() === 'Cerrar atención')!;
    closeBtn.click();
    fixture.detectChanges();
    // Sin confirmar no se cierra nada.
    http.expectNone((r) => r.url.endsWith('/close'));
    expect(el.querySelector('sn-sheet')?.textContent).toContain('ya no podrá modificarse');
    Array.from(el.querySelectorAll<HTMLButtonElement>('sn-sheet button')).find((b) => b.textContent?.includes('Confirmar cierre'))!.click();
    const post = http.expectOne(`${BASE}/encounters/e1/close`);
    expect(post.request.body).toEqual({ version: 3 });
    post.flush({});
    flushDetail(encounterDetail({ status: 'CLOSED', closedAt: '2026-12-11T16:00:00Z', closedBy: AUTHOR, findings: 'Caries' }));
    expect(el.textContent).toContain('Atención cerrada');
    expect(el.querySelector('textarea')).toBeNull();
    expect(el.textContent).not.toContain('Guardar notas');
    expect(el.textContent).not.toContain('Registrar procedimiento');
  });

  it('error 409 del cierre se muestra en la hoja', () => {
    const { fixture, el, flushDetail } = setup();
    flushDetail(encounterDetail());
    Array.from(el.querySelectorAll<HTMLButtonElement>('button')).find((b) => b.textContent?.trim() === 'Cerrar atención')!.click();
    fixture.detectChanges();
    Array.from(el.querySelectorAll<HTMLButtonElement>('sn-sheet button')).find((b) => b.textContent?.includes('Confirmar cierre'))!.click();
    http.expectOne(`${BASE}/encounters/e1/close`).flush(
      { detail: 'Completa al menos los procedimientos o los hallazgos antes de cerrar.' },
      { status: 409, statusText: 'Conflict' },
    );
    fixture.detectChanges();
    expect(el.querySelector('sn-sheet [role="alert"]')?.textContent).toContain('Completa al menos los procedimientos');
  });

  it('atención cerrada: sin formularios; con clinical:close permite agregar una adenda', () => {
    const { fixture, el, flushDetail } = setup();
    flushDetail(encounterDetail({ status: 'CLOSED', closedAt: '2026-12-11T16:00:00Z', closedBy: AUTHOR, findings: 'Caries' }));
    expect(el.querySelector('textarea')).toBeNull();
    expect(el.textContent).toContain('Los cambios posteriores se documentan como adendas');
    Array.from(el.querySelectorAll<HTMLButtonElement>('button')).find((b) => b.textContent?.trim() === 'Agregar adenda')!.click();
    fixture.detectChanges();
    type(el, '#add-reason', 'Aclaración de hallazgo');
    type(el, '#add-content', 'La caries es de la pieza 16.');
    el.querySelector<HTMLFormElement>('sn-sheet form')!.dispatchEvent(new Event('submit'));
    const post = http.expectOne(`${BASE}/addenda`);
    expect(post.request.body).toEqual({
      targetType: 'ENCOUNTER', targetId: 'e1', reason: 'Aclaración de hallazgo', content: 'La caries es de la pieza 16.',
    });
    post.flush({});
    flushDetail(encounterDetail({
      status: 'CLOSED', closedAt: '2026-12-11T16:00:00Z', closedBy: AUTHOR,
      addenda: [{ id: 'ad1', targetType: 'ENCOUNTER', targetId: 'e1', reason: 'Aclaración de hallazgo', content: 'La caries es de la pieza 16.', createdAt: '2026-12-11T17:00:00Z', author: AUTHOR }],
    }));
    expect(el.textContent).toContain('La caries es de la pieza 16.');
  });

  it('atención cerrada sin clinical:close no ofrece adenda', () => {
    const { el, flushDetail } = setup({ canClose: false });
    flushDetail(encounterDetail({ status: 'CLOSED', closedAt: '2026-12-11T16:00:00Z', closedBy: AUTHOR }));
    expect(el.textContent).not.toContain('Agregar adenda');
  });

  it('atención abierta de otro profesional es de solo lectura', () => {
    const { el, flushDetail } = setup({ userId: 99 });
    flushDetail(encounterDetail());
    expect(el.textContent).toContain('Solo el profesional que abrió la atención puede modificarla');
    expect(el.querySelector('textarea')).toBeNull();
    expect(el.textContent).not.toContain('Cerrar atención');
  });

  it('registra un procedimiento vinculado a un ítem del plan', () => {
    const { fixture, el, flushDetail } = setup();
    flushDetail(encounterDetail());
    Array.from(el.querySelectorAll<HTMLButtonElement>('button')).find((b) => b.textContent?.trim() === 'Registrar procedimiento')!.click();
    fixture.detectChanges();
    http.expectOne(`${BASE}/treatment-plans`).flush([{ id: 'pl1', title: 'Plan inicial', status: 'PROPUESTO' }]);
    http.expectOne(`${BASE}/treatment-plans/pl1`).flush({
      id: 'pl1', title: 'Plan inicial', status: 'PROPUESTO',
      items: [
        { id: 'it1', seq: 1, description: 'Resina pieza 16', status: 'PENDIENTE' },
        { id: 'it2', seq: 2, description: 'Limpieza', status: 'REALIZADO' },
      ],
    });
    fixture.detectChanges();
    expect(el.querySelectorAll('#proc-item option').length).toBe(2); // "Sin vincular" + un ítem abierto
    type(el, '#proc-desc', 'Resina oclusal');
    const select = el.querySelector<HTMLSelectElement>('#proc-item')!;
    select.value = 'it1';
    select.dispatchEvent(new Event('change'));
    fixture.detectChanges();
    el.querySelector<HTMLInputElement>('sn-sheet input[type="checkbox"]')!.click();
    el.querySelector<HTMLFormElement>('sn-sheet form')!.dispatchEvent(new Event('submit'));
    const post = http.expectOne(`${BASE}/encounters/e1/procedures`);
    expect(post.request.body).toEqual({ description: 'Resina oclusal', treatmentItemId: 'it1', completesItem: true });
    post.flush({});
    flushDetail(encounterDetail());
  });
});
