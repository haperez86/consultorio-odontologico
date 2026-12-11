import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { fakeUser } from '../../../core/auth/testing';
import { LoginPage } from './login.page';

describe('LoginPage', () => {
  let http: HttpTestingController;
  let router: Router;

  async function setup() {
    TestBed.configureTestingModule({
      imports: [LoginPage],
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()],
    });
    http = TestBed.inject(HttpTestingController);
    router = TestBed.inject(Router);
    const fixture = TestBed.createComponent(LoginPage);
    fixture.detectChanges();
    http
      .expectOne('/api/public/branding')
      .flush({ clinicName: 'Consultorio Ficticio', productName: 'Sonrisa' });
    await fixture.whenStable();
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    const type = (id: string, value: string) => {
      const input = el.querySelector<HTMLInputElement>(`#${id}`)!;
      input.value = value;
      input.dispatchEvent(new Event('input'));
      input.dispatchEvent(new Event('blur'));
    };
    const submit = async () => {
      el.querySelector('form')!.dispatchEvent(new Event('submit'));
      fixture.detectChanges();
      await fixture.whenStable();
      fixture.detectChanges();
    };
    return { fixture, el, type, submit };
  }

  afterEach(() => http.verify());

  it('muestra la marca y el nombre del consultorio desde el backend', async () => {
    const { el } = await setup();
    expect(el.querySelector('.login__product')?.textContent).toContain('Sonrisa');
    expect(el.querySelector('.login__clinic')?.textContent).toContain('Consultorio Ficticio');
  });

  it('valida campos obligatorios y no envía la petición', async () => {
    const { el, submit } = await setup();
    await submit();
    expect(el.textContent).toContain('Ingresa tu correo electrónico.');
    expect(el.textContent).toContain('Ingresa tu contraseña.');
    http.expectNone('/api/auth/login');
  });

  it('valida el formato del correo', async () => {
    const { el, type, submit } = await setup();
    type('email', 'no-es-correo');
    type('password', 'algo');
    await submit();
    expect(el.textContent).toContain('Ingresa un correo electrónico válido.');
    http.expectNone('/api/auth/login');
  });

  it('muestra mensaje genérico ante 401 y limpia la contraseña', async () => {
    const { el, type, submit, fixture } = await setup();
    type('email', 'a@example.test');
    type('password', 'incorrecta');
    await submit();
    http.expectOne('/api/auth/login').flush({ detail: 'x' }, { status: 401, statusText: 'Unauthorized' });
    fixture.detectChanges();
    expect(el.querySelector('[role="alert"]')?.textContent).toContain('Correo o contraseña incorrectos.');
    expect(el.querySelector<HTMLInputElement>('#password')!.value).toBe('');
  });

  it('muestra error de conexión cuando el servidor no responde', async () => {
    const { el, type, submit, fixture } = await setup();
    type('email', 'a@example.test');
    type('password', 'x');
    await submit();
    http.expectOne('/api/auth/login').error(new ProgressEvent('error'));
    fixture.detectChanges();
    expect(el.querySelector('[role="alert"]')?.textContent).toContain('No se pudo conectar');
  });

  it('login correcto navega al panel', async () => {
    const { type, submit } = await setup();
    const nav = vi.spyOn(router, 'navigateByUrl').mockResolvedValue(true);
    type('email', 'a@example.test');
    type('password', 'ok');
    await submit();
    http.expectOne('/api/auth/login').flush(fakeUser());
    expect(nav).toHaveBeenCalledWith('/');
  });

  it('con mustChangePassword navega a /cambiar-contrasena', async () => {
    const { type, submit } = await setup();
    const nav = vi.spyOn(router, 'navigate').mockResolvedValue(true);
    type('email', 'a@example.test');
    type('password', 'ok');
    await submit();
    http.expectOne('/api/auth/login').flush(fakeUser({ mustChangePassword: true }));
    expect(nav).toHaveBeenCalledWith(['/cambiar-contrasena']);
  });
});
