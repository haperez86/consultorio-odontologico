import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, TestRequest, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Component } from '@angular/core';
import { RouteReuseStrategy, Router, provideRouter, withComponentInputBinding, UrlTree } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { IdentityReuseStrategy } from '../../core/navigation/identity-reuse.strategy';
import { AGENDA_ROUTES } from './agenda.routes';
import { authInterceptor } from '../../core/auth/auth.interceptor';
import { SessionLock } from '../../core/auth/session-lock.service';
import { ClinicalNoticesComponent } from '../clinical/core/clinical-notices.component';
import { ClinicalWrites, WRITE_TIMEOUT_MS } from '../clinical/core/clinical-writes.service';
import { AppointmentCheck } from './appointment-check.service';
import { signInWith } from '../../core/auth/testing';
import { AppointmentFormPage } from './appointment-form.page';
import { fakeAppointment } from './testing';

const SERVICES = [
  { id: 's1', name: 'Limpieza de prueba', suggestedDurationMinutes: 45, active: true },
  { id: 's2', name: 'Servicio sin duración', suggestedDurationMinutes: null, active: true },
];
const PATIENT = { id: 'p1', firstName: 'Paciente', lastName: 'Prueba', documentType: 'CC', documentNumber: '0001', status: 'ACTIVE' };

const isRegister = (r: { method: string; url: string }) => r.method === 'PUT' && r.url.startsWith('/api/appointments/operations/');
const isCreate = (r: { method: string; url: string }) => r.method === 'POST' && r.url === '/api/appointments';
/** Acknowledging and abandoning need no answer in most tests. */
const drainOperations = (http: HttpTestingController) =>
  http.match((r) => r.method === 'POST' && /\/operations\/[^/]+\/(ack|abandon)$/.test(r.url)).forEach((r) => r.flush({ state: 'ABANDONED' }));

describe('AppointmentFormPage', () => {
  let http: HttpTestingController;

  function setup(inputs: Record<string, string> = {}, permissions = ['appointment:write', 'appointment:read', 'patient:read']) {
    TestBed.configureTestingModule({
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()],
    });
    http = TestBed.inject(HttpTestingController);
    signInWith(permissions);
    const fixture = TestBed.createComponent(AppointmentFormPage);
    for (const [k, v] of Object.entries(inputs)) {
      fixture.componentRef.setInput(k, v);
    }
    fixture.detectChanges();
    http.expectOne('/api/services?active=true').flush(SERVICES);
    http.expectOne((r) => r.url === '/api/appointments').flush([]);
    return { fixture, el: fixture.nativeElement as HTMLElement };
  }

  const set = (el: HTMLElement, selector: string, value: string, event = 'input') => {
    const input = el.querySelector(selector) as HTMLInputElement | HTMLSelectElement | HTMLTextAreaElement;
    input.value = value;
    input.dispatchEvent(new Event(event));
  };

  async function pickPatient(fixture: ReturnType<typeof setup>['fixture'], el: HTMLElement) {
    set(el, '#appt-patient-q', 'prueba');
    (el.querySelector('.search-row button') as HTMLElement).click();
    const req = http.expectOne((r) => r.url === '/api/patients');
    expect(req.request.params.get('status')).toBe('ACTIVE');
    req.flush({ items: [PATIENT], page: 0, size: 10, totalElements: 1, totalPages: 1 });
    fixture.detectChanges();
    (el.querySelector('.result') as HTMLElement).click();
    fixture.detectChanges();
  }

  /** Guardar registra primero el envío. */
  const register = () => http.match(isRegister).forEach((r) => r.flush({ state: 'PENDING' }));

  afterEach(() => {
    drainOperations(http);
    http.verify();
  });

  it('precarga fecha, hora y duración elegidas en el calendario (?fecha&hora&duracion) y conserva esa duración al elegir servicio', () => {
    const { fixture, el } = setup({ fecha: '2026-12-14', hora: '10:15', duracion: '75' });
    expect((el.querySelector('#appt-date') as HTMLInputElement).value).toBe('2026-12-14');
    expect((el.querySelector('#appt-time') as HTMLInputElement).value).toBe('10:15');
    expect((el.querySelector('#appt-duration') as HTMLInputElement).value).toBe('75');
    set(el, '#appt-service', 's1', 'change');
    fixture.detectChanges();
    expect((el.querySelector('#appt-duration') as HTMLInputElement).value).toBe('75');
  });

  it('ignora valores de preselección inválidos', () => {
    const { el } = setup({ fecha: 'mañana', hora: '25', duracion: '2' });
    expect((el.querySelector('#appt-time') as HTMLInputElement).value).toBe('');
    expect((el.querySelector('#appt-duration') as HTMLInputElement).value).toBe('');
  });

  it('busca y elige un paciente activo; precarga la duración sugerida del servicio', async () => {
    const { fixture, el } = setup();
    await pickPatient(fixture, el);
    expect(el.querySelector('.selected-patient')?.textContent).toContain('Paciente Prueba');
    set(el, '#appt-service', 's1', 'change');
    fixture.detectChanges();
    expect((el.querySelector('#appt-duration') as HTMLInputElement).value).toBe('45');
    expect(el.textContent).toContain('Duración sugerida del servicio: 45 min.');
    expect(el.textContent).toContain('no escribas información clínica');
  });

  it('exige paciente, hora, y servicio o motivo; y duración si el servicio no tiene sugerida', async () => {
    const { fixture, el } = setup();
    (el.querySelector('form') as HTMLFormElement).dispatchEvent(new Event('submit'));
    fixture.detectChanges();
    expect(el.textContent).toContain('Selecciona un paciente.');
    expect(el.textContent).toContain('Indica la hora.');
    expect(el.textContent).toContain('Selecciona un servicio o escribe el motivo.');
    await pickPatient(fixture, el);
    set(el, '#appt-service', 's2', 'change');
    set(el, '#appt-time', '09:00');
    (el.querySelector('form') as HTMLFormElement).dispatchEvent(new Event('submit'));
    fixture.detectChanges();
    expect(el.textContent).toContain('Indica la duración');
  });

  it('guarda con hora local convertida a UTC y navega al detalle', async () => {
    const { fixture, el } = setup();
    const router = TestBed.inject(Router);
    const navigate = vi.spyOn(router, 'navigate').mockResolvedValue(true);
    await pickPatient(fixture, el);
    set(el, '#appt-service', 's1', 'change');
    set(el, '#appt-date', '2026-12-11');
    set(el, '#appt-date', '2026-12-11', 'change');
    http.expectOne((r) => r.url === '/api/appointments').flush([]);
    set(el, '#appt-time', '08:30');
    set(el, '#appt-notes', 'Nota administrativa de prueba');
    fixture.detectChanges();
    (el.querySelector('form') as HTMLFormElement).dispatchEvent(new Event('submit'));
    register();
    const req = http.expectOne('/api/appointments');
    expect(req.request.body).toEqual({
      patientId: 'p1', serviceId: 's1', reason: null, startsAt: '2026-12-11T13:30:00Z',
      durationMinutes: 45, adminNotes: 'Nota administrativa de prueba', idempotencyKey: expect.any(String),
    });
    req.flush(fakeAppointment({ id: 'nueva' }));
    expect(navigate).toHaveBeenCalledWith(['/citas', 'nueva']);
  });

  it('409 de franja ocupada: muestra el mensaje del servidor y permite cambiar la hora', async () => {
    const { fixture, el } = setup();
    await pickPatient(fixture, el);
    set(el, '#appt-reason', 'Control de prueba');
    set(el, '#appt-time', '08:30');
    set(el, '#appt-duration', '30');
    fixture.detectChanges();
    (el.querySelector('form') as HTMLFormElement).dispatchEvent(new Event('submit'));
    register();
    http.expectOne('/api/appointments').flush(
      { detail: 'La franja seleccionada ya está ocupada por otra cita.' },
      { status: 409, statusText: 'Conflict' },
    );
    fixture.detectChanges();
    expect(el.querySelector('[role="alert"]')?.textContent).toContain('La franja seleccionada ya está ocupada por otra cita.');
    const time = el.querySelector('#appt-time') as HTMLInputElement;
    expect(time.disabled).toBe(false);
    expect(time.getAttribute('aria-invalid')).toBe('true');
  });

  it('muestra las franjas ocupadas del día elegido', () => {
    TestBed.configureTestingModule({ providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
    signInWith(['appointment:write', 'appointment:read']);
    const fixture = TestBed.createComponent(AppointmentFormPage);
    fixture.detectChanges();
    http.expectOne('/api/services?active=true').flush([]);
    http.expectOne((r) => r.url === '/api/appointments').flush([
      fakeAppointment(),
      fakeAppointment({ id: 'x', status: 'CANCELADA' }),
    ]);
    fixture.detectChanges();
    const items = (fixture.nativeElement as HTMLElement).querySelectorAll('.busy li');
    expect(items.length).toBe(1);
    expect(items[0].textContent).toContain('08:00 – 08:30');
  });

  it('precarga el paciente de ?patientId= y rechaza uno inactivo', () => {
    const { el } = (() => {
      TestBed.configureTestingModule({ providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()] });
      http = TestBed.inject(HttpTestingController);
      signInWith(['appointment:write', 'patient:read']);
      const fixture = TestBed.createComponent(AppointmentFormPage);
      fixture.componentRef.setInput('patientId', 'p1');
      fixture.detectChanges();
      http.expectOne('/api/services?active=true').flush([]);
      http.expectOne('/api/patients/p1').flush({ ...PATIENT, status: 'INACTIVE' });
      http.expectOne((r) => r.url === '/api/appointments').flush([]);
      fixture.detectChanges();
      return { el: fixture.nativeElement as HTMLElement };
    })();
    expect(el.textContent).toContain('El paciente está inactivo');
    expect(el.querySelector('.selected-patient')).toBeNull();
  });
});

