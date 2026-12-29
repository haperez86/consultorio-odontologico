import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { signInWith } from '../../core/auth/testing';
import { AccountSummary, ProfessionalLink, ProfessionalResponse, profileFlags } from './professionals.models';
import { ProfessionalsPage } from './professionals.page';

const pro = (o: Partial<ProfessionalResponse> = {}): ProfessionalResponse => ({
  id: 'p1', fullName: 'Dra. Sintetica Uno', title: 'Dra.', specialty: 'Ortodoncia', licenseNumber: 'SIN-001', displayOrder: 0, active: true, ...o,
});
const acct = (o: Partial<AccountSummary> = {}): AccountSummary => ({
  id: 'u1', username: 'odontologo.prueba@example.test', displayName: 'Odontologo Prueba', enabled: true, locked: false, roles: ['DENTIST'], ...o,
});
const link = (o: Partial<ProfessionalLink> = {}): ProfessionalLink => ({
  id: 'l1', userId: 'u1', username: 'odontologo.prueba@example.test', userDisplayName: 'Odontologo Prueba', professionalId: 'p1',
  professionalName: 'Dra. Sintetica Uno', licenseNumber: 'SIN-001', linkedAt: '2026-12-01T10:00:00Z', linkedBy: 'a1', note: null,
  unlinkedAt: null, unlinkedBy: null, unlinkReason: null, current: true, ...o,
});

