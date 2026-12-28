import { Location } from '@angular/common';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { Router, provideRouter, withComponentInputBinding } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { signInWith } from '../../core/auth/testing';
import { DashboardPage } from '../dashboard/dashboard.page';
import { todayKey } from './agenda-dates';
import { AgendaPage } from './agenda.page';
import { ConfirmationResponse, DashboardResponse } from './agenda.models';
import { AppointmentDetailPage } from './appointment-detail.page';
import { AppointmentOrigin } from './appointment-origin.service';
import { fakeAppointment, fakeDetail } from './testing';

@Component({ template: 'Ficha' })
class PatientStub {}

const today = todayKey();
const LIST = [
  fakeAppointment({ id: 'r1', startsAt: `${today}T13:00:00Z`, endsAt: `${today}T13:30:00Z`, status: 'CONFIRMADA', confirmation: { status: 'RECHAZADA' } as ConfirmationResponse }),
  fakeAppointment({ id: 'n1', startsAt: `${today}T14:00:00Z`, endsAt: `${today}T14:30:00Z`, status: 'NO_ASISTIO' }),
  fakeAppointment({ id: 'x1', startsAt: `${today}T15:00:00Z`, endsAt: `${today}T15:30:00Z`, status: 'CANCELADA' }),
];
const DAY: DashboardResponse = {
  date: today, timezone: 'America/Bogota',
  today: { total: 1, byStatus: {}, next: null, appointments: [{ id: 'z1', startsAt: `${today}T13:00:00Z`, endsAt: `${today}T13:30:00Z`, patientName: 'Paciente Prueba', serviceName: null, status: 'COMPLETADA', reminderStatus: null }] },
  pendingConfirmation: { count: 0, items: [] }, remindersBlocked: 0, minorsWithoutRepresentative: 0, documentsAwaitingSignature: null, activeTreatments: null, outstandingBalance: null,
};

describe('ida y regreso entre Panel, Agenda y cita', () => {
  let http: HttpTestingController;
  let harness: RouterTestingHarness;
  let location: Location;
  let router: Router;

  beforeEach(async () => {
    TestBed.configureTestingModule({
      providers: [
        provideRouter(
          [
            { path: '', pathMatch: 'full', component: DashboardPage },
            { path: 'agenda', component: AgendaPage },
            { path: 'citas/:id', component: AppointmentDetailPage },
            { path: 'pacientes/:id', component: PatientStub },
          ],
          withComponentInputBinding(),
        ),
        provideHttpClient(),
        provideHttpClientTesting(),
      ],
    });
    http = TestBed.inject(HttpTestingController);
    location = TestBed.inject(Location);
    router = TestBed.inject(Router);
    router.setUpLocationChangeListener();
    TestBed.inject(AppointmentOrigin); // en la aplicación lo crea la barra de navegación
    signInWith(['dashboard:read', 'appointment:read', 'appointment:write']);
    harness = await RouterTestingHarness.create();
  });

  const el = () => harness.routeNativeElement!.parentElement!;
  const settle = async () => {
    await harness.fixture.whenStable();
    for (const r of http.match(() => true)) {
      if (r.cancelled) {
        continue;
      }
      const url = r.request.url;
      const id = /^\/api\/appointments\/(\w+)$/.exec(url)?.[1];
      r.flush(url === '/api/appointments' ? LIST : id ? fakeDetail({ id }) : url === '/api/dashboard' ? DAY : { timezone: 'America/Bogota' });
    }
    harness.detectChanges();
    await harness.fixture.whenStable();
  };
  const go = async (url: string) => {
    await harness.navigateByUrl(url);
    await settle();
  };
  const click = async (selector: string) => {
    el().querySelector<HTMLElement>(selector)!.click();
    await settle();
    await settle();
  };
  const back = () => el().querySelector<HTMLAnchorElement>('.back a')!;
  const rows = () => Array.from(el().querySelectorAll('sn-appointment-row a')).map((a) => a.getAttribute('href'));

  it('desde Agenda regresa a la Agenda con vista, fecha y filtros', async () => {
    const url = `/agenda?vista=lista&hasta=${today}&estado=CONFIRMADA&respuesta=rechazo`;
    await go(url);
    expect(rows()).toEqual(['/citas/r1']);
    await click('sn-appointment-row a');
    expect(router.url).toBe('/citas/r1');
    expect(back().textContent).toContain('Volver a la agenda');
    await click('.back a');
    expect(router.url).toBe(url);
    expect(rows()).toEqual(['/citas/r1']);
    expect(el().querySelector<HTMLSelectElement>('#agenda-status')!.value).toBe('CONFIRMADA');
    expect(el().querySelector<HTMLInputElement>('#agenda-to')!.value).toBe(today);
  });

  it('desde el Panel regresa al Panel con lo que estaba desplegado', async () => {
    await go('/agenda?vista=lista');
    await go('/?ver=finalizadas');
    await click('#dash-closed a');
    expect(back().textContent).toContain('Volver al panel');
    await click('.back a');
    expect(router.url).toBe('/?ver=finalizadas');
    expect(el().querySelector<HTMLElement>('#dash-closed')!.hidden).toBe(false);
  });

  it('con «Atrás» y «Adelante» cada cita recuerda su propio origen', async () => {
    await go('/');
    await go('/citas/z1');
    await go('/agenda?vista=mes');
    location.back();
    await new Promise((r) => setTimeout(r)); // el enrutador atiende «Atrás» en la siguiente tarea
    await settle();
    await settle();
    expect(router.url).toBe('/citas/z1');
    expect(back().textContent).toContain('Volver al panel');
  });

  it('pasar a la cita reprogramada carga la nueva y conserva el origen', async () => {
    await go('/pacientes/p1');
    await go('/citas/a1');
    await harness.navigateByUrl('/citas/b2');
    harness.detectChanges();
    const req = http.expectOne('/api/appointments/b2');
    expect(el().querySelector('h1')).toBeNull(); // no se muestra la cita anterior con acciones sobre la nueva
    req.flush(fakeDetail({ id: 'b2', patient: { id: 'p1', firstName: 'Otra', lastName: 'Cita' } }));
    harness.detectChanges();
    expect(el().querySelector('h1')!.textContent).toContain('Otra Cita');
    expect(back().textContent).toContain('Volver al paciente');
    expect(back().getAttribute('href')).toBe('/pacientes/p1');
  });

  it('sin origen conocido regresa a la Agenda', async () => {
    await go('/citas/a1');
    expect(back().getAttribute('href')).toBe('/agenda');
  });

  it('los filtros quedan en la dirección sin llenar el historial, y «Agenda» en el menú los reinicia', async () => {
    await go('/agenda');
    const box = el().querySelector<HTMLInputElement>('.opt input')!;
    box.click();
    await settle();
    expect(router.url).toBe('/agenda?canceladas=1');
    const select = el().querySelector<HTMLSelectElement>('#agenda-status')!;
    select.value = 'NO_ASISTIO';
    select.dispatchEvent(new Event('change'));
    await settle();
    expect(router.url).toBe('/agenda?canceladas=1&estado=NO_ASISTIO');
    expect(el().querySelectorAll('.cal__col .appt').length).toBe(1);
    await go('/agenda');
    expect(router.url).toBe('/agenda');
    expect(el().querySelectorAll('.cal__col .appt').length).toBe(2);
    expect(el().querySelector<HTMLSelectElement>('#agenda-status')!.value).toBe('');
  });
});
