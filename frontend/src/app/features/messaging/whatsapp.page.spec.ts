import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { describe, expect, it } from 'vitest';
import { SessionService } from '../../core/auth/session.service';
import { Connection, MessageTemplate, MessagingSettings, OutboundMessage } from './messaging.models';
import { WhatsappPage } from './whatsapp.page';

const CONNECTION: Connection = {
  provider: 'SIMULATED', simulation: true, status: 'SIMULATED', displayPhone: null, displayName: null,
  wabaId: null, phoneNumberId: null, qualityRating: null, tokenConfigured: false, lastCheckedAt: null,
  readiness: 'SIMULATION_ACTIVE', realSendEnabled: false, appSecretConfigured: false, verifyTokenConfigured: false,
  allowedRecipients: 0, allowAnyRecipient: false, graphApiVersion: 'v24.0', lastCheckError: null,
  messagingEnabled: false, correlationDataEnabled: false,
};
const SETTINGS: MessagingSettings = {
  notificationsEnabled: false, notifyOnCreate: false, notifyOnCancel: false, notifyOnReschedule: false,
  remindersEnabled: false, reminderLeadMinutes: null, sendWindowStart: null, sendWindowEnd: null,
  simulationOutcome: 'DELIVER', maxAttempts: 3,
  reminderFollowupLeadMinutes: null, confirmationWindowMinutes: null, noResponseAction: 'MARK_EXPIRED',
};
const TEMPLATE: MessageTemplate = {
  id: 't-1', code: 'appointment_reminder', kind: 'REMINDER', metaName: null, language: 'es', category: 'UTILITY',
  approvalStatus: 'DRAFT', bodyPreview: 'Hola {{1}}, te recordamos tu cita.', variables: ['nombre'], active: true,
};
function message(over: Partial<OutboundMessage> = {}): OutboundMessage {
  return {
    id: 'm-1', kind: 'REMINDER', status: 'DELIVERED', simulated: true, provider: 'SIMULATED', patientId: 'p-1',
    patientName: 'Paciente Demo', appointmentId: 'a-1', toPhoneMasked: '+57 *** *** 1234', renderedText: null,
    attempts: 1, maxAttempts: 3, errorCode: null, errorDetail: null, blockedReason: null, scheduledFor: null,
    createdAt: '2026-12-16T10:00:00Z', sentAt: null, deliveredAt: null, providerMessageId: 'DEMO-1', ...over,
  };
}

function setup(permissions: string[], messages: OutboundMessage[] = [message()], settings = SETTINGS, connection = CONNECTION) {
  TestBed.configureTestingModule({
    providers: [
      provideRouter([]), provideHttpClient(), provideHttpClientTesting(),
      { provide: SessionService, useValue: { user: () => ({ id: 'me' }), hasPermission: (p: string) => permissions.includes(p) } },
    ],
  });
  const fixture = TestBed.createComponent(WhatsappPage);
  const http = TestBed.inject(HttpTestingController);
  fixture.detectChanges();
  http.expectOne('/api/messaging/connection').flush(connection);
  fixture.detectChanges();
  http.expectOne('/api/messaging/settings').flush(settings);
  http.expectOne('/api/messaging/templates').flush([TEMPLATE]);
  http.expectOne((r) => r.url === '/api/messaging/messages').flush(messages);
  fixture.detectChanges();
  return { fixture, http, el: fixture.nativeElement as HTMLElement };
}