@Component({ template: 'otro módulo' })
class OtherPage {}

/** Una pantalla cuya carga se libera a mano: mientras tanto la navegación sigue en curso. */
const slow = { page: Promise.resolve(OtherPage) };

async function harnessFor(url: string) {
  let http: HttpTestingController;
  TestBed.configureTestingModule({
    providers: [
      provideRouter([{ path: 'agenda', children: AGENDA_ROUTES }, { path: 'otro', component: OtherPage }, { path: 'citas/:id', component: OtherPage }, { path: 'login', component: OtherPage }, { path: 'lenta', loadComponent: () => slow.page }], withComponentInputBinding()),
      { provide: RouteReuseStrategy, useExisting: IdentityReuseStrategy },
      provideHttpClient(withInterceptors([authInterceptor])),
      provideHttpClientTesting(),
    ],
  });
  localStorage.clear();
  http = TestBed.inject(HttpTestingController);
  signInWith(['appointment:write', 'appointment:read', 'patient:read']);
  const harness = await RouterTestingHarness.create(url);
  const el = () => harness.routeNativeElement as HTMLElement;
  const settle = () => harness.fixture.detectChanges();
  const go = async (to: string) => {
    await harness.navigateByUrl(to);
    settle();
  };
  /** Las lecturas comunes del formulario: exactamente una de cada una por identidad. */
  const common = () => {
    http.expectOne('/api/services?active=true').flush(SERVICES);
    http.expectOne((r) => r.url === '/api/appointments' && r.method === 'GET').flush([]);
  };
  const patientReq = (id: string) => http.expectOne(`/api/patients/${id}`);
  const shown = () => el().querySelector('.selected-patient strong')?.textContent?.trim() ?? null;
  const fill = () => {
    for (const [selector, value] of [['#appt-reason', 'Control sintético'], ['#appt-time', '09:00'], ['#appt-duration', '30']]) {
      const f = el().querySelector<HTMLInputElement>(selector)!;
      f.value = value;
      f.dispatchEvent(new Event('input'));
    }
  };
  const submit = () => {
    el().querySelector('form')!.dispatchEvent(new Event('submit'));
    settle();
  };
  const router = TestBed.inject(Router);
  /** Navegación que puede quedar detenida por la pregunta. */
  const leave = (to: string) => {
    const done = router.navigateByUrl(to);
    return { done, ready: new Promise((r) => setTimeout(r)).then(settle) };
  };
  const dialog = () => el().querySelector('sn-unsaved-changes [role="dialog"]')?.textContent ?? null;
  const answer = (label: string) => {
    [...el().querySelectorAll<HTMLButtonElement>('sn-unsaved-changes button')].find((b) => b.textContent!.includes(label))!.click();
    settle();
  };
  const value = (selector: string) => el().querySelector<HTMLInputElement>(selector)!.value;
  /** Guardar registra primero el envío. */
  const register = () => http.match(isRegister).forEach((r) => r.flush({ state: 'PENDING' }));
  const post = () => {
    register();
    return http.expectOne(isCreate);
  };
  const writes = TestBed.inject(ClinicalWrites);
  const notices = () => {
    const f = TestBed.createComponent(ClinicalNoticesComponent);
    f.detectChanges();
    const root = f.nativeElement as HTMLElement;
    const press = (label: string) => [...root.querySelectorAll('button')].find((b) => b.textContent!.includes(label))!.click();
    return { text: root.textContent!, press };
  };
  settle();
  return { http, el, go, leave, dialog, answer, value, post, register, writes, notices, router, common, patientReq, shown, fill, submit, settle };
}

