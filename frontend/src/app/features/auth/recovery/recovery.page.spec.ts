import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { RecoveryPage } from './recovery.page';

const API = '/api/auth/password-reset';

describe('RecoveryPage', () => {
  let http: HttpTestingController;

  function setup(available: boolean, hash = '') {
    window.history.replaceState(null, '', '/recuperar-contrasena' + hash);
    TestBed.configureTestingModule({ providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
    const fixture = TestBed.createComponent(RecoveryPage);
    fixture.detectChanges();
    http.expectOne(API).flush({ available });
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    const submit = (values: Record<string, string>) => {
      for (const [id, value] of Object.entries(values)) {
        const input = el.querySelector<HTMLInputElement>(`#${id}`)!;
        input.value = value;
        input.dispatchEvent(new Event('input'));
      }
      el.querySelector('form')!.dispatchEvent(new Event('submit'));
      fixture.detectChanges();
    };
    return { fixture, el, submit };
  }

  afterEach(() => {
    // Branding is asked by the logo component.
    http.match('/api/public/branding');
    http.verify();
    window.history.replaceState(null, '', '/');
  });

  it('sin canal de envío remite al administrador y no ofrece formulario', () => {
    const { el } = setup(false);
    expect(el.textContent).toContain('Pide al administrador');
    expect(el.querySelector('form')).toBeNull();
  });

  it('pide el enlace y responde lo mismo exista o no la cuenta', () => {
    const { fixture, el, submit } = setup(true);
    submit({ 'recovery-email': 'usuario@example.test' });
    const post = http.expectOne(`${API}/request`);
    expect(post.request.body).toEqual({ email: 'usuario@example.test' });
    post.flush(null, { status: 202, statusText: 'Accepted' });
    fixture.detectChanges();
    expect(el.textContent).toContain('Si el correo pertenece a una cuenta activa');
  });

  it('toma el token del fragmento, lo quita de la barra y guarda la contraseña nueva', () => {
    const { fixture, el, submit } = setup(true, '#token-sintetico');
    expect(window.location.hash).toBe('');
    submit({ 'recovery-password': 'Another-Synthetic-9', 'recovery-repeat': 'distinta' });
    expect(el.textContent).toContain('Las dos contraseñas deben coincidir.');
    submit({ 'recovery-password': 'Another-Synthetic-9', 'recovery-repeat': 'Another-Synthetic-9' });
    const post = http.expectOne(`${API}/confirm`);
    expect(post.request.body).toEqual({ token: 'token-sintetico', newPassword: 'Another-Synthetic-9' });
    post.flush(null, { status: 204, statusText: 'No Content' });
    fixture.detectChanges();
    expect(el.textContent).toContain('Tu contraseña cambió');
  });
});
