import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { signInWith } from '../../../core/auth/testing';
import { labBalance } from '../finance-fixtures';
import { LaboratoriesPage } from './laboratories.page';

const LAB = { id: 'l1', name: 'Laboratorio de Prueba', contact: 'contacto@example.test', active: true };

describe('LaboratoriesPage', () => {
  let http: HttpTestingController;

  function setup(permissions: string[], labs: object[]) {
    TestBed.configureTestingModule({ providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
    signInWith(permissions);
    const fixture = TestBed.createComponent(LaboratoriesPage);
    fixture.detectChanges();
    http.expectOne('/api/finance/laboratories').flush(labs);
    return { fixture, el: fixture.nativeElement as HTMLElement };
  }

  afterEach(() => http.verify());

  it('muestra costo registrado, pagado y pendiente por separado cuando la lista los trae', () => {
    const { fixture, el } = setup(['finance:lab:read'], [{ ...LAB, costRegistered: '200000', paid: '50000', outstanding: '150000' }]);
    fixture.detectChanges();
    const text = (k: string) => (el.querySelector(`[data-test="lab-${k}"]`)?.textContent ?? '').replace(/ /g, ' ');
    expect(text('cost')).toContain('$ 200.000');
    expect(text('paid')).toContain('$ 50.000');
    expect(text('outstanding')).toContain('$ 150.000');
  });

  it('si la lista no trae saldos los consulta por laboratorio', () => {
    const { fixture, el } = setup(['finance:lab:read'], [LAB]);
    http.expectOne('/api/finance/laboratories/l1/balance').flush(labBalance());
    fixture.detectChanges();
    expect((el.querySelector('[data-test="lab-outstanding"]')?.textContent ?? '').replace(/ /g, ' ')).toContain('$ 150.000');
  });

  it('solo con finance:lab:write ofrece crear, editar y activar', () => {
    const { el } = setup(['finance:lab:read'], [{ ...LAB, outstanding: '0' }]);
    const labels = Array.from(el.querySelectorAll('button')).map((b) => b.textContent?.trim());
    expect(labels).not.toContain('Nuevo laboratorio');
    expect(labels).not.toContain('Editar');
  });

  it('crea un laboratorio y valida el nombre', () => {
    const { fixture, el } = setup(['finance:lab:read', 'finance:lab:write'], []);
    fixture.detectChanges();
    expect(el.textContent).toContain('Aún no hay laboratorios registrados');
    (Array.from(el.querySelectorAll('button')).find((b) => b.textContent?.trim() === 'Nuevo laboratorio') as HTMLButtonElement).click();
    fixture.detectChanges();
    const form = () => el.querySelector('sn-sheet form') as HTMLFormElement;
    form().dispatchEvent(new Event('submit'));
    fixture.detectChanges();
    http.expectNone((r) => r.method === 'POST');
    expect(el.textContent).toContain('El nombre es obligatorio');
    const name = el.querySelector('#lab-name') as HTMLInputElement;
    name.value = 'Laboratorio de Prueba';
    name.dispatchEvent(new Event('input'));
    form().dispatchEvent(new Event('submit'));
    const req = http.expectOne((r) => r.url === '/api/finance/laboratories' && r.method === 'POST');
    expect(req.request.body).toEqual({ name: 'Laboratorio de Prueba', contact: null });
    req.flush(LAB);
    http.expectOne((r) => r.url === '/api/finance/laboratories' && r.method === 'GET').flush([]);
  });

  it('muestra error con reintento cuando falla la carga', () => {
    TestBed.configureTestingModule({ providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
    signInWith(['finance:lab:read']);
    const fixture = TestBed.createComponent(LaboratoriesPage);
    fixture.detectChanges();
    http.expectOne('/api/finance/laboratories').flush({ detail: 'x' }, { status: 403, statusText: 'Forbidden' });
    fixture.detectChanges();
    expect((fixture.nativeElement as HTMLElement).textContent).toContain('Reintentar');
  });
});