describe('WhatsappPage', () => {
  it('separates a validated real connection from enabled real sending and never shows secrets', () => {
    const cloud: Connection = {
      ...CONNECTION, provider: 'WHATSAPP_CLOUD', simulation: false, status: 'CONNECTED', tokenConfigured: true,
      displayPhone: '*********4567', readiness: 'CONNECTION_VALIDATED', graphApiVersion: 'v24.0',
    };
    const { el } = setup(['messaging:read', 'messaging:config'], [], SETTINGS, cloud);
    expect(el.textContent).toContain('Conexión real validada');
    expect(el.textContent).toContain('no autoriza enviar mensajes');
    expect(el.textContent).not.toContain('Envíos reales habilitados');
    expect(el.textContent).toContain('Validar conexión');
    expect(el.textContent).toContain('Sincronizar plantillas');
    expect(el.textContent).toContain('4567');
  });

  it('shows real sending only when the server reports it', () => {
    const cloud: Connection = { ...CONNECTION, provider: 'WHATSAPP_CLOUD', simulation: false, readiness: 'REAL_SEND_ENABLED', realSendEnabled: true };
    const { el } = setup(['messaging:read'], [], SETTINGS, cloud);
    expect(el.textContent).toContain('Envíos reales habilitados');
  });

  it('shows the effective backend switches read-only, expected off, and flags none when off', () => {
    const { el } = setup(['messaging:read', 'messaging:config']);
    const panel = el.querySelector('app-effective-config-panel') as HTMLElement;
    expect(panel.querySelector('h2')?.textContent).toContain('Configuración efectiva del backend');
    expect(panel.textContent).toContain('Mensajería habilitada');
    expect(panel.textContent).toContain('Correlación Meta habilitada');
    expect(panel.textContent).toContain('Es lo esperado');
    expect(panel.textContent).not.toContain('Distinto de lo esperado');
    expect(panel.querySelectorAll('button, input, select').length).toBe(0);
  });

  it('flags an effective switch that differs from the expected No', () => {
    const { el } = setup(['messaging:read'], [], SETTINGS, { ...CONNECTION, messagingEnabled: true });
    const text = (el.querySelector('app-effective-config-panel') as HTMLElement).textContent ?? '';
    expect(text).toContain('Distinto de lo esperado (No)');
  });

  it('shows the simulation notice and labels simulated messages as simulated', () => {
    const { el } = setup(['messaging:read']);
    expect(el.querySelector('h1')?.textContent).toBe('WhatsApp');
    expect(el.querySelector('[role=status]')?.textContent).toContain('SIMULACIÓN: no se envía ningún mensaje real a pacientes.');
    expect(el.textContent).toContain('Entregado (simulado)');
    const badges = Array.from(el.querySelectorAll('sn-status-badge')).map((b) => b.textContent ?? '');
    expect(badges.some((t) => /Entregado/.test(t) && !t.includes('(simulado)'))).toBe(false);
  });

  it('shows notifications disabled and undefined values by default, plus the draft template', () => {
    const { el } = setup(['messaging:read']);
    expect(el.textContent).toContain('Desactivadas');
    expect(el.textContent).toContain('Sin definir (lo decide el consultorio)');
    expect(el.textContent).toContain('No configurado');
    expect(el.textContent).toContain('Borrador (sin aprobación de Meta)');
    expect(el.textContent).toContain('Hola {{1}}, te recordamos tu cita.');
  });

  it('hides edit and queue actions without config and send permissions', () => {
    const { el } = setup(['messaging:read'], [message({ status: 'FAILED' })]);
    expect(el.textContent).not.toContain('Editar conexión');
    expect(el.textContent).not.toContain('Editar notificaciones');
    expect(el.textContent).not.toContain('Procesar cola ahora');
    expect(el.textContent).not.toContain('Reintentar el mensaje');
    expect(el.querySelector('[aria-label^="Reintentar"]')).toBeNull();
    expect(el.textContent).toContain('Ver historial');
  });

  it('shows edit controls and the queue actions with the matching permissions', () => {
    const { el } = setup(['messaging:read', 'messaging:config', 'messaging:send'], [message({ status: 'FAILED' }), message({ id: 'm-2', status: 'PENDING' })]);
    expect(el.textContent).toContain('Editar conexión');
    expect(el.textContent).toContain('Editar notificaciones');
    expect(el.textContent).toContain('Procesar cola ahora');
    expect(el.querySelector('[aria-label="Reintentar el mensaje de Paciente Demo"]')).not.toBeNull();
    expect(el.querySelector('[aria-label="Cancelar el mensaje de Paciente Demo"]')).not.toBeNull();
  });

  it('asks for a confirmation before retrying a message whose outcome is uncertain', () => {
    const uncertain = message({ status: 'FAILED', errorCode: 'OUTCOME_UNKNOWN' });
    const { fixture, http, el } = setup(['messaging:read', 'messaging:send'], [uncertain]);
    expect(el.querySelector('[aria-label="Reintentar el mensaje de Paciente Demo"]')).toBeNull();
    (el.querySelector('[aria-label^="Revisar el resultado incierto"]') as HTMLButtonElement).click();
    fixture.detectChanges();
    expect(el.textContent).toContain('Meta pudo haber recibido este mensaje');
    expect(el.textContent).toContain('puede recibir un duplicado');
    expect(el.textContent).not.toContain('no salió');
    http.expectNone((r) => r.url.endsWith('/retry'));
    (el.querySelector('[aria-label^="Aceptar el riesgo de duplicado"]') as HTMLButtonElement).click();
    const req = http.expectOne((r) => r.url.startsWith('/api/messaging/messages/m-1/retry'));
    expect(req.request.urlWithParams).toBe('/api/messaging/messages/m-1/retry?confirmUncertain=true');
    req.flush(message({ status: 'PENDING' }));
  });

  it('retries an ordinary failure without the uncertain-outcome confirmation', () => {
    const { fixture, http, el } = setup(['messaging:read', 'messaging:send'], [message({ status: 'FAILED', errorCode: 'RECIPIENT_INVALID' })]);
    (el.querySelector('[aria-label="Reintentar el mensaje de Paciente Demo"]') as HTMLButtonElement).click();
    fixture.detectChanges();
    const req = http.expectOne((r) => r.url.startsWith('/api/messaging/messages/m-1/retry'));
    expect(req.request.urlWithParams).toBe('/api/messaging/messages/m-1/retry');
    req.flush(message({ status: 'PENDING' }));
  });

  it('sends the edited settings with PUT /settings', () => {
    const { fixture, http, el } = setup(['messaging:read', 'messaging:config']);
    (Array.from(el.querySelectorAll('button')).find((b) => b.textContent?.includes('Editar notificaciones')) as HTMLButtonElement).click();
    fixture.detectChanges();
    const lead = document.querySelector('#wa-lead') as HTMLInputElement;
    lead.value = '120';
    lead.dispatchEvent(new Event('input'));
    const master = document.querySelector('input[type=checkbox]') as HTMLInputElement;
    master.click();
    fixture.detectChanges();
    (document.querySelector('form') as HTMLFormElement).dispatchEvent(new Event('submit'));
    const req = http.expectOne('/api/messaging/settings');
    expect(req.request.method).toBe('PUT');
    expect(req.request.body).toEqual({
      notificationsEnabled: true, notifyOnCreate: false, notifyOnCancel: false, notifyOnReschedule: false,
      remindersEnabled: false, reminderLeadMinutes: 120, sendWindowStart: null, sendWindowEnd: null, simulationOutcome: 'DELIVER',
      reminderFollowupLeadMinutes: null, confirmationWindowMinutes: null, noResponseAction: 'MARK_EXPIRED',
    });
    req.flush({ ...SETTINGS, notificationsEnabled: true, reminderLeadMinutes: 120 });
    fixture.detectChanges();
    expect(el.textContent).toContain('Activas');
    expect(el.textContent).toContain('120 minutos antes');
  });

  it('sends the confirmation settings: additional reminder, response window and what happens without an answer', () => {
    const { fixture, http, el } = setup(['messaging:read', 'messaging:config']);
    (Array.from(el.querySelectorAll('button')).find((b) => b.textContent?.includes('Editar notificaciones')) as HTMLButtonElement).click();
    fixture.detectChanges();
    const type = (selector: string, value: string) => {
      const input = document.querySelector(selector) as HTMLInputElement;
      input.value = value;
      input.dispatchEvent(new Event('input'));
    };
    type('#wa-lead', '1440');
    type('#wa-followup', '60');
    type('#wa-window', '720');
    const action = document.querySelector('#wa-noresp') as HTMLSelectElement;
    action.value = 'KEEP_PENDING';
    action.dispatchEvent(new Event('change'));
    (document.querySelector('form') as HTMLFormElement).dispatchEvent(new Event('submit'));
    const req = http.expectOne('/api/messaging/settings');
    expect(req.request.body).toMatchObject({
      reminderLeadMinutes: 1440, reminderFollowupLeadMinutes: 60, confirmationWindowMinutes: 720, noResponseAction: 'KEEP_PENDING',
    });
    req.flush({ ...SETTINGS, reminderLeadMinutes: 1440, reminderFollowupLeadMinutes: 60, confirmationWindowMinutes: 720, noResponseAction: 'KEEP_PENDING' });
    fixture.detectChanges();
    expect(el.textContent).toContain('60 minutos antes');
    expect(el.textContent).toContain('720 minutos');
    expect(el.textContent).toContain('Dejarla pendiente');
  });

  it('refuses an additional reminder that is not closer to the appointment than the first one', () => {
    const { fixture, http, el } = setup(['messaging:read', 'messaging:config']);
    (Array.from(el.querySelectorAll('button')).find((b) => b.textContent?.includes('Editar notificaciones')) as HTMLButtonElement).click();
    fixture.detectChanges();
    for (const [selector, value] of [['#wa-lead', '60'], ['#wa-followup', '60']]) {
      const input = document.querySelector(selector) as HTMLInputElement;
      input.value = value;
      input.dispatchEvent(new Event('input'));
    }
    (document.querySelector('form') as HTMLFormElement).dispatchEvent(new Event('submit'));
    fixture.detectChanges();
    http.expectNone('/api/messaging/settings');
    expect(document.body.textContent).toContain('debe salir más cerca de la cita');
  });

  it('rejects an incomplete send window without calling the backend', () => {
    const { fixture, http, el } = setup(['messaging:read', 'messaging:config']);
    (Array.from(el.querySelectorAll('button')).find((b) => b.textContent?.includes('Editar notificaciones')) as HTMLButtonElement).click();
    fixture.detectChanges();
    const start = document.querySelector('#wa-win-start') as HTMLInputElement;
    start.value = '08:00';
    start.dispatchEvent(new Event('input'));
    (document.querySelector('form') as HTMLFormElement).dispatchEvent(new Event('submit'));
    fixture.detectChanges();
    http.expectNone('/api/messaging/settings');
    expect(document.body.textContent).toContain('Indica el inicio y el fin de la ventana de envío');
  });

  it('shows the queue processing result in a status notice', () => {
    const { fixture, http, el } = setup(['messaging:read', 'messaging:send']);
    (Array.from(el.querySelectorAll('button')).find((b) => b.textContent?.includes('Procesar cola ahora')) as HTMLButtonElement).click();
    const req = http.expectOne('/api/messaging/messages/process');
    expect(req.request.method).toBe('POST');
    req.flush({ processed: 4, sent: 2, failed: 1, blocked: 1, retried: 0 });
    http.expectOne((r) => r.url === '/api/messaging/messages').flush([]);
    fixture.detectChanges();
    expect(el.textContent).toContain('Cola procesada: 4 procesados, 2 enviados, 1 fallidos, 1 bloqueados, 0 reintentados.');
    expect(el.textContent).toContain('No hay mensajes registrados');
  });

  it('shows a plain reason for blocked messages and filters by status', () => {
    const { fixture, http, el } = setup(['messaging:read'], [message({ status: 'BLOCKED', blockedReason: 'NO_OPT_IN' })]);
    expect(el.textContent).toContain('Bloqueado (simulado)');
    expect(el.textContent).toContain('El paciente no autorizó recibir mensajes por WhatsApp.');
    const select = el.querySelector('#wa-filter') as HTMLSelectElement;
    select.value = 'FAILED';
    select.dispatchEvent(new Event('change'));
    const req = http.expectOne((r) => r.url === '/api/messaging/messages');
    expect(req.request.params.get('status')).toBe('FAILED');
    req.flush([]);
    fixture.detectChanges();
  });

  it('shows the error state with retry when the connection cannot be loaded', () => {
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]), provideHttpClient(), provideHttpClientTesting(),
        { provide: SessionService, useValue: { user: () => ({ id: 'me' }), hasPermission: () => true } },
      ],
    });
    const fixture = TestBed.createComponent(WhatsappPage);
    const http = TestBed.inject(HttpTestingController);
    fixture.detectChanges();
    http.expectOne('/api/messaging/connection').flush({ detail: 'Sin acceso.' }, { status: 403, statusText: 'Forbidden' });
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelector('[role=alert]')?.textContent).toContain('Sin acceso.');
    expect(el.textContent).toContain('Reintentar');
  });
});