/** D-M03-01: la nueva cita pertenece al paciente de la dirección, aunque el enrutador conserve la ruta. */
describe('AppointmentFormPage · identidad del paciente en /agenda/nueva', () => {
  let http: HttpTestingController;
  const person = (id: string) => ({ ...PATIENT, id, firstName: `Sintetico${id.toUpperCase()}` });

  async function open(url: string) {
    const t = await harnessFor(url);
    http = t.http;
    return t;
  }

  afterEach(() => {
    drainOperations(http);
    http.verify();
  });

  const A = '/agenda/nueva?patientId=a';
  const B = '/agenda/nueva?patientId=b';

  it('al cambiar de A a B sin recargar muestra B, y vuelve a A, con una sola lectura cada vez', async () => {
    const t = await open(A);
    t.common();
    t.patientReq('a').flush(person('a'));
    t.settle();
    expect(t.shown()).toBe('SinteticoA Prueba');
    t.fill();

    const nav = t.leave(B);
    await nav.ready;
    t.answer('Salir y descartar');
    await nav.done;
    t.settle();
    expect(t.shown()).toBeNull();
    expect(t.el().textContent).toContain('Cargando paciente');
    expect(t.el().querySelector<HTMLInputElement>('#appt-reason')!.value).toBe('');
    t.common();
    t.patientReq('b').flush(person('b'));
    t.settle();
    expect(t.shown()).toBe('SinteticoB Prueba');

    await t.go(A);
    t.common();
    t.patientReq('a').flush(person('a'));
    t.settle();
    expect(t.shown()).toBe('SinteticoA Prueba');

    await t.go('/otro');
    await t.go(B);
    t.common();
    t.patientReq('b').flush(person('b'));
    t.settle();
    expect(t.shown()).toBe('SinteticoB Prueba');
  });

  it('una respuesta tardía de A no contamina B y la cita se guarda con B', async () => {
    const t = await open(A);
    t.common();
    const slowA = t.patientReq('a');

    await t.go(B);
    t.common();
    t.patientReq('b').flush(person('b'));
    if (!slowA.cancelled) {
      slowA.flush(person('a'));
    }
    t.settle();
    expect(slowA.cancelled).toBe(true);
    expect(t.shown()).toBe('SinteticoB Prueba');

    vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    t.fill();
    t.submit();
    t.submit();
    t.register();
    const post = http.expectOne((r) => r.method === 'POST' && r.url === '/api/appointments');
    expect(post.request.body.patientId).toBe('b');
    post.flush(fakeAppointment({ id: 'cita-b' }));
  });

  it('mientras carga el paciente no guarda ni ofrece elegir otro', async () => {
    const t = await open(A);
    t.common();
    const slow = t.patientReq('a');
    t.fill();
    t.submit();
    expect(t.el().querySelector('#appt-patient-q')).toBeNull();
    expect(t.el().querySelector<HTMLButtonElement>('button[type=submit]')!.disabled).toBe(true);
    t.register();
    http.expectNone(isCreate);
    slow.flush(null, { status: 500, statusText: 'x' });
    t.settle();
    expect(t.el().textContent).toContain('Ocurrió un error en el servidor.');
    expect(t.el().querySelector('#appt-patient-q')).not.toBeNull();
  });

  it('si se cambia de paciente mientras guarda, la respuesta de A no mueve ni toca la pantalla de B', async () => {
    const t = await open(A);
    t.common();
    t.patientReq('a').flush(person('a'));
    t.settle();
    t.fill();
    t.submit();
    const post = t.post();

    const nav = t.leave(B);
    await nav.ready;
    t.answer('Salir sin esperar');
    await nav.done;
    t.settle();
    t.common();
    t.patientReq('b').flush(person('b'));
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    post.flush(fakeAppointment({ id: 'cita-a' }));
    t.settle();
    expect(navigate).not.toHaveBeenCalled();
    expect(t.shown()).toBe('SinteticoB Prueba');
  });
});

