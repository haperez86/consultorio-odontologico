import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { signInWith } from '../../core/auth/testing';
import { PatientDetailPage } from './patient-detail.page';

const PATIENT = {
  id: 'p1', documentType: 'TI', documentNumber: '0000002', firstName: 'Menor', lastName: 'Prueba',
  birthDate: '2018-05-10', age: 8, minor: true, needsRepresentative: true, sex: 'OTRO',
  phone: '3000000000', secondaryPhone: null, email: null, address: null, city: null, status: 'ACTIVE',
  deactivatedAt: null, deactivationReason: null, duplicateJustification: null,
  createdAt: '2026-01-01T00:00:00Z', updatedAt: '2026-01-01T00:00:00Z',
};

describe('PatientDetailPage', () => {
  let http: HttpTestingController;

  function setup(permissions: string[]) {
    TestBed.configureTestingModule({
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()],
    });
    http = TestBed.inject(HttpTestingController);
    signInWith(permissions);
    const fixture = TestBed.createComponent(PatientDetailPage);
    fixture.componentRef.setInput('id', 'p1');
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    const loadPatient = (body: object = PATIENT) => {
      http.expectOne('/api/patients/p1').flush(body);
      fixture.detectChanges();
    };
    const sections = (priv: boolean, write = false) => {
      http.expectOne('/api/patients/p1/representatives').flush([]);
      if (write) {
        http.expectOne('/api/patients/document-types').flush([{ code: 'CC', name: 'Cédula de ciudadanía' }]);
      }
      if (priv) {
        http.expectOne('/api/patients/p1/privacy-consents').flush({ history: [], current: null });
        http.expectOne('/api/patients/p1/communication-preferences').flush({ current: { WHATSAPP: null, PHONE: null, EMAIL: null }, history: [] });
      }
      fixture.detectChanges();
    };
    return { fixture, el, loadPatient, sections };
  }

  afterEach(() => http.verify());

  it('muestra datos, aviso de menor sin representante y el bloque de citas', () => {
    const { el, loadPatient, sections } = setup(['patient:read', 'privacy:read', 'appointment:read']);
    loadPatient();
    sections(true);
    // El bloque de citas consulta próximas y recientes del paciente.
    http.match((r) => r.url === '/api/appointments').forEach((r) => r.flush([]));
    expect(el.querySelector('h1')?.textContent).toContain('Menor Prueba');
    expect(el.textContent).toContain('Menor de edad sin representante');
    expect(el.textContent).toContain('10/05/2018');
    expect(el.textContent).toContain('Sin consentimiento de datos registrado');
    expect(el.querySelector('app-patient-appointments')).not.toBeNull();
    expect(el.textContent).not.toContain('Editar datos');
  });

  it('sin privacy:read no consulta privacidad y lo explica', () => {
    const { el, loadPatient, sections } = setup(['patient:read']);
    loadPatient();
    sections(false);
    expect(el.textContent).toContain('no tiene acceso a los consentimientos');
    expect(el.querySelector('app-patient-appointments')).toBeNull();
  });

  it('error al cargar muestra reintento', () => {
    const { el, fixture } = setup(['patient:read']);
    http.expectOne('/api/patients/p1').flush({}, { status: 404, statusText: 'Not Found' });
    fixture.detectChanges();
    expect(el.querySelector('[role="alert"]')).not.toBeNull();
    el.querySelector<HTMLButtonElement>('sn-state button')!.click();
    http.expectOne('/api/patients/p1').flush(PATIENT);
  });

  it('desactivar exige motivo y envía el motivo', () => {
    const { el, fixture, loadPatient, sections } = setup(['patient:read', 'patient:write', 'patient:deactivate']);
    loadPatient();
    sections(false, true);
    const open = Array.from(el.querySelectorAll<HTMLButtonElement>('button')).find((b) => b.textContent?.includes('Desactivar paciente'))!;
    open.click();
    fixture.detectChanges();
    el.querySelector('sn-sheet form')!.dispatchEvent(new Event('submit'));
    fixture.detectChanges();
    http.expectNone('/api/patients/p1/deactivate');
    expect(el.querySelector('sn-sheet')!.textContent).toContain('al menos 5 caracteres');

    const reason = el.querySelector<HTMLTextAreaElement>('#deactivate-reason')!;
    reason.value = 'Solicitud del paciente';
    reason.dispatchEvent(new Event('input'));
    el.querySelector('sn-sheet form')!.dispatchEvent(new Event('submit'));
    const req = http.expectOne('/api/patients/p1/deactivate');
    expect(req.request.body).toEqual({ reason: 'Solicitud del paciente' });
    req.flush({ ...PATIENT, status: 'INACTIVE', deactivatedAt: '2026-01-02T00:00:00Z', deactivationReason: 'Solicitud del paciente' });
    fixture.detectChanges();
    expect(el.textContent).toContain('Paciente inactivo');
    expect(el.textContent).toContain('Reactivar paciente');
  });

  it('un representante nuevo refresca la ficha', () => {
    const { el, fixture, loadPatient, sections } = setup(['patient:read', 'patient:write']);
    loadPatient();
    sections(false, true);
    Array.from(el.querySelectorAll<HTMLButtonElement>('button')).find((b) => b.textContent?.includes('Agregar representante'))!.click();
    fixture.detectChanges();
    const set = (sel: string, v: string, e = 'input') => {
      const c = el.querySelector<HTMLInputElement>(sel)!;
      c.value = v;
      c.dispatchEvent(new Event(e));
    };
    set('#r-name', 'Representante Prueba');
    set('#r-doctype', 'CC', 'change');
    set('#r-docnum', '555');
    set('#r-rel', 'Madre');
    set('#r-phone', '3000000001');
    el.querySelector('sn-sheet form')!.dispatchEvent(new Event('submit'));
    const post = http.expectOne('/api/patients/p1/representatives');
    expect(post.request.body.relationship).toBe('Madre');
    post.flush({});
    http.expectOne('/api/patients/p1/representatives').flush([]);
    http.expectOne('/api/patients/p1').flush({ ...PATIENT, needsRepresentative: false });
    fixture.detectChanges();
    expect(el.textContent).not.toContain('Menor de edad sin representante');
  });

  it('con clinical:read muestra la entrada a la historia clínica, sin datos clínicos', () => {
    const { el, loadPatient, sections } = setup(['patient:read', 'clinical:read']);
    loadPatient();
    sections(false);
    const link = el.querySelector<HTMLAnchorElement>('a[href="/pacientes/p1/historia"]');
    expect(link?.textContent).toContain('Historia clínica');
  });

  it('sin clinical:read no hay entrada a la historia clínica', () => {
    const { el, loadPatient, sections } = setup(['patient:read', 'patient:write']);
    loadPatient();
    sections(false, true);
    expect(el.querySelector('a[href="/pacientes/p1/historia"]')).toBeNull();
    expect(el.textContent).not.toContain('Historia clínica');
  });

  it('con finance:read muestra el enlace a la cuenta y sin él no', () => {
    const { el, loadPatient, sections } = setup(['patient:read', 'finance:read']);
    loadPatient();
    sections(false);
    expect(el.querySelector('a[href="/pacientes/p1/cuenta"]')?.textContent).toContain('Cuenta');
  });

  it('sin finance:read no hay enlace a la cuenta', () => {
    const { el, loadPatient, sections } = setup(['patient:read']);
    loadPatient();
    sections(false);
    expect(el.querySelector('a[href="/pacientes/p1/cuenta"]')).toBeNull();
  });

  const text = (e: Element | null) => (e?.textContent ?? '').replace(/\s+/g, ' ').trim();
  const appointments = () => http.match((r) => r.url === '/api/appointments').forEach((r) => r.flush([]));
  const byText = (el: HTMLElement, value: string) =>
    Array.from(el.querySelectorAll<HTMLElement>('button, a')).find((b) => text(b) === value);

  it('el encabezado identifica al paciente y permite llamarlo, sin el documento completo', () => {
    const { el, loadPatient, sections } = setup(['patient:read']);
    loadPatient({ ...PATIENT, phone: '300 000 0000' });
    sections(false);
    const head = el.querySelector('.identity')!;
    expect(text(head.querySelector('h1'))).toBe('Menor Prueba');
    expect(text(head)).toContain('TI terminado en 002 · 8 años (menor de edad)');
    expect(text(head)).not.toContain('0000002');
    expect(head.querySelector('a[href="tel:300 000 0000"]')?.getAttribute('aria-label')).toBe('Llamar a Menor Prueba: 300 000 0000');
    expect(text(head)).not.toContain('Activo'); // solo se señala lo excepcional
    expect(text(el.querySelector('.sn-dl'))).toContain('TI 0000002');
  });

  it('sin teléfono lo dice, y agrupa en una línea los datos sin registrar', () => {
    const { el, loadPatient, sections } = setup(['patient:read']);
    loadPatient({ ...PATIENT, phone: null, email: 'paciente@example.test' });
    sections(false);
    expect(text(el.querySelector('.identity'))).toContain('Sin teléfono');
    expect(el.querySelector('a[href^="tel:"]')).toBeNull();
    expect(text(el)).toContain('Sin registrar: teléfono secundario, dirección y ciudad.');
    expect(text(el.querySelector('.sn-dl'))).toContain('paciente@example.test');
  });

  it('las citas van antes que los datos, la privacidad y la administración', () => {
    const { el, loadPatient, sections } = setup(['patient:read', 'patient:write', 'patient:deactivate', 'privacy:read', 'appointment:read']);
    loadPatient();
    sections(true, true);
    appointments();
    expect(Array.from(el.querySelectorAll('h1, h2')).map(text)).toEqual([
      'Menor Prueba', 'Citas', 'Datos personales y contacto', 'Privacidad y autorizaciones', 'Administración de la ficha',
    ]);
  });

  it('el aviso de menor sin representante abre el registro; sin permiso solo informa', () => {
    const { el, fixture, loadPatient, sections } = setup(['patient:read', 'patient:write']);
    loadPatient();
    sections(false, true);
    byText(el.querySelector('sn-notice')!, 'Agregar representante')!.click();
    fixture.detectChanges();
    expect(text(el.querySelector('sn-sheet h2'))).toBe('Nuevo representante');
  });

  it('sin patient:write el aviso de menor no ofrece registrarlo', () => {
    const { el, loadPatient, sections } = setup(['patient:read']);
    loadPatient();
    sections(false);
    expect(text(el.querySelector('sn-notice'))).toContain('Menor de edad sin representante');
    expect(el.querySelector('sn-notice button')).toBeNull();
  });

  it('un paciente inactivo se señala en el encabezado, con fecha y motivo', () => {
    const { el, loadPatient, sections } = setup(['patient:read', 'patient:write', 'patient:deactivate']);
    loadPatient({ ...PATIENT, status: 'INACTIVE', needsRepresentative: false, deactivatedAt: '2026-01-02T15:00:00Z', deactivationReason: 'Motivo de ejemplo' });
    sections(false, true);
    expect(text(el.querySelector('.identity'))).toContain('Inactivo');
    expect(text(el.querySelector('sn-notice'))).toContain('Motivo: Motivo de ejemplo');
    expect(byText(el, 'Reactivar paciente')).toBeDefined();
    expect(byText(el, 'Desactivar paciente')).toBeUndefined();
  });

  it('si falla la reactivación, el error aparece junto al botón', () => {
    const { el, fixture, loadPatient, sections } = setup(['patient:read', 'patient:write', 'patient:deactivate']);
    loadPatient({ ...PATIENT, status: 'INACTIVE' });
    sections(false, true);
    byText(el, 'Reactivar paciente')!.click();
    http.expectOne('/api/patients/p1/reactivate').flush(null, { status: 500, statusText: 'x' });
    fixture.detectChanges();
    expect(el.querySelector('.admin [role="alert"]')).not.toBeNull();
  });

  it('mientras carga lo indica y no muestra datos', () => {
    const { el } = setup(['patient:read']);
    expect(text(el)).toContain('Cargando ficha del paciente');
    expect(el.querySelector('h1')).toBeNull();
    http.expectOne('/api/patients/p1').flush(PATIENT);
  });

  it('al pasar a otra ficha retira la anterior y descarta su respuesta tardía', () => {
    const { el, fixture, loadPatient, sections } = setup(['patient:read', 'patient:write']);
    loadPatient();
    sections(false, true);
    byText(el, 'Agregar representante')!.click();
    fixture.componentRef.setInput('id', 'p2');
    fixture.detectChanges();
    expect(text(el)).not.toContain('Menor Prueba');
    const second = http.expectOne('/api/patients/p2');
    fixture.componentRef.setInput('id', 'p3');
    fixture.detectChanges();
    second.flush({ ...PATIENT, id: 'p2', firstName: 'Tardío' });
    fixture.detectChanges();
    expect(text(el)).not.toContain('Tardío');
    http.expectOne('/api/patients/p3').flush({ ...PATIENT, id: 'p3', firstName: 'Tercero' });
    fixture.detectChanges();
    http.match(() => true);
    expect(text(el.querySelector('h1'))).toBe('Tercero Prueba');
  });

  describe('roles', () => {
    // Permisos de las migraciones V4 a V27 que usa esta pantalla.
    const ADMIN = ['patient:read', 'patient:write', 'patient:deactivate', 'privacy:read', 'privacy:write', 'appointment:read', 'appointment:write', 'finance:read'];
    const DENTIST = ['patient:read', 'privacy:read', 'appointment:read', 'appointment:attend', 'clinical:read', 'clinical:write', 'document:read', 'document:issue', 'finance:read'];
    const ASSISTANT = ['patient:read', 'patient:write', 'privacy:read', 'privacy:write', 'appointment:read', 'appointment:write', 'finance:read'];
    const REGISTER = ['Registrar consentimiento', 'Registrar preferencia', 'Agregar representante'];
    const CASES: [string, string[], string[]][] = [
      ['ADMIN', ADMIN, ['Volver a pacientes', 'Nueva cita', 'Editar datos', 'Cuenta', ...REGISTER, 'Desactivar paciente']],
      ['DENTIST', DENTIST, ['Volver a pacientes', 'Historia clínica', 'Documentos', 'Cuenta']],
      ['ASSISTANT', ASSISTANT, ['Volver a pacientes', 'Nueva cita', 'Editar datos', 'Cuenta', ...REGISTER]],
    ];

    it.each(CASES)('%s ve exactamente las acciones que tiene permitidas', (_role, permissions, actions) => {
      const { el, loadPatient, sections } = setup(permissions);
      loadPatient({ ...PATIENT, needsRepresentative: false, phone: null });
      sections(true, permissions.includes('patient:write'));
      appointments();
      expect(Array.from(el.querySelectorAll('a, button')).map(text)).toEqual(actions);
    });

    it('«Nueva cita» lleva el paciente ya elegido', () => {
      const { el, loadPatient, sections } = setup(ADMIN);
      loadPatient();
      sections(true, true);
      appointments();
      expect(byText(el, 'Nueva cita')!.getAttribute('href')).toBe('/agenda/nueva?patientId=p1');
    });

    it('con document:read hay acceso a documentos', () => {
      const { el, loadPatient, sections } = setup(['patient:read', 'document:read']);
      loadPatient();
      sections(false);
      expect(text(el.querySelector('a[href="/pacientes/p1/documentos"]'))).toBe('Documentos');
    });
  });
});
