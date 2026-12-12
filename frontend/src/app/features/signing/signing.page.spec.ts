import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { SigningPage, extractToken } from './signing.page';
import { SIGNING_STATEMENTS } from './signing.constants';

const INFO: Record<string, unknown> = { decisions: [], role: 'PATIENT', templateName: 'Consentimiento ficticio', expiresAt: '2030-01-01T10:00:00Z', attemptsLeft: 5 };
const UNAVAILABLE = 'El enlace no es válido o ya no está disponible.';

describe('SigningPage', () => {
  let http: HttpTestingController;
  let fixture: ComponentFixture<SigningPage>;
  let el: HTMLElement;
  let revoke: ReturnType<typeof vi.fn>;

  async function settle() {
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();
  }

  async function setup(hash = '#tok-123', flushOpen: 'ok' | 'none' | number = 'ok', info: Record<string, unknown> = INFO) {
    globalThis.history.replaceState(null, '', '/firmar' + hash);
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(SigningPage);
    el = fixture.nativeElement as HTMLElement;
    fixture.detectChanges();
    if (flushOpen === 'ok') {
      http.expectOne('/api/public/signing/open').flush(info);
    } else if (typeof flushOpen === 'number') {
      http.expectOne('/api/public/signing/open').flush({ detail: UNAVAILABLE }, { status: flushOpen, statusText: 'x' });
    }
    await settle();
  }

  async function typeOtp(value: string) {
    const input = el.querySelector<HTMLInputElement>('#otp')!;
    input.value = value;
    input.dispatchEvent(new Event('input'));
    await settle();
  }

  async function toSigningStep() {
    await typeOtp('123456');
    el.querySelector<HTMLButtonElement>('form button[type=submit]')!.click();
    http.expectOne('/api/public/signing/document').flush(new Blob(['%PDF'], { type: 'application/pdf' }));
    await settle();
  }

  const check = async (index: number) => {
    const boxes = el.querySelectorAll<HTMLInputElement>('input[type=checkbox]');
    boxes[index].checked = true;
    boxes[index].dispatchEvent(new Event('change'));
    await settle();
  };

  const stroke = async () => {
    const pad = fixture.debugElement.query((d) => d.name === 'sn-signature-pad');
    pad.triggerEventHandler('strokeChange', 'iVBORstroke');
    await settle();
  };

  const signButton = () => Array.from(el.querySelectorAll('button')).find((b) => b.textContent?.trim() === 'Firmar')!;
  const buttonByText = (text: string) => Array.from(el.querySelectorAll('button')).find((b) => b.textContent?.includes(text))!;

  beforeEach(() => {
    revoke = vi.fn();
    globalThis.URL.createObjectURL = vi.fn(() => 'blob:fake-url');
    globalThis.URL.revokeObjectURL = revoke as unknown as typeof URL.revokeObjectURL;
    localStorage.clear();
    sessionStorage.clear();
  });

  afterEach(() => {
    http.verify();
    globalThis.history.replaceState(null, '', '/');
  });

  it('lee el token del fragmento y lo envía solo en el cuerpo', async () => {
    globalThis.history.replaceState(null, '', '/firmar#tok-123');
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(SigningPage);
    fixture.detectChanges();
    const req = http.expectOne('/api/public/signing/open');
    expect(req.request.body).toEqual({ token: 'tok-123' });
    expect(req.request.url).not.toContain('tok-123');
    req.flush(INFO);
  });

  it('limpia el fragmento de la barra de direcciones', async () => {
    await setup();
    expect(globalThis.location.hash).toBe('');
    expect(globalThis.location.pathname).toBe('/firmar');
  });

  it('nunca guarda el token en el almacenamiento del navegador', async () => {
    await setup();
    expect(localStorage.length).toBe(0);
    expect(sessionStorage.length).toBe(0);
  });

  it('muestra documento, rol y campo de código accesible', async () => {
    await setup();
    expect(el.textContent).toContain('Documento para firmar: Consentimiento ficticio');
    expect(el.textContent).toContain('Paciente');
    const otp = el.querySelector<HTMLInputElement>('#otp')!;
    expect(otp.getAttribute('inputmode')).toBe('numeric');
    expect(otp.getAttribute('autocomplete')).toBe('one-time-code');
    expect(el.textContent).not.toContain('tok-123');
  });

  it('nunca muestra la palabra Sonrisa y usa un solo logo', async () => {
    await setup();
    expect(el.textContent).not.toContain('Sonrisa');
    expect(el.querySelectorAll('.brand__logo').length).toBe(1);
  });

  it('sin fragmento permite pegar el enlace', async () => {
    await setup('', 'none');
    expect(el.querySelector('#token')).not.toBeNull();
    const input = el.querySelector<HTMLInputElement>('#token')!;
    input.value = 'https://x.test/firmar#pegado-9';
    input.dispatchEvent(new Event('input'));
    await settle();
    el.querySelector<HTMLButtonElement>('form button')!.click();
    const req = http.expectOne('/api/public/signing/open');
    expect(req.request.body).toEqual({ token: 'pegado-9' });
    req.flush(INFO);
    await settle();
    expect(el.querySelector('#otp')).not.toBeNull();
  });

  it('extractToken acepta enlace completo o token suelto', () => {
    expect(extractToken(' https://a/firmar#abc ')).toBe('abc');
    expect(extractToken('abc')).toBe('abc');
  });

  it('el botón Ver documento exige 6 dígitos', async () => {
    await setup();
    await typeOtp('12ab');
    const btn = el.querySelector<HTMLButtonElement>('form button[type=submit]')!;
    expect(btn.disabled).toBe(true);
    await typeOtp('123456');
    expect(btn.disabled).toBe(false);
  });

  it('código incorrecto muestra el mensaje con intentos restantes y se queda en el paso 1', async () => {
    await setup();
    await typeOtp('000000');
    el.querySelector<HTMLButtonElement>('form button[type=submit]')!.click();
    http
      .expectOne('/api/public/signing/document')
      .flush(new Blob([JSON.stringify({ detail: 'Código incorrecto. Intentos restantes: 4.' })]), { status: 403, statusText: 'Forbidden' });
    await new Promise((r) => setTimeout(r));
    await settle();
    const alert = el.querySelector('[role=alert]')!;
    expect(alert.textContent).toContain('Intentos restantes: 4.');
    expect(el.querySelector('#otp')).not.toBeNull();
  });

  it('enlace vencido (410) muestra estado final sin reintento', async () => {
    await setup('#tok-123', 410);
    const alert = el.querySelector('[role=alert]')!;
    expect(alert.textContent).toContain('Este enlace ya no está disponible. Pide uno nuevo al consultorio.');
    expect(el.querySelector('#otp')).toBeNull();
    expect(el.querySelector('button')).toBeNull();
  });

  it('404 en el paso del documento también es final', async () => {
    await setup();
    await typeOtp('123456');
    el.querySelector<HTMLButtonElement>('form button[type=submit]')!.click();
    http.expectOne('/api/public/signing/document').flush(new Blob([]), { status: 404, statusText: 'x' });
    await new Promise((r) => setTimeout(r));
    await settle();
    expect(el.textContent).toContain('Este enlace ya no está disponible');
    expect(el.querySelector('#otp')).toBeNull();
  });

  it('tras abrir el PDF muestra el visor y el enlace de respaldo', async () => {
    await setup();
    await toSigningStep();
    expect(el.querySelector('iframe')).not.toBeNull();
    expect(el.textContent).toContain('Abrir el PDF en otra pestaña');
    expect(el.querySelector('a[target=_blank]')!.getAttribute('rel')).toContain('noopener');
  });

  it('Firmar permanece deshabilitado hasta cumplir todas las condiciones', async () => {
    await setup();
    await toSigningStep();
    expect(signButton().disabled).toBe(true);
    await check(0);
    await check(1);
    expect(signButton().disabled).toBe(true); // falta el trazo
    await stroke();
    expect(signButton().disabled).toBe(false);
  });

  it('ofrece una sola casilla por declaración (sin control de lectura duplicado)', async () => {
    await setup();
    await toSigningStep();
    const boxes = el.querySelectorAll<HTMLInputElement>('input[type=checkbox]');
    expect(boxes.length).toBe(2);
    expect(el.textContent).toContain('Declaro que leí el documento completo.');
    expect(el.textContent).not.toContain('He leído el documento completo');
  });

  it('pide confirmación y envía el cuerpo esperado', async () => {
    await setup();
    await toSigningStep();
    await check(0);
    await check(1);
    await stroke();
    signButton().click();
    await settle();
    expect(el.textContent).toContain('Se registrará tu firma y no podrá modificarse.');
    http.expectNone('/api/public/signing/sign');
    buttonByText('Sí, firmar').click();
    const req = http.expectOne('/api/public/signing/sign');
    expect(req.request.body).toEqual({
      token: 'tok-123',
      otp: '123456',
      signature: {
        readComplete: true,
        acceptedStatements: [SIGNING_STATEMENTS.readComplete.code, SIGNING_STATEMENTS.expressAcceptance.code],
        strokePng: 'iVBORstroke',
        decisions: [],
      },
    });
    req.flush({ documentStatus: 'FIRMADO', participantStatus: 'SIGNED' });
    await settle();
    const status = el.querySelector('[role=status]')!;
    expect(status.textContent).toContain('Tu firma quedó registrada. Puedes cerrar esta página.');
    expect(el.querySelector('iframe')).toBeNull();
  });

  it('un 422 al firmar muestra el mensaje y permite seguir', async () => {
    await setup();
    await toSigningStep();
    await check(0);
    await check(1);
    await stroke();
    signButton().click();
    await settle();
    buttonByText('Sí, firmar').click();
    http.expectOne('/api/public/signing/sign').flush({ detail: 'Falta una decisión de autorización.' }, { status: 422, statusText: 'x' });
    await new Promise((r) => setTimeout(r));
    await settle();
    expect(el.querySelector('[role=alert]')!.textContent).toContain('Falta una decisión de autorización.');
    expect(signButton()).toBeDefined();
  });

  it('rechazar pide confirmación y envía el motivo opcional', async () => {
    await setup();
    await toSigningStep();
    buttonByText('No deseo firmar').click();
    await settle();
    const area = el.querySelector<HTMLTextAreaElement>('#reason')!;
    expect(area.getAttribute('maxlength')).toBe('300');
    area.value = 'Prefiero consultarlo';
    area.dispatchEvent(new Event('input'));
    await settle();
    buttonByText('Confirmar rechazo').click();
    const req = http.expectOne('/api/public/signing/reject');
    expect(req.request.body).toEqual({ token: 'tok-123', otp: '123456', reason: 'Prefiero consultarlo' });
    req.flush({ documentStatus: 'RECHAZADO', participantStatus: 'REJECTED' });
    await settle();
    expect(el.querySelector('[role=status]')!.textContent).toContain('no deseas firmar');
  });

  it('rechazar sin motivo envía null', async () => {
    await setup();
    await toSigningStep();
    buttonByText('No deseo firmar').click();
    await settle();
    buttonByText('Confirmar rechazo').click();
    const req = http.expectOne('/api/public/signing/reject');
    expect(req.request.body.reason).toBeNull();
    req.flush({ documentStatus: 'RECHAZADO', participantStatus: 'REJECTED' });
  });

  it('error de red muestra reintento accesible y vuelve a llamar', async () => {
    await setup();
    await typeOtp('123456');
    el.querySelector<HTMLButtonElement>('form button[type=submit]')!.click();
    http.expectOne('/api/public/signing/document').error(new ProgressEvent('error'));
    await new Promise((r) => setTimeout(r));
    await settle();
    expect(el.querySelector('[role=alert]')!.textContent).toContain('No se pudo conectar');
    buttonByText('Reintentar').click();
    http.expectOne('/api/public/signing/document').flush(new Blob(['%PDF']));
  });

  it('revoca el object URL al destruirse y no deja el token a la vista', async () => {
    await setup();
    await toSigningStep();
    fixture.destroy();
    expect(revoke).toHaveBeenCalledWith('blob:fake-url');
    expect(localStorage.length + sessionStorage.length).toBe(0);
  });

  describe('decisiones de autorización', () => {
    const WITH = { ...INFO, decisions: [{ key: 'ANESTESIA', label: '¿Autoriza la anestesia local?' }, { key: 'FOTOS', label: '¿Autoriza fotografías?' }] };

    const pick = async (index: number) => {
      const radios = el.querySelectorAll<HTMLInputElement>('input[type=radio]');
      radios[index].checked = true;
      radios[index].dispatchEvent(new Event('change'));
      await settle();
    };

    it('sin decisiones no muestra controles', async () => {
      await setup();
      await toSigningStep();
      expect(el.querySelector('input[type=radio]')).toBeNull();
    });

    it('sin responder todas, Firmar queda deshabilitado y no hay opción preseleccionada', async () => {
      await setup('#tok-123', 'ok', WITH);
      await toSigningStep();
      expect(el.textContent).toContain('¿Autoriza la anestesia local?');
      expect(Array.from(el.querySelectorAll<HTMLInputElement>('input[type=radio]')).some((r) => r.checked)).toBe(false);
      await check(0);
      await check(1);
      await stroke();
      await pick(0);
      expect(signButton().disabled).toBe(true);
      await pick(3);
      expect(signButton().disabled).toBe(false);
    });

    it('envía las respuestas en signature.decisions', async () => {
      await setup('#tok-123', 'ok', WITH);
      await toSigningStep();
      await check(0);
      await check(1);
      await stroke();
      await pick(0);
      await pick(3);
      signButton().click();
      await settle();
      buttonByText('Sí, firmar').click();
      const req = http.expectOne('/api/public/signing/sign');
      expect(req.request.body.signature.decisions).toEqual([
        { key: 'ANESTESIA', decision: 'AUTHORIZE' },
        { key: 'FOTOS', decision: 'DENY' },
      ]);
      req.flush({ documentStatus: 'FIRMADO', participantStatus: 'SIGNED' });
    });
  });
});