/** Complemento de D-M03-01: no perder lo escrito sin preguntar ni el resultado de un guardado ya enviado. */
describe('AppointmentFormPage · cambios sin guardar y guardados pendientes', () => {
  let http: HttpTestingController;
  const person = (id: string) => ({ ...PATIENT, id, firstName: `Sintetico${id.toUpperCase()}` });
  const A = '/agenda/nueva?patientId=a';
  const B = '/agenda/nueva?patientId=b';

  async function open(url = A) {
    const t = await harnessFor(url);
    http = t.http;
    t.common();
    t.patientReq('a').flush(person('a'));
    t.settle();
    const toB = async (label?: string) => {
      const nav = t.leave(B);
      await nav.ready;
      if (label) {
        t.answer(label);
      }
      await nav.done;
      t.settle();
    };
    const loadB = () => {
      t.common();
      t.patientReq('b').flush(person('b'));
      t.settle();
    };
    return { ...t, toB, loadB };
  }

  afterEach(() => {
    drainOperations(http);
    http.verify();
  });

  it('pregunta antes de cambiar de paciente; «Continuar editando» conserva A', async () => {
    const t = await open();
    t.fill();
    const nav = t.leave(B);
    await nav.ready;
    expect(t.dialog()).toContain('¿Salir sin guardar?');
    t.answer('Continuar editando');
    expect(await nav.done).toBe(false);
    expect(t.router.url).toBe(A);
    expect(t.shown()).toBe('SinteticoA Prueba');
    expect(t.value('#appt-reason')).toBe('Control sintético');
  });

  it('al descartar, B no recibe nada de A', async () => {
    const t = await open();
    t.fill();
    await t.toB('Salir y descartar');
    t.loadB();
    expect(t.shown()).toBe('SinteticoB Prueba');
    expect([t.value('#appt-reason'), t.value('#appt-time'), t.value('#appt-duration')]).toEqual(['', '', '']);
  });

  it('sin cambios reales no pregunta, ni por lo que trae la dirección ni por escribir y borrar', async () => {
    const t = await open(A + '&fecha=2026-12-30&hora=10:00&duracion=30');
    const reason = t.el().querySelector<HTMLInputElement>('#appt-reason')!;
    for (const v of ['x', '']) {
      reason.value = v;
      reason.dispatchEvent(new Event('input'));
    }
    await t.toB();
    t.loadB();
    expect(t.shown()).toBe('SinteticoB Prueba');
  });

  it('la navegación normal a otro módulo también pregunta con cambios', async () => {
    const t = await open();
    t.fill();
    const nav = t.leave('/otro');
    await nav.ready;
    expect(t.dialog()).toContain('¿Salir sin guardar?');
    t.answer('Salir y descartar');
    expect(await nav.done).toBe(true);
  });

  it('guardar con éxito en pantalla lleva a la cita sin preguntar ni dejar aviso', async () => {
    const t = await open();
    t.fill();
    t.submit();
    t.post().flush(fakeAppointment({ id: 'cita-a' }));
    await new Promise((r) => setTimeout(r));
    expect(t.router.url).toBe('/citas/cita-a');
    expect(t.writes.notices()).toEqual([]);
  });

  it.each([
    ['éxito', (p: TestRequest) => p.flush(fakeAppointment({ id: 'cita-a' })), 'saved', 'Se guardó la cita', 'Ver cita', '/citas/cita-a'],
    ['error', (p: TestRequest) => p.flush({ detail: 'La franja ya está ocupada.' }, { status: 409, statusText: 'x' }), 'failed', 'No se guardó la cita que dejaste en curso. La franja ya está ocupada.', 'Volver a intentarlo', A],
    ['sin confirmar', (p: TestRequest) => p.flush(null, { status: 504, statusText: 'x' }), 'uncertain', 'No se pudo confirmar', 'Revisar agenda', '/agenda'],
  ])('respuesta tardía con %s: avisa sin tocar B y permite consultar la de A', async (_, respond, state, text, action, url) => {
    const t = await open();
    t.fill();
    t.submit();
    t.submit();
    const post = t.post();
    expect(post.request.body.patientId).toBe('a');
    await t.toB('Salir sin esperar');
    t.loadB();
    expect(post.cancelled).toBe(false);
    expect(t.notices().text).toContain('sigue en curso');

    respond(post);
    t.settle();
    expect(t.router.url).toBe(B);
    expect(t.shown()).toBe('SinteticoB Prueba');
    expect(t.el().textContent).not.toMatch(/SinteticoA|franja/);
    expect(t.writes.notices()).toHaveLength(1);
    expect(t.writes.notices()[0]).toMatchObject({ state, write: { patientId: 'a' } });
    const n = t.notices();
    expect(n.text).toContain(text);
    expect(n.text).not.toContain('SinteticoA');
    const go = vi.spyOn(t.router, 'navigate').mockResolvedValue(true);
    const goByUrl = vi.spyOn(t.router, 'navigateByUrl').mockResolvedValue(true);
    n.press(action);
    const target = go.mock.calls.length
      ? t.router.createUrlTree(go.mock.calls[0][0] as unknown[], go.mock.calls[0][1])
      : (goByUrl.mock.calls[0][0] as UrlTree);
    expect(t.router.serializeUrl(target)).toBe(url);
  });

  it('«Volver a intentarlo» abre A con lo que se había escrito', async () => {
    const t = await open();
    t.fill();
    t.submit();
    const post = t.post();
    await t.toB('Salir sin esperar');
    t.loadB();
    post.flush({ detail: 'La franja ya está ocupada.' }, { status: 409, statusText: 'x' });
    t.settle();
    t.notices().press('Volver a intentarlo');
    await new Promise((r) => setTimeout(r));
    t.settle();
    t.common();
    t.patientReq('a').flush(person('a'));
    await new Promise((r) => setTimeout(r));
    t.settle();
    http.match((r) => r.url === '/api/appointments' && r.method === 'GET').forEach((r) => r.flush([]));
    expect(t.router.url).toBe(A);
    expect([t.value('#appt-reason'), t.value('#appt-time'), t.value('#appt-duration')]).toEqual(['Control sintético', '09:00', '30']);
    expect(t.writes.notices()).toEqual([]);
  });

  it('si el guardado termina mientras se pregunta, sigue hacia B y deja el aviso', async () => {
    const t = await open();
    t.fill();
    t.submit();
    const post = t.post();
    const nav = t.leave(B);
    await nav.ready;
    expect(t.dialog()).toContain('Guardado en curso');
    post.flush(fakeAppointment({ id: 'cita-a' }));
    t.settle();
    await nav.done;
    t.settle();
    expect(t.router.url).toBe(B);
    t.loadB();
    expect(t.writes.notices()[0]).toMatchObject({ state: 'saved', write: { patientId: 'a' } });
  });

  it('«Ver cita» con B a medio escribir conserva el aviso si se decide seguir editando', async () => {
    const t = await open();
    t.fill();
    t.submit();
    const post = t.post();
    await t.toB('Salir sin esperar');
    t.loadB();
    post.flush(fakeAppointment({ id: 'cita-a' }));
    t.settle();
    t.fill();
    t.notices().press('Ver cita');
    await new Promise((r) => setTimeout(r));
    t.settle();
    t.answer('Continuar editando');
    await new Promise((r) => setTimeout(r));
    expect(t.router.url).toBe(B);
    expect(t.writes.notices()).toHaveLength(1);
  });

  it('un éxito posterior a los 60 s no deja reenviar la misma cita ni pregunta al salir', async () => {
    const t = await open();
    t.fill();
    vi.useFakeTimers();
    t.submit();
    const post = t.post();
    vi.advanceTimersByTime(WRITE_TIMEOUT_MS);
    vi.useRealTimers();
    t.settle();
    expect(t.writes.notices()).toMatchObject([{ state: 'uncertain' }]);
    http.expectOne((r) => r.url === '/api/appointments' && r.method === 'GET').flush([]); // las franjas, otra vez
    post.flush(fakeAppointment({ id: 'cita-a' }));
    t.settle();
    t.submit();
    t.register();
    http.expectNone(isCreate);
    expect(t.el().querySelector<HTMLButtonElement>('button[type=submit]')!.disabled).toBe(true);
    await t.go('/otro');
    expect(t.router.url).toBe('/otro');
  });

  it('al volver a A con su guardado pendiente no permite enviar otro', async () => {
    const t = await open();
    t.fill();
    t.submit();
    const post = t.post();
    await t.toB('Salir sin esperar');
    t.loadB();
    await t.go(A);
    t.common();
    t.patientReq('a').flush(person('a'));
    t.settle();
    t.fill();
    t.submit();
    t.register();
    http.expectNone(isCreate);
    expect(t.el().textContent).toContain('Hay una cita de este paciente guardándose');
    post.flush(fakeAppointment({ id: 'cita-a' }));
    t.settle();
    const button = () => t.el().querySelector<HTMLButtonElement>('button[type=submit]')!;
    expect(button().disabled).toBe(true); // lo escrito es exactamente lo que se acaba de guardar
    expect(t.el().textContent).toContain('Esta cita ya se guardó');
    const time = t.el().querySelector<HTMLInputElement>('#appt-time')!;
    time.value = '11:00';
    time.dispatchEvent(new Event('input'));
    time.dispatchEvent(new Event('change', { bubbles: true }));
    t.el().querySelector('form')!.dispatchEvent(new Event('submit'));
    t.register();
    http.expectOne((r) => r.method === 'POST').flush(fakeAppointment({ id: 'otra' }));
  });
});

