import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { AuditPage } from './audit.page';

const EVENT = {
  id: 1, occurredAt: '2026-12-11T15:00:00Z', eventType: 'PATIENT_VIEWED', outcome: 'SUCCESS', actorUserId: 'u1',
  actorEmail: 'usuario@example.test', targetUserId: null, ipAddress: '127.0.0.1', details: { patientId: 'identificador-interno' },
};
const page = (items: object[], totalPages = 1, number = 0) => ({ items, page: number, size: 20, totalElements: items.length, totalPages });

describe('AuditPage', () => {
  let http: HttpTestingController;

  function setup() {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
    const fixture = TestBed.createComponent(AuditPage);
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    const next = () => http.expectOne((r) => r.url === '/api/admin/audit-events');
    const set = (selector: string, value: string) => {
      const control = el.querySelector<HTMLInputElement | HTMLSelectElement>(selector)!;
      control.value = value;
      control.dispatchEvent(new Event(control.tagName === 'SELECT' ? 'change' : 'input'));
    };
    const apply = () => el.querySelector('form')!.dispatchEvent(new Event('submit'));
    return { fixture, el, next, set, apply };
  }

  afterEach(() => http.verify());

  it('lista los eventos en español sin mostrar los detalles del registro', () => {
    const { fixture, el, next } = setup();
    next().flush(page([EVENT]));
    fixture.detectChanges();
    expect(el.textContent).toContain('Paciente consultado');
    expect(el.textContent).toContain('usuario@example.test');
    expect(el.textContent).not.toContain('identificador-interno');
  });

  it('filtra por tipo, usuario y fechas, y vuelve a la primera página', () => {
    const { fixture, el, next, set, apply } = setup();
    next().flush(page([EVENT], 3));
    fixture.detectChanges();
    Array.from(el.querySelectorAll<HTMLButtonElement>('sn-pager button'))[1].click();
    const second = next();
    expect(second.request.params.get('page')).toBe('1');
    second.flush(page([EVENT], 3, 1));
    set('#audit-type', 'LOGIN_FAILURE');
    set('#audit-actor', ' usuario ');
    set('#audit-from', '2026-12-01');
    set('#audit-to', '2026-12-02');
    apply();
    const params = next().request.params;
    expect(params.get('page')).toBe('0');
    expect(params.get('eventType')).toBe('LOGIN_FAILURE');
    expect(params.get('actor')).toBe('usuario');
    expect(params.get('from')).toBe('2026-12-01T05:00:00.000Z');
    // "Hasta" incluye el día completo.
    expect(params.get('to')).toBe('2026-12-03T05:00:00.000Z');
  });

  it('sin resultados lo dice, y ante un error permite reintentar', () => {
    const { fixture, el, next } = setup();
    next().flush(null, { status: 500, statusText: 'Error' });
    fixture.detectChanges();
    Array.from(el.querySelectorAll<HTMLButtonElement>('button')).find((b) => b.textContent?.includes('Reintentar'))!.click();
    next().flush(page([], 0));
    fixture.detectChanges();
    expect(el.textContent).toContain('No hay eventos con estos filtros.');
  });
});