describe('ProfessionalsPage', () => {
  let http: HttpTestingController;

  function open(permissions: string[], data: { pros?: ProfessionalResponse[]; links?: ProfessionalLink[]; accounts?: AccountSummary[] } = {}) {
    TestBed.configureTestingModule({ providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
    signInWith(permissions);
    const fixture = TestBed.createComponent(ProfessionalsPage);
    fixture.detectChanges();
    http.expectOne('/api/clinic/professionals').flush(data.pros ?? [pro()]);
    if (permissions.includes('professional:link')) {
      const l = http.expectOne((r) => r.url === '/api/clinic/professional-links');
      expect(l.request.params.get('current')).toBe('false');
      l.flush(data.links ?? []);
      http.expectOne('/api/admin/users').flush(data.accounts ?? [acct()]);
    }
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    const button = (text: string) => Array.from(el.querySelectorAll<HTMLButtonElement>('button')).find((b) => b.textContent?.includes(text));
    return { fixture, el, button };
  }

  afterEach(() => http.verify());

  it('sin clinic:update ni professional:link solo consulta: no ofrece crear, editar, asociar ni desvincular', () => {
    const { el, button } = open(['clinic:read']);
    expect(el.textContent).toContain('Dra. Sintetica Uno');
    expect(button('Nuevo profesional')).toBeUndefined();
    expect(button('Editar')).toBeUndefined();
    expect(button('Asociar usuario')).toBeUndefined();
    expect(el.textContent).not.toContain('Usuario asociado');
  });

  it('clinic:update permite crear y editar pero no asociar', () => {
    const { button } = open(['clinic:read', 'clinic:update']);
    expect(button('Nuevo profesional')).toBeDefined();
    expect(button('Editar')).toBeDefined();
    expect(button('Asociar usuario')).toBeUndefined();
  });

  it('professional:link permite asociar pero no crear ni editar perfiles', () => {
    const { button } = open(['clinic:read', 'professional:link']);
    expect(button('Asociar usuario')).toBeDefined();
    expect(button('Nuevo profesional')).toBeUndefined();
    expect(button('Editar')).toBeUndefined();
  });

  it('crea un perfil y recarga la lista', () => {
    const { fixture, el, button } = open(['clinic:read', 'clinic:update']);
    button('Nuevo profesional')!.click();
    fixture.detectChanges();
    const set = (id: string, v: string) => {
      const i = el.querySelector<HTMLInputElement>('#' + id)!;
      i.value = v;
      i.dispatchEvent(new Event('input'));
    };
    set('pro-name', 'Dr. Sintetico Dos');
    set('pro-license', 'SIN-002');
    el.querySelector<HTMLFormElement>('form')!.dispatchEvent(new Event('submit'));
    const req = http.expectOne((r) => r.method === 'POST' && r.url === '/api/clinic/professionals');
    expect(req.request.body).toMatchObject({ fullName: 'Dr. Sintetico Dos', licenseNumber: 'SIN-002', title: null, specialty: null });
    req.flush(pro({ id: 'p2' }));
    http.expectOne((r) => r.method === 'GET' && r.url === '/api/clinic/professionals').flush([pro(), pro({ id: 'p2', fullName: 'Dr. Sintetico Dos' })]);
    fixture.detectChanges();
    expect(el.textContent).toContain('Perfil profesional creado.');
    expect(el.textContent).toContain('Dr. Sintetico Dos');
  });

  it('muestra el mensaje de negocio del backend al guardar un registro duplicado, sin detalles técnicos', () => {
    const { fixture, el, button } = open(['clinic:read', 'clinic:update']);
    button('Editar')!.click();
    fixture.detectChanges();
    el.querySelector<HTMLFormElement>('form')!.dispatchEvent(new Event('submit'));
    http.expectOne((r) => r.method === 'PUT').flush({ detail: 'Ya existe un profesional activo con ese número de registro.' }, { status: 409, statusText: 'x' });
    fixture.detectChanges();
    expect(el.querySelector('[role=alert]')?.textContent).toContain('Ya existe un profesional activo con ese número de registro.');
  });

  it('señala perfiles incompletos y con registro o nombre repetido', () => {
    const flags = profileFlags([
      pro({ id: 'a', licenseNumber: 'ABC-1' }),
      pro({ id: 'b', fullName: 'Otra Persona', licenseNumber: ' abc-1 ', active: false }),
      pro({ id: 'c', fullName: 'Dra. Sintetica Uno', licenseNumber: 'Z-9', specialty: null }),
    ]);
    expect(flags.get('a')).toEqual(['DUPLICATE_LICENSE', 'DUPLICATE_NAME']);
    expect(flags.get('b')).toEqual(['DUPLICATE_LICENSE']);
    expect(flags.get('c')).toEqual(['INCOMPLETE', 'DUPLICATE_NAME']);
    const { el } = open(['clinic:read'], { pros: [pro({ specialty: null })] });
    expect(el.textContent).toContain('Información incompleta');
    expect(el.textContent).toContain('Falta: especialidad');
  });

  it('asociar exige elegir usuario, revisar ambos lados y confirmar explícitamente antes de enviar', () => {
    const { fixture, el, button } = open(['clinic:read', 'professional:link']);
    button('Asociar usuario')!.click();
    fixture.detectChanges();
    expect(button('Revisar asociación')!.disabled).toBe(true);
    const select = el.querySelector<HTMLSelectElement>('#link-user')!;
    select.value = 'u1';
    select.dispatchEvent(new Event('change'));
    fixture.detectChanges();
    button('Revisar asociación')!.click();
    fixture.detectChanges();
    expect(el.textContent).toContain('odontologo.prueba@example.test');
    expect(el.textContent).toContain('SIN-001');
    expect(button('Confirmar asociación')!.disabled).toBe(true);
    http.expectNone((r) => r.method === 'POST');
    const check = el.querySelector<HTMLInputElement>('input[type=checkbox]')!;
    check.checked = true;
    check.dispatchEvent(new Event('change'));
    fixture.detectChanges();
    button('Confirmar asociación')!.click();
    const req = http.expectOne((r) => r.method === 'POST' && r.url === '/api/clinic/professional-links');
    expect(req.request.body).toEqual({ userId: 'u1', professionalId: 'p1', note: null });
    req.flush(link());
    http.expectOne((r) => r.url === '/api/clinic/professional-links').flush([link()]);
    http.expectOne('/api/admin/users').flush([acct()]);
    fixture.detectChanges();
    expect(el.textContent).toContain('Se asoció a Odontologo Prueba con Dra. Sintetica Uno.');
  });

  it('bloquea con un mensaje claro a un usuario deshabilitado, ya asociado o sin rol de odontólogo, y a un perfil inactivo', () => {
    const accounts = [
      acct({ id: 'u2', username: 'off@example.test', displayName: 'Cuenta Apagada', enabled: false }),
      acct({ id: 'u3', username: 'asis@example.test', displayName: 'Asistente', roles: ['ASSISTANT'] }),
      acct({ id: 'u4', username: 'otro@example.test', displayName: 'Ya Asociado' }),
    ];
    const links = [link({ id: 'l9', userId: 'u4', professionalId: 'p9', professionalName: 'Otro Perfil' })];
    const { fixture, el, button } = open(['clinic:read', 'professional:link'], { pros: [pro(), pro({ id: 'p3', fullName: 'Perfil Inactivo', active: false, licenseNumber: 'X-3' })], links, accounts });
    expect(Array.from(el.querySelectorAll<HTMLButtonElement>('button')).filter((b) => b.textContent?.includes('Asociar usuario'))[1].disabled).toBe(true);
    button('Asociar usuario')!.click();
    fixture.detectChanges();
    const pick = (id: string) => {
      const s = el.querySelector<HTMLSelectElement>('#link-user')!;
      s.value = id;
      s.dispatchEvent(new Event('change'));
      fixture.detectChanges();
    };
    pick('u2');
    expect(el.querySelector('[role=alert]')?.textContent).toContain('La cuenta está desactivada.');
    expect(button('Revisar asociación')!.disabled).toBe(true);
    pick('u3');
    expect(el.querySelector('[role=alert]')?.textContent).toContain('rol de odontólogo');
    pick('u4');
    expect(el.querySelector('[role=alert]')?.textContent).toContain('Otro Perfil');
  });

  it('no deja asociar el propio usuario ni desvincularlo', () => {
    const own = acct({ id: 'u0', username: 'usuario.prueba@example.test', displayName: 'Yo mismo' });
    const { fixture, el, button } = open(['clinic:read', 'professional:link'], { accounts: [own] });
    button('Asociar usuario')!.click();
    fixture.detectChanges();
    const s = el.querySelector<HTMLSelectElement>('#link-user')!;
    s.value = 'u0';
    s.dispatchEvent(new Event('change'));
    fixture.detectChanges();
    expect(el.textContent).toContain('No puede asociar su propio usuario');
    expect(button('Revisar asociación')!.disabled).toBe(true);
  });

  it('un perfil con usuario asociado ofrece desvincular; no ofrece desvincular la propia asociación', () => {
    const { el, button } = open(['clinic:read', 'professional:link'], { links: [link()] });
    expect(el.textContent).toContain('Odontologo Prueba');
    expect(button('Desvincular')).toBeDefined();
    expect(button('Asociar usuario')).toBeUndefined();
  });

  it('desvincular exige motivo (mínimo 3 caracteres) y lo envía; el historial se conserva', () => {
    const { fixture, el, button } = open(['clinic:read', 'professional:link'], { links: [link()] });
    button('Desvincular')!.click();
    fixture.detectChanges();
    const confirm = () => Array.from(el.querySelectorAll<HTMLButtonElement>('sn-sticky-actions button')).find((b) => b.textContent?.includes('Desvincular'))!;
    expect(confirm().disabled).toBe(true);
    const t = el.querySelector<HTMLTextAreaElement>('#unlink-reason')!;
    t.value = 'ab';
    t.dispatchEvent(new Event('input'));
    fixture.detectChanges();
    expect(confirm().disabled).toBe(true);
    t.value = 'Cambio de consultorio';
    t.dispatchEvent(new Event('input'));
    fixture.detectChanges();
    confirm().click();
    const req = http.expectOne((r) => r.method === 'POST' && r.url === '/api/clinic/professional-links/l1/unlink');
    expect(req.request.body).toEqual({ reason: 'Cambio de consultorio' });
    req.flush(link({ current: false, unlinkedAt: '2026-12-02T10:00:00Z', unlinkReason: 'Cambio de consultorio' }));
    http.expectOne((r) => r.url === '/api/clinic/professional-links').flush([link({ current: false, unlinkedAt: '2026-12-02T10:00:00Z', unlinkReason: 'Cambio de consultorio' })]);
    http.expectOne('/api/admin/users').flush([acct()]);
    fixture.detectChanges();
    expect(el.textContent).toContain('El historial se conserva.');
    button('Historial')!.click();
    fixture.detectChanges();
    expect(el.textContent).toContain('motivo: Cambio de consultorio');
  });

  it('un rechazo del backend al asociar se muestra como mensaje de negocio y vuelve al paso de elección', () => {
    const { fixture, el, button } = open(['clinic:read', 'professional:link']);
    button('Asociar usuario')!.click();
    fixture.detectChanges();
    const s = el.querySelector<HTMLSelectElement>('#link-user')!;
    s.value = 'u1';
    s.dispatchEvent(new Event('change'));
    fixture.detectChanges();
    button('Revisar asociación')!.click();
    fixture.detectChanges();
    const check = el.querySelector<HTMLInputElement>('input[type=checkbox]')!;
    check.checked = true;
    check.dispatchEvent(new Event('change'));
    fixture.detectChanges();
    button('Confirmar asociación')!.click();
    http.expectOne((r) => r.method === 'POST').flush({ detail: 'El usuario ya está asociado a un perfil profesional. Desvincúlelo primero.' }, { status: 409, statusText: 'x' });
    http.expectOne((r) => r.url === '/api/clinic/professional-links').flush([]);
    http.expectOne('/api/admin/users').flush([acct()]);
    fixture.detectChanges();
    expect(el.querySelector('[role=alert]')?.textContent).toContain('Desvincúlelo primero.');
    expect(button('Revisar asociación')).toBeDefined();
  });
});