/** Cierre de D-M03: reintento, navegación tardía, avisos repetidos y sesión. */
describe('AppointmentFormPage · reintento, respuestas tardías y sesión', () => {
  let http: HttpTestingController;
  const person = (id: string) => ({ ...PATIENT, id, firstName: `Sintetico${id.toUpperCase()}` });
  const A = '/agenda/nueva?patientId=a';
  const tick = () => new Promise((r) => setTimeout(r));
  const conflict = { status: 409, statusText: 'x' };
  const TAKEN = { detail: 'La franja ya está ocupada.' };

  async function open() {
    const t = await harnessFor(A);
    http = t.http;
    const load = (id: string) => {
      t.common();
      t.patientReq(id).flush(person(id));
      t.settle();
    };
    load('a');
    const button = (label: string) => [...t.el().querySelectorAll<HTMLButtonElement>('button')].find((b) => b.textContent!.includes(label));
    const press = async (label: string) => {
      button(label)!.click();
      await tick();
      t.settle();
    };
    const type = (selector: string, v: string) => {
      const f = t.el().querySelector<HTMLInputElement>(selector)!;
      f.value = v;
      f.dispatchEvent(new Event('input'));
    };
    const saveButton = () => t.el().querySelector<HTMLButtonElement>('button[type=submit]')!;
    const send = () => {
      t.fill();
      t.submit();
      return t.post();
    };
    const toB = async (label?: string) => {
      const nav = t.leave('/agenda/nueva?patientId=b');
      await nav.ready;
      if (label) {
        t.answer(label);
      }
      await nav.done;
      t.settle();
    };
    return { ...t, load, button, press, type, saveButton, send, toB };
  }

  /** Deja un intento rechazado de A y vuelve a su formulario limpio. */
  async function refusedForA() {
    const t = await open();
    const post = t.send();
    await t.toB('Salir sin esperar');
    t.load('b');
    post.flush(TAKEN, conflict);
    await t.go(A);
    t.load('a');
    return t;
  }

  const retry = async (t: Awaited<ReturnType<typeof open>>, label = 'Volver a intentarlo') => {
    t.notices().press(label);
    await tick();
    await tick();
    t.settle();
  };

  afterEach(() => {
    vi.useRealTimers();
    drainOperations(http);
    http.match((r) => r.method === 'GET' || r.url === '/api/auth/logout').forEach((r) => r.cancelled || r.flush([]));
    http.verify();
    localStorage.clear();
  });

  it('reintento con el formulario limpio: recupera, lo dice y no envía nada', async () => {
    const t = await refusedForA();
    await retry(t);
    expect(t.value('#appt-reason')).toBe('Control sintético');
    expect(t.el().textContent).toContain('Recuperamos lo que escribiste');
    t.register();
    http.expectNone(isCreate);
  });

  it('reintento con cambios nuevos: no los pisa y deja elegir', async () => {
    const t = await refusedForA();
    t.type('#appt-reason', 'Texto nuevo');
    await retry(t);
    expect(t.value('#appt-reason')).toBe('Texto nuevo');
    expect(t.el().textContent).toContain('Tienes cambios nuevos');
    expect(t.el().textContent).toContain('09:00');
    await t.press('Mantener lo que estoy escribiendo');
    expect(t.value('#appt-reason')).toBe('Texto nuevo');
    expect(t.writes.notices()).toHaveLength(1);
    await retry(t);
    await t.press('Reemplazar por el intento anterior');
    expect(t.value('#appt-reason')).toBe('Control sintético');
    expect(t.writes.notices()).toEqual([]);
    t.register();
    http.expectNone(isCreate);
  });

  /** Elige a B con la búsqueda: cambia el paciente en pantalla sin cambiar la dirección. */
  async function pickB(t: Awaited<ReturnType<typeof open>>) {
    await t.press('Cambiar paciente');
    if (t.dialog()) {
      t.answer('Salir y descartar');
      await tick();
      t.settle();
    }
    t.type('#appt-patient-q', 'Sintetico');
    await t.press('Buscar');
    http.expectOne((r) => r.url === '/api/patients').flush({ items: [{ ...person('b'), documentType: 'CC', documentNumber: '1' }] });
    t.settle();
    await t.press('SinteticoB');
  }

  it('el intento de A nunca se aplica a otro paciente elegido en la misma pantalla', async () => {
    const t = await refusedForA();
    await pickB(t);
    await retry(t);
    expect(t.value('#appt-reason')).toBe('');
    expect(t.el().textContent).toContain('es de otro paciente');
    expect(t.button('Reemplazar por el intento anterior')).toBeUndefined();
    expect(t.writes.notices()).toHaveLength(1);
  });

  it('una oferta de recuperar abierta desaparece al cambiar de paciente', async () => {
    const t = await refusedForA();
    t.type('#appt-reason', 'Texto nuevo');
    await retry(t);
    await pickB(t);
    expect(t.button('Reemplazar por el intento anterior')).toBeUndefined();
  });

  it('no deja editar lo que ya se envió; al terminar lleva a la cita sin preguntar', async () => {
    const t = await open();
    const post = t.send();
    t.settle();
    const sets = () => [...t.el().querySelectorAll('fieldset')].map((f) => f.disabled);
    expect(sets()).toEqual([true, true, true, true].slice(0, sets().length));
    post.flush(TAKEN, conflict);
    t.settle();
    expect(sets()).not.toContain(true);
    t.submit();
    t.post().flush(fakeAppointment({ id: 'cita-a' }));
    await tick();
    expect(t.router.url).toBe('/citas/cita-a');
  });

  it('no deja cambiar de paciente con un envío sin respuesta', async () => {
    const t = await open();
    const post = t.send();
    t.settle();
    expect(t.button('Cambiar paciente')!.disabled).toBe(true);
    post.flush(TAKEN, conflict);
    t.settle();
    expect(t.button('Cambiar paciente')!.disabled).toBe(false);
  });

  it('«Cambiar paciente» con datos pregunta; al seguir editando no cambia nada y al confirmar no pasa nada a B', async () => {
    const t = await open();
    t.fill();
    t.type('#appt-notes', 'Nota de A');
    await t.press('Cambiar paciente');
    expect(t.dialog()).toContain('¿Salir sin guardar?');
    t.answer('Continuar editando');
    await tick();
    expect(t.shown()).toBe('SinteticoA Prueba');
    expect(t.value('#appt-notes')).toBe('Nota de A');
    await t.press('Cambiar paciente');
    t.answer('Salir y descartar');
    await tick();
    t.settle();
    expect(t.shown()).toBeNull();
    expect(['#appt-reason', '#appt-time', '#appt-duration', '#appt-notes'].map(t.value)).toEqual(['', '', '', '']);
  });

  it('avisa si el paciente ya tiene una cita ese día', async () => {
    const t = await harnessFor(A);
    http = t.http;
    http.expectOne('/api/services?active=true').flush(SERVICES);
    http.expectOne((r) => r.url === '/api/appointments').flush([fakeAppointment({ patient: { id: 'a', firstName: 'x', lastName: 'y' } })]);
    t.patientReq('a').flush(person('a'));
    t.settle();
    expect(t.el().textContent).toContain('ya tiene una cita ese día');
  });

  it('un rechazo no sigue a la vista después de cambiar de paciente', async () => {
    const t = await open();
    t.send().flush(TAKEN, conflict);
    t.settle();
    await pickB(t);
    expect(t.el().textContent).not.toContain('La franja ya está ocupada.');
  });

  it('un éxito que llega mientras carga otra pantalla no la cambia', async () => {
    const t = await open();
    const post = t.send();
    let arrive!: () => void;
    slow.page = new Promise((r) => (arrive = () => r(OtherPage)));
    const nav = t.leave('/lenta');
    await nav.ready;
    t.answer('Salir sin esperar');
    await tick();
    post.flush(fakeAppointment({ id: 'cita-a' }));
    await tick();
    arrive();
    await nav.done;
    await tick();
    expect(t.router.url).toBe('/lenta');
    expect(t.writes.notices()).toMatchObject([{ state: 'saved', recordId: 'cita-a' }]);
  });

  it.each([
    ['rechazo', (p: TestRequest) => p.flush(TAKEN, conflict), 'La franja ya está ocupada.', 'failed', 0],
    ['sin confirmar', (p: TestRequest) => p.flush(null, { status: 504, statusText: 'x' }), 'sin guardar', 'uncertain', 1],
  ])('%s con la pregunta abierta: una sola representación, antes y después de salir', async (_, respond, text, state, open_) => {
    const t = await open();
    const post = t.send();
    const nav = t.leave('/otro');
    await nav.ready;
    respond(post);
    t.settle();
    expect(t.dialog()).toContain(text);
    expect(t.dialog()).not.toContain('No se pudo confirmar'); // lo sin confirmar ya está en su aviso
    expect(t.writes.notices()).toHaveLength(open_);
    http.match((r) => r.method === 'GET').forEach((r) => r.flush([]));
    t.answer('Salir y descartar');
    await nav.done;
    expect(t.writes.notices()).toMatchObject([{ state }]);
  });

  it('rechazo con la pregunta abierta y «Continuar editando»: solo el mensaje del formulario, también al salir luego', async () => {
    const t = await open();
    const post = t.send();
    const nav = t.leave('/otro');
    await nav.ready;
    post.flush(TAKEN, conflict);
    t.settle();
    t.answer('Continuar editando');
    await nav.done;
    expect(t.el().textContent).toContain('La franja ya está ocupada.');
    const again = t.leave('/otro');
    await again.ready;
    t.answer('Salir y descartar');
    await again.done;
    expect(t.writes.notices()).toEqual([]);
  });

  const dayReads = () => http.match((r) => r.method === 'GET' && r.url === '/api/appointments');
  const creates = () => http.match(isCreate);
  const operationRead = () => http.expectOne((r) => r.method === 'GET' && r.url.startsWith('/api/appointments/operations/'));
  const abandons = () => http.match((r) => r.url.endsWith('/abandon'));
  const operation = (state: string, appointmentStatus: string | null = null) => ({
    key: 'k',
    patientId: 'a',
    startsAt: '2030-01-01T14:00:00Z',
    state,
    appointmentId: state === 'COMPLETED' ? 'cita-a' : null,
    appointmentStatus: appointmentStatus ?? (state === 'COMPLETED' ? 'PROGRAMADA' : null),
  });
  const buttons = () => {
    const f = TestBed.createComponent(ClinicalNoticesComponent);
    f.detectChanges();
    return [...(f.nativeElement as HTMLElement).querySelectorAll('button')];
  };

  /** Envía, pierde la respuesta y deja el resultado sin confirmar, con el formulario en pantalla. */
  async function unconfirmed() {
    const t = await open();
    const post = t.send();
    const key = post.request.body.idempotencyKey as string;
    post.error(new ProgressEvent('error'));
    t.settle();
    dayReads().forEach((r) => r.flush([])); // las franjas, otra vez
    const press = async (label: string, answer: object) => {
      t.notices().press(label);
      operationOrAbandon(label).flush(answer);
      await tick();
      t.settle();
    };
    const operationOrAbandon = (label: string) => (label.startsWith('Descartar') ? abandons()[0] : operationRead());
    const check = (state: string, status: string | null = null) => press('Comprobar si se creó', operation(state, status));
    const sendAgain = () => {
      t.submit();
      t.register();
      return creates();
    };
    return { ...t, key, pressNotice: press, check, sendAgain };
  }

  it('registra la operación antes de enviar, con la misma clave y los mismos datos', async () => {
    const t = await open();
    t.fill();
    t.submit();
    expect(creates()).toEqual([]);
    const registration = http.expectOne(isRegister);
    registration.flush({ state: 'PENDING' });
    const post = http.expectOne(isCreate);
    const { idempotencyKey, ...data } = post.request.body;
    expect(registration.request.url).toBe(`/api/appointments/operations/${idempotencyKey}`);
    expect(registration.request.body).toEqual(data);
    post.flush(fakeAppointment({ id: 'cita-a' }));
    expect(http.expectOne((r) => r.url.endsWith(`${idempotencyKey}/ack`)).request.method).toBe('POST');
  });

  it('sin confirmar: cerrar el aviso no es posible y no desbloquea otros datos', async () => {
    const t = await unconfirmed();
    expect(t.notices().text).not.toContain('Cerrar aviso');
    t.writes.dismiss(t.writes.notices()[0]);
    t.type('#appt-time', '10:00');
    t.settle();
    expect(t.writes.notices()).toHaveLength(1);
    expect(t.saveButton().disabled).toBe(true);
    expect(t.sendAgain()).toEqual([]);
  });

  it('respuesta perdida: reenviar lo mismo usa la misma clave y lleva a la cita original', async () => {
    const t = await unconfirmed();
    const [post] = t.sendAgain();
    expect(post.request.body.idempotencyKey).toBe(t.key);
    post.flush(fakeAppointment({ id: 'cita-a' }), { status: 200, statusText: 'OK' });
    await tick();
    expect(t.writes.notices()).toEqual([]);
    expect(t.router.url).toBe('/citas/cita-a');
  });

  it('comprobar una operación terminada la da por creada y no deja reenviar', async () => {
    const t = await unconfirmed();
    await t.check('COMPLETED');
    expect(t.writes.notices()).toMatchObject([{ state: 'saved', recordId: 'cita-a' }]);
    expect(t.sendAgain()).toEqual([]);
  });

  it.each([
    ['REPROGRAMADA', 'Después se reprogramó.'],
    ['NO_ASISTIO', 'Ahora figura como «No asistió».'],
  ])('una cita que ya figura como %s sigue siendo el resultado, y se dice', async (status, text) => {
    const t = await unconfirmed();
    await t.check('COMPLETED', status);
    expect(t.writes.notices()).toMatchObject([{ state: 'saved', recordId: 'cita-a' }]);
    expect(t.notices().text).toContain(text);
    expect(t.sendAgain()).toEqual([]);
  });

  it('una cita cancelada no es un éxito: advierte y exige una acción antes de crear otra, con clave nueva', async () => {
    const t = await unconfirmed();
    await t.check('COMPLETED', 'CANCELADA');
    expect(t.notices().text).toContain('se creó y después se canceló: no está agendada');
    expect(t.notices().text).not.toContain('Se guardó');
    expect(buttons().map((b) => b.textContent!.trim())).toEqual(['Ver cita', 'Entendido']);
    expect(t.sendAgain()).toEqual([]);
    t.notices().press('Entendido');
    expect(http.expectOne((r) => r.url.endsWith(`${t.key}/ack`)).request.method).toBe('POST');
    expect(t.writes.notices()).toEqual([]);
    t.settle();
    const [post] = t.sendAgain();
    expect(post.request.body.idempotencyKey).not.toBe(t.key);
    post.flush(fakeAppointment({ id: 'nueva' }));
  });

  it('un reenvío que devuelve la cita ya cancelada no navega ni la cuenta como creada ahora', async () => {
    const t = await unconfirmed();
    const [post] = t.sendAgain();
    post.flush(fakeAppointment({ id: 'cita-a', status: 'CANCELADA' as never }), { status: 200, statusText: 'OK' });
    await tick();
    t.settle();
    expect(t.router.url).toBe(A);
    expect(t.writes.notices()).toMatchObject([{ state: 'uncertain', checked: 'cancelled' }]);
    expect(t.saveButton().disabled).toBe(true);
  });

  it('si la cita ya cancelada llega cuando se ha salido de la pantalla, tampoco es un éxito', async () => {
    const t = await unconfirmed();
    const [post] = t.sendAgain();
    const out = t.leave('/otro');
    await out.ready;
    t.answer('Salir sin esperar');
    await out.done;
    post.flush(fakeAppointment({ id: 'cita-a', status: 'CANCELADA' as never }), { status: 200, statusText: 'OK' });
    expect(t.writes.notices()).toMatchObject([{ state: 'uncertain', checked: 'cancelled' }]);
    expect(t.notices().text).not.toContain('Se guardó');
  });

  it('una operación aún pendiente se dice y permite reenviar o descartar', async () => {
    const t = await unconfirmed();
    await t.check('PENDING');
    expect(t.notices().text).toContain('El servidor todavía no la ha creado');
    expect(buttons().map((b) => b.textContent!.trim())).toEqual(
      expect.arrayContaining(['Preparar el reenvío', 'Descartar este envío']),
    );
  });

  it('descartar: solo desaparece cuando el servidor garantiza que no se guardará', async () => {
    const t = await unconfirmed();
    t.notices().press('Descartar este envío');
    expect(t.writes.notices()).toHaveLength(1);
    abandons()[0].flush(null, { status: 500, statusText: 'x' });
    expect(t.writes.notices()).toMatchObject([{ state: 'uncertain', checked: 'failed' }]);
    await t.pressNotice('Descartar este envío', operation('ABANDONED'));
    expect(t.writes.notices()).toEqual([]);
    t.settle();
    expect(t.saveButton().disabled).toBe(false);
  });

  it('descartar una operación que ya había creado la cita la muestra como creada', async () => {
    const t = await unconfirmed();
    await t.pressNotice('Descartar este envío', operation('COMPLETED'));
    expect(t.writes.notices()).toMatchObject([{ state: 'saved', recordId: 'cita-a' }]);
  });

  it('un reenvío rechazado cierra la clave y con ella el envío anterior', async () => {
    const t = await unconfirmed();
    const [post] = t.sendAgain();
    post.flush(TAKEN, conflict);
    abandons()[0].flush(operation('ABANDONED'));
    dayReads().forEach((r) => r.flush([]));
    t.settle();
    expect(t.writes.notices()).toEqual([]);
    expect(t.el().textContent).toContain('La franja ya está ocupada.');
    t.type('#appt-time', '10:00');
    t.settle();
    const [next] = t.sendAgain();
    expect(next.request.body.idempotencyKey).not.toBe(t.key);
    next.flush(fakeAppointment({ id: 'nueva' }));
  });

  it('recuperar un envío sin confirmar no dice que no se guardó', async () => {
    const t = await unconfirmed();
    await t.check('PENDING');
    await retry(t, 'Preparar el reenvío');
    expect(t.el().textContent).not.toContain('no se guardó');
    expect(t.el().textContent).toContain('sigue sin confirmar');
  });

  it('comprobar repetidamente hace una sola consulta y bloquea las demás acciones', async () => {
    const t = await unconfirmed();
    const n = t.notices();
    n.press('Comprobar si se creó');
    n.press('Comprobar si se creó');
    const sent = operationRead();
    expect(buttons().find((b) => b.textContent!.includes('Comprobando'))!.disabled).toBe(true);
    expect(buttons().find((b) => b.textContent!.includes('Descartar'))!.disabled).toBe(true);
    t.settle();
    expect(t.sendAgain()).toEqual([]);
    sent.flush(operation('PENDING'));
  });

  it('una comprobación sin respuesta termina y se puede repetir', async () => {
    const t = await unconfirmed();
    vi.useFakeTimers();
    t.notices().press('Comprobar si se creó');
    const hung = operationRead();
    vi.advanceTimersByTime(WRITE_TIMEOUT_MS);
    t.settle();
    expect(hung.cancelled).toBe(true);
    expect(t.writes.notices()).toMatchObject([{ state: 'uncertain', checked: 'failed' }]);
    expect(buttons().find((b) => b.textContent!.includes('Comprobar'))!.disabled).toBe(false);
  });

  it('un reenvío que vuelve a quedar sin confirmar deja un solo aviso con la misma clave', async () => {
    const t = await unconfirmed();
    t.sendAgain()[0].error(new ProgressEvent('error'));
    t.settle();
    dayReads().forEach((r) => r.flush([]));
    expect(t.writes.notices()).toHaveLength(1);
    await t.check('COMPLETED');
    expect(t.writes.notices()).toMatchObject([{ state: 'saved', recordId: 'cita-a' }]);
    expect(t.writes.notices()).toHaveLength(1);
  });

  it('un rechazo tardío no desmiente una cita que ya se comprobó guardada', async () => {
    const t = await open();
    t.fill();
    vi.useFakeTimers();
    t.submit();
    const post = t.post();
    vi.advanceTimersByTime(WRITE_TIMEOUT_MS);
    t.settle();
    dayReads().forEach((r) => r.flush([]));
    t.notices().press('Comprobar si se creó');
    operationRead().flush(operation('COMPLETED'));
    post.flush(TAKEN, conflict);
    abandons()[0].flush(operation('COMPLETED'));
    t.settle();
    dayReads().forEach((r) => r.flush([]));
    expect(t.writes.notices()).toMatchObject([{ state: 'saved', recordId: 'cita-a' }]);
  });

  it('la respuesta de una comprobación vieja no revive ni cambia nada', async () => {
    const t = await unconfirmed();
    const write = t.writes.notices()[0].write;
    t.notices().press('Comprobar si se creó');
    const old = operationRead();
    t.writes.resolve(write);
    old.flush(operation('PENDING'));
    expect(t.writes.notices()).toEqual([]);
  });

  it('sin confirmar y salir sin revisar: queda el aviso y al volver sigue bloqueado', async () => {
    const t = await unconfirmed();
    const nav = t.leave('/otro');
    await nav.ready;
    t.answer('Salir y descartar');
    await nav.done;
    expect(t.writes.notices()).toMatchObject([{ state: 'uncertain' }]);
    await t.go(A);
    t.load('a');
    expect(t.saveButton().disabled).toBe(true);
  });

  /** Lo que el servidor devuelve tras recargar o iniciar sesión de nuevo: sin nada de lo escrito. */
  async function recovered(state: string, status: string | null = null) {
    const t = await open();
    TestBed.inject(AppointmentCheck).recover();
    http.expectOne('/api/appointments/operations').flush([operation(state, status)]);
    t.settle();
    return t;
  }

  it('tras recargar, un envío pendiente vuelve sin datos del paciente, bloquea y solo se comprueba o descarta', async () => {
    const t = await recovered('PENDING');
    const text = t.notices().text;
    expect(text).toContain('para el 1/01/30');
    expect(text).not.toContain('Sintetico');
    expect(buttons().map((b) => b.textContent!.trim())).toEqual(['Comprobar si se creó', 'Revisar agenda', 'Descartar este envío']);
    expect(t.saveButton().disabled).toBe(true);
    t.notices().press('Descartar este envío');
    abandons()[0].flush(operation('ABANDONED'));
    expect(t.writes.notices()).toEqual([]);
  });

  it('tras recargar, una cita ya creada se muestra y al cerrarla queda reconocida', async () => {
    const t = await recovered('COMPLETED');
    expect(t.writes.notices()).toMatchObject([{ state: 'saved', recordId: 'cita-a' }]);
    t.notices().press('Cerrar aviso');
    expect(http.expectOne('/api/appointments/operations/k/ack').request.method).toBe('POST');
    expect(t.writes.notices()).toEqual([]);
  });

  it('tras recargar, una cita que se canceló se advierte y no se da por creada', async () => {
    const t = await recovered('COMPLETED', 'CANCELADA');
    expect(t.writes.notices()).toMatchObject([{ state: 'uncertain', checked: 'cancelled' }]);
  });

  it('recuperar dos veces, o lo que ya se ve en esta página, no duplica avisos', async () => {
    const t = await unconfirmed();
    const check = TestBed.inject(AppointmentCheck);
    check.recover();
    http.expectOne('/api/appointments/operations').flush([{ ...operation('PENDING'), key: t.key }]);
    expect(t.writes.notices()).toHaveLength(1);
    check.recover();
    check.recover();
    http.match('/api/appointments/operations').forEach((r) => r.flush([operation('PENDING')]));
    expect(t.writes.notices()).toHaveLength(2);
  });

  it('si el registro no responde o falla, no envía nada, abandona la clave y conserva lo escrito', async () => {
    const t = await open();
    t.fill();
    t.submit();
    const registration = http.expectOne(isRegister);
    registration.flush(null, { status: 504, statusText: 'x' });
    t.settle();
    const [abandon] = abandons();
    expect(abandon.request.url).toBe(`${registration.request.url}/abandon`);
    abandon.flush(operation('ABANDONED'));
    expect(creates()).toEqual([]);
    expect(t.el().textContent).toContain('La cita no se envió');
    expect(t.value('#appt-reason')).toBe('Control sintético');
    expect(t.writes.notices()).toEqual([]);
    vi.useFakeTimers();
    t.submit();
    const hung = http.expectOne(isRegister);
    vi.advanceTimersByTime(WRITE_TIMEOUT_MS);
    t.settle();
    expect(hung.cancelled).toBe(true);
    expect(creates()).toEqual([]);
  });

  it('si ya hay otro envío de ese paciente en otra pestaña, lo dice, lo muestra y no envía', async () => {
    const t = await open();
    t.fill();
    t.submit();
    http.expectOne(isRegister).flush({ detail: 'Tienes un envío de cita sin confirmar para este paciente.', code: 'OPERATION_PENDING' }, conflict);
    http.expectOne('/api/appointments/operations').flush([operation('PENDING')]);
    t.settle();
    expect(creates()).toEqual([]);
    expect(t.el().textContent).toContain('envío de cita sin confirmar');
    expect(t.writes.notices()).toMatchObject([{ state: 'uncertain' }]);
  });

  async function registering() {
    const t = await open();
    t.fill();
    t.submit();
    return { ...t, registration: http.expectOne(isRegister) };
  }

  it('mientras registra dice que la cita no se ha enviado; salir abandona la clave y no envía nunca', async () => {
    const t = await registering();
    expect(t.el().textContent).toContain('La cita todavía no se ha enviado');
    const out = t.leave('/otro');
    await out.ready;
    expect(t.dialog()).toContain('todavía no se ha enviado');
    t.answer('Salir sin enviar');
    await out.done;
    expect(t.registration.cancelled).toBe(true);
    expect(abandons().map((r) => r.request.url)).toEqual([`${t.registration.request.url}/abandon`]);
    expect(creates()).toEqual([]);
    expect(t.writes.notices()).toEqual([]);
  });

  it('con la pregunta abierta no envía aunque el registro termine; al quedarse, envía', async () => {
    const t = await registering();
    const out = t.leave('/otro');
    await out.ready;
    t.registration.flush({ state: 'PENDING' });
    t.settle();
    expect(creates()).toEqual([]);
    expect(t.dialog()).toContain('Envío registrado');
    t.answer('Quedarme');
    await out.done;
    await tick();
    t.settle();
    creates()[0].flush(fakeAppointment({ id: 'cita-a' }));
  });

  it('si la sesión termina mientras se registra, no envía nada', async () => {
    const t = await registering();
    TestBed.inject(SessionLock).expire();
    expect(t.registration.cancelled).toBe(true);
    expect(creates()).toEqual([]);
    expect(t.writes.notices()).toEqual([]);
  });

  const end = {
    'bloqueo por inactividad o 401': (lock: SessionLock) => lock.expire(),
    'cierre de sesión': (lock: SessionLock) => lock.logout(),
  };

  it.each(Object.keys(end) as (keyof typeof end)[])('%s con el guardado pendiente: nada llega a la sesión siguiente', async (how) => {
    for (const leftTheForm of [false, true]) {
      TestBed.resetTestingModule();
      const t = await open();
      vi.useFakeTimers();
      const post = t.send();
      vi.useRealTimers();
      if (leftTheForm) {
        await t.toB('Salir sin esperar');
        t.load('b');
      }
      end[how](TestBed.inject(SessionLock));
      await tick();
      expect(post.cancelled).toBe(true);
      http.match('/api/auth/logout').forEach((r) => r.flush(null)); // el login espera a que termine el cierre
      signInWith(['appointment:write', 'appointment:read', 'patient:read']);
      await tick();
      expect(t.writes.notices()).toEqual([]);
      expect(t.router.url).toBe('/login');
      http.match((r) => r.method === 'GET' || r.url === '/api/auth/logout').forEach((r) => r.cancelled || r.flush([]));
    }
  });

  it('el temporizador de 60 s muere con la sesión y no revive en la siguiente', async () => {
    const t = await open();
    t.fill();
    vi.useFakeTimers();
    t.submit();
    const post = t.post();
    TestBed.inject(SessionLock).expire();
    signInWith(['appointment:write']);
    vi.advanceTimersByTime(WRITE_TIMEOUT_MS * 2);
    expect(post.cancelled).toBe(true);
    expect(t.writes.notices()).toEqual([]);
    vi.useRealTimers();
    await tick();
  });
});
