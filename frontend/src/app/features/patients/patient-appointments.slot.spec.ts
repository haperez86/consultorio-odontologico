import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { signInWith } from '../../core/auth/testing';
import { fakeAppointment } from '../agenda/testing';
import { PatientAppointmentsSlot } from './patient-appointments.slot';

describe('PatientAppointmentsSlot', () => {
  let http: HttpTestingController;

  function setup(permissions: string[]) {
    TestBed.configureTestingModule({ providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
    signInWith(permissions);
    const fixture = TestBed.createComponent(PatientAppointmentsSlot);
    fixture.componentRef.setInput('patientId', 'p1');
    fixture.detectChanges();
    const reqs = http.match((r) => r.url === '/api/appointments');
    expect(reqs.length).toBe(2);
    reqs.forEach((r) => expect(r.request.params.get('patientId')).toBe('p1'));
    return { fixture, el: fixture.nativeElement as HTMLElement, reqs };
  }

  afterEach(() => http.verify());

  it('lista próximas y recientes y ofrece "Nueva cita" con ?patientId=', () => {
    const { fixture, el, reqs } = setup(['appointment:read', 'appointment:write']);
    reqs[0].flush([fakeAppointment({ id: 'a1' })]);
    reqs[1].flush([fakeAppointment({ id: 'a0', status: 'COMPLETADA' })]);
    fixture.detectChanges();
    expect(el.querySelector('a[href="/citas/a1"]')).not.toBeNull();
    expect(el.querySelector('a[href="/citas/a0"]')).not.toBeNull();
    expect(el.querySelector('a[href="/agenda/nueva?patientId=p1"]')).not.toBeNull();
    expect(el.textContent).not.toContain('Paciente Prueba'); // la ficha ya identifica al paciente
  });

  it('estado vacío y sin "Nueva cita" sin permiso de escritura', () => {
    const { fixture, el, reqs } = setup(['appointment:read']);
    reqs.forEach((r) => r.flush([]));
    fixture.detectChanges();
    expect(el.textContent).toContain('no tiene citas');
    expect(el.querySelector('a[href^="/agenda/nueva"]')).toBeNull();
  });

  it('error con reintento', () => {
    const { fixture, el, reqs } = setup(['appointment:read']);
    reqs[0].flush(null, { status: 500, statusText: 'Server Error' });
    reqs[1].flush([]);
    fixture.detectChanges();
    expect(el.querySelector('[role="alert"]')).not.toBeNull();
  });
});
