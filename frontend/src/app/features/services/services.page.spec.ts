import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { signInWith } from '../../core/auth/testing';
import { ServiceResponse } from './service.models';
import { ServicesPage } from './services.page';

const svc = (o: Partial<ServiceResponse> = {}): ServiceResponse => ({
  id: 's1',
  name: 'Servicio de prueba',
  description: null,
  category: null,
  suggestedDurationMinutes: null,
  priceType: null,
  referencePrice: null,
  active: true,
  createdAt: '2026-01-01T00:00:00Z',
  updatedAt: '2026-01-01T00:00:00Z',
  ...o,
});

describe('ServicesPage', () => {
  let http: HttpTestingController;

  function setup(permissions: string[]) {
    TestBed.configureTestingModule({
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()],
    });
    http = TestBed.inject(HttpTestingController);
    signInWith(permissions);
    const fixture = TestBed.createComponent(ServicesPage);
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    const respond = (body: object, status = 200) => {
      http.expectOne((r) => r.url === '/api/services').flush(body, { status, statusText: 'x' });
      fixture.detectChanges();
    };
    return { fixture, el, respond };
  }

  afterEach(() => http.verify());

  it('muestra carga y luego tarjetas (móvil) y tabla (escritorio) con el mismo contenido', () => {
    const { el, respond } = setup(['service:read']);
    expect(el.textContent).toContain('Cargando servicios');
    respond([svc(), svc({ id: 's2', name: 'Otro servicio', suggestedDurationMinutes: 30 })]);
    expect(el.querySelectorAll('ul.sn-cards > li').length).toBe(2);
    expect(el.querySelectorAll('table.sn-table tbody tr').length).toBe(2);
    expect(el.textContent).toContain('30 min');
    expect(el.textContent).toContain('Sin definir');
  });

  it('consulta solo activos por defecto', () => {
    const { respond } = setup(['service:read']);
    const req = http.expectOne((r) => r.url === '/api/services');
    expect(req.request.params.get('active')).toBe('true');
    req.flush([]);
  });

  it('estado vacío', () => {
    const { el, respond } = setup(['service:read']);
    respond([]);
    expect(el.textContent).toContain('No hay servicios');
  });

  it('error con reintento', () => {
    const { el, fixture, respond } = setup(['service:read']);
    respond({}, 500);
    expect(el.querySelector('[role="alert"]')?.textContent).toContain('error en el servidor');
    el.querySelector<HTMLButtonElement>('sn-state button')!.click();
    fixture.detectChanges();
    respond([svc()]);
    expect(el.querySelectorAll('ul.sn-cards > li').length).toBe(1);
  });

  it('sin service:manage no hay acciones ni precio si no llega referencePrice', () => {
    const { el, respond } = setup(['service:read']);
    respond([svc()]);
    expect(el.textContent).not.toContain('Nuevo servicio');
    expect(el.textContent).not.toContain('Editar');
    expect(el.textContent).not.toContain('Precio de referencia');
  });

  it('sin manage pero con referencePrice lo muestra', () => {
    const { el, respond } = setup(['service:read']);
    respond([svc({ referencePrice: 50000, priceType: 'FROM' })]);
    expect(el.textContent).toContain('Desde: 50.000');
  });

  it('con service:manage muestra precio, acciones y crea un servicio', () => {
    const { el, fixture, respond } = setup(['service:read', 'service:manage']);
    respond([svc()]);
    expect(el.textContent).toContain('Precio de referencia');
    el.querySelector<HTMLButtonElement>('.sn-page-head button')!.click();
    fixture.detectChanges();
    const name = el.querySelector<HTMLInputElement>('#svc-name')!;
    name.value = 'Servicio nuevo de prueba';
    name.dispatchEvent(new Event('input'));
    el.querySelector('sn-sheet form')!.dispatchEvent(new Event('submit'));
    const post = http.expectOne('/api/services');
    expect(post.request.method).toBe('POST');
    expect(post.request.body.name).toBe('Servicio nuevo de prueba');
    expect(post.request.body.referencePrice).toBeNull();
    post.flush(svc());
    fixture.detectChanges();
    respond([svc()]);
    expect(el.querySelector('sn-sheet')).toBeNull();
  });

  it('el formulario exige el nombre y muestra el 409 del servidor', () => {
    const { el, fixture, respond } = setup(['service:read', 'service:manage']);
    respond([]);
    el.querySelector<HTMLButtonElement>('.sn-page-head button')!.click();
    fixture.detectChanges();
    el.querySelector('sn-sheet form')!.dispatchEvent(new Event('submit'));
    fixture.detectChanges();
    http.expectNone('/api/services');
    expect(el.querySelector('sn-sheet')!.textContent).toContain('obligatorio');

    const name = el.querySelector<HTMLInputElement>('#svc-name')!;
    name.value = 'Duplicado';
    name.dispatchEvent(new Event('input'));
    el.querySelector('sn-sheet form')!.dispatchEvent(new Event('submit'));
    http
      .expectOne('/api/services')
      .flush({ detail: 'Ya existe un servicio con ese nombre.' }, { status: 409, statusText: 'Conflict' });
    fixture.detectChanges();
    expect(el.querySelector('sn-sheet [role="alert"]')?.textContent).toContain('Ya existe un servicio');
  });

  it('desactiva tras confirmar', () => {
    const { el, fixture, respond } = setup(['service:read', 'service:manage']);
    respond([svc()]);
    el.querySelector<HTMLButtonElement>('ul.sn-cards .sn-btn--danger')!.click();
    fixture.detectChanges();
    expect(el.querySelector('sn-sheet')!.textContent).toContain('No se elimina');
    const confirm = Array.from(el.querySelectorAll<HTMLButtonElement>('sn-sheet button')).find((b) => b.textContent?.trim() === 'Desactivar')!;
    confirm.click();
    http.expectOne('/api/services/s1/deactivate').flush(svc({ active: false }));
    fixture.detectChanges();
    respond([]);
  });

  it('con finance:read muestra la tarifa vigente y el botón Tarifas; sin él no aparecen', () => {
    const { el, fixture, respond } = setup(['service:read', 'finance:read']);
    respond([
      svc({ currentPrice: { amount: '700000', priceType: 'FIXED', validFrom: '2026-01-01' }, pendingPrices: 1 }),
      svc({ id: 's2', name: 'Sin tarifa', currentPrice: null }),
    ]);
    const text = el.textContent!.replace(/\u00a0/g, ' ');
    expect(text).toContain('Tarifa vigente');
    expect(text).toContain('$ 700.000');
    expect(text).toContain('Sin tarifa validada');
    expect(text).toContain('1 pendiente');
    el.querySelector<HTMLButtonElement>('ul.sn-cards button')!.click();
    fixture.detectChanges();
    http.expectOne('/api/services/s1/prices').flush([]);
    fixture.detectChanges();
    expect(el.querySelector('app-service-tariffs')).not.toBeNull();
  });

  it('sin finance:read no hay columna ni botón de tarifas', () => {
    const { el, respond } = setup(['service:read', 'service:manage']);
    respond([svc()]);
    expect(el.textContent).not.toContain('Tarifa vigente');
    expect(Array.from(el.querySelectorAll('button')).some((b) => b.textContent?.trim() === 'Tarifas')).toBe(false);
  });
});
