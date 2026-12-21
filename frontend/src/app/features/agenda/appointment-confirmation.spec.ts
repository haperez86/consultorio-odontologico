import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { signInWith } from '../../core/auth/testing';
import { AppointmentCardComponent } from './appointment-card.component';
import { AppointmentDetailPage } from './appointment-detail.page';
import { ConfirmationResponse } from './agenda.models';
import { fakeAppointment, fakeDetail } from './testing';

function confirmation(overrides: Partial<ConfirmationResponse> = {}): ConfirmationResponse {
  return {
    id: 'c1', status: 'PENDIENTE', statusReason: null, requestedAt: '2026-12-10T13:00:00Z', expiresAt: '2026-12-11T12:00:00Z',
    respondedAt: null, overdue: false, messageCount: 1, lastMessageStatus: 'DELIVERED', lastMessageBlockedReason: null,
    lastMessageErrorCode: null, lastMessageAt: '2026-12-10T13:00:00Z', lastSentAt: '2026-12-10T13:00:05Z',
    lastDeliveredAt: '2026-12-10T13:00:09Z', lastReadAt: null, ...overrides,
  };
}

describe('AppointmentCardComponent: patient confirmation', () => {
  function render(overrides: object) {
    TestBed.resetTestingModule(); // several renders per test
    TestBed.configureTestingModule({ providers: [provideRouter([])] });
    const fixture = TestBed.createComponent(AppointmentCardComponent);
    fixture.componentRef.setInput('appointment', fakeAppointment(overrides));
    fixture.componentRef.setInput('timeZone', 'America/Bogota');
    fixture.detectChanges();
    return (fixture.nativeElement as HTMLElement).textContent ?? '';
  }

  it('shows the answer next to, and apart from, the operational status', () => {
    const text = render({ status: 'PROGRAMADA', confirmation: confirmation({ status: 'RECHAZADA', respondedAt: '2026-12-10T14:00:00Z' }) });
    expect(text).toContain('Programada');
    expect(text).toContain('Paciente rechazó');
  });

  it('flags a request nobody answered and one that could not be sent', () => {
    expect(render({ confirmation: confirmation({ overdue: true }) })).toContain('Sin respuesta');
    expect(render({ confirmation: confirmation({ status: 'SIN_CONTACTO' }) })).toContain('Sin contacto');
  });

  it('shows nothing for an appointment without a request or one that no longer applies', () => {
    const none = render({ confirmation: null });
    for (const label of ['Paciente confirmó', 'Paciente rechazó', 'Esperando respuesta', 'Sin respuesta', 'Sin contacto']) {
      expect(none).not.toContain(label);
    }
    expect(render({ status: 'CANCELADA', confirmation: confirmation({ status: 'CONFIRMADA' }) })).not.toContain('Paciente confirmó');
  });
});

describe('AppointmentDetailPage: patient confirmation', () => {
  let http: HttpTestingController;

  function setup(overrides: object) {
    TestBed.configureTestingModule({ providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
    signInWith(['appointment:read']);
    const fixture = TestBed.createComponent(AppointmentDetailPage);
    fixture.componentRef.setInput('id', 'a1');
    fixture.detectChanges();
    http.expectOne('/api/appointments/a1').flush(fakeDetail(overrides));
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  afterEach(() => http.verify());

  it('shows what was asked, how it was delivered and what the patient answered, labelled as its own section', () => {
    const el = setup({
      confirmation: confirmation({ status: 'CONFIRMADA', respondedAt: '2026-12-10T14:30:00Z', lastReadAt: '2026-12-10T13:30:00Z' }),
    });
    const section = el.querySelector('[aria-labelledby="appt-confirmation"]') as HTMLElement;
    expect(section.querySelector('h2')?.textContent).toContain('Confirmación del paciente');
    expect(section.textContent).toContain('Paciente confirmó');
    expect(section.textContent).toContain('Entregado');
    expect(section.textContent).toContain('Respondió');
    expect(section.textContent).toContain('Plazo para responder');
    expect(section.textContent).toContain('no cambia el estado de la cita');
    expect(section.querySelectorAll('sn-status-badge').length).toBe(1);
    expect(el.querySelectorAll('h1').length).toBe(1);
  });

  it('says plainly when the appointment has no request, and never calls the silence a confirmation', () => {
    const none = setup({ confirmation: null });
    expect(none.textContent).toContain('no tiene una solicitud de confirmación por WhatsApp');
  });

  it('shows an unanswered overdue request as such', () => {
    const el = setup({ confirmation: confirmation({ overdue: true }) });
    expect(el.textContent).toContain('Sin respuesta');
    expect(el.textContent).toContain('no se considera confirmada');
    expect(el.textContent).not.toContain('Sonrisa');
  });
});
