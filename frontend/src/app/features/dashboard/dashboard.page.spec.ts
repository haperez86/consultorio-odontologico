import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { signInWith } from '../../core/auth/testing';
import { DashboardResponse } from '../agenda/agenda.models';
import { DashboardPage } from './dashboard.page';

const APPT = { id: 'a1', startsAt: '2026-12-11T13:00:00Z', endsAt: '2026-12-11T13:30:00Z', patientName: 'Paciente Prueba', serviceName: 'Limpieza de prueba', status: 'CONFIRMADA', reminderStatus: 'SCHEDULED' };

function data(overrides: Partial<DashboardResponse> = {}): DashboardResponse {
  return {
    date: '2026-12-11',
    timezone: 'America/Bogota',
    today: { total: 1, byStatus: { CONFIRMADA: 1 }, appointments: [APPT as never], next: APPT as never },
    pendingConfirmation: { count: 1, items: [{ ...APPT, id: 'a2', status: 'PENDIENTE_CONFIRMACION' } as never] },
    remindersBlocked: 2,
    minorsWithoutRepresentative: 3,
    ...overrides,
  };
}

describe('DashboardPage', () => {
  let http: HttpTestingController;

  function setup(permissions: string[]) {
    TestBed.configureTestingModule({
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()],
    });
    http = TestBed.inject(HttpTestingController);
    signInWith(permissions);
    const fixture = TestBed.createComponent(DashboardPage);
    fixture.detectChanges();
    http.match('/api/public/branding').forEach((r) => r.flush({ clinicName: 'Consultorio de Prueba', productName: 'X' }));
    return { fixture, el: fixture.nativeElement as HTMLElement };
  }

  afterEach(() => http.verify());

  it('muestra tarjetas accionables con enlaces a cada cita', () => {
    const { fixture, el } = setup(['dashboard:read', 'appointment:read', 'appointment:write', 'patient:read', 'patient:write']);
    http.expectOne('/api/dashboard').flush(data());
    fixture.detectChanges();
    expect(el.textContent).toContain('Citas de hoy');
    expect(el.textContent).toContain('08:00 – 08:30');
    expect(el.querySelectorAll('a[href="/citas/a1"]').length).toBe(2); // hoy + próxima
    expect(el.querySelector('a[href="/citas/a2"]')).not.toBeNull();
    expect(el.textContent).toContain('Recordatorios bloqueados');
    expect(el.textContent).toContain('Menores sin representante');
    expect(el.querySelector('a[href="/agenda/nueva"]')).not.toBeNull();
    expect(el.querySelector('a[href="/pacientes"]')).not.toBeNull();
    expect(el.querySelector('a[href="/pacientes/nuevo"]')).not.toBeNull();
    expect(el.textContent).not.toContain('Sonrisa');
  });

  it('oculta menores sin representante si el valor es null y alertas en cero', () => {
    const { fixture, el } = setup(['dashboard:read']);
    http.expectOne('/api/dashboard').flush(data({ minorsWithoutRepresentative: null, remindersBlocked: 0 }));
    fixture.detectChanges();
    expect(el.textContent).not.toContain('Menores sin representante');
    expect(el.textContent).not.toContain('Recordatorios bloqueados');
    expect(el.querySelector('a[href="/agenda/nueva"]')).toBeNull();
  });

  it('estado vacío del día', () => {
    const { fixture, el } = setup(['dashboard:read']);
    http.expectOne('/api/dashboard').flush(data({ today: { total: 0, byStatus: {}, appointments: [], next: null } }));
    fixture.detectChanges();
    expect(el.textContent).toContain('No hay citas programadas para hoy.');
    expect(el.textContent).toContain('No hay más citas hoy.');
  });

  it('error con reintento', () => {
    const { fixture, el } = setup(['dashboard:read']);
    http.expectOne('/api/dashboard').flush(null, { status: 500, statusText: 'Server Error' });
    fixture.detectChanges();
    expect(el.querySelector('[role="alert"]')).not.toBeNull();
    (el.querySelector('sn-state button') as HTMLElement).click();
    http.expectOne('/api/dashboard').flush(data());
  });

  it('sin dashboard:read no consulta el panel y solo ofrece accesos', () => {
    const { el } = setup(['patient:read']);
    http.expectNone('/api/dashboard');
    expect(el.querySelector('a[href="/pacientes"]')).not.toBeNull();
  });
});
