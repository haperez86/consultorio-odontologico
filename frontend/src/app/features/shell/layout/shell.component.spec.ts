import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Component } from '@angular/core';
import { Router, provideRouter } from '@angular/router';
import { signInWith } from '../../../core/auth/testing';
import { ShellComponent } from './shell.component';

@Component({ template: '' })
class EmptyPage {}

describe('ShellComponent', () => {
  let http: HttpTestingController;

  function setup(permissions: string[]) {
    TestBed.configureTestingModule({
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()],
    });
    http = TestBed.inject(HttpTestingController);
    signInWith(permissions);
    const fixture = TestBed.createComponent(ShellComponent);
    fixture.detectChanges();
    http.expectOne('/api/public/branding').flush({ clinicName: 'Consultorio Ficticio', productName: 'Producto interno' });
    fixture.detectChanges();
    return { fixture, el: fixture.nativeElement as HTMLElement };
  }

  afterEach(() => http.verify());

  const labels = (el: HTMLElement, sel: string) =>
    Array.from(el.querySelectorAll(sel)).map((n) => n.textContent?.trim());

  it('renderiza barra lateral y barra inferior con enlaces según permisos', () => {
    const { el } = setup(['patient:read', 'service:read', 'appointment:read']);
    expect(labels(el, '.sidebar .navlink')).toEqual(['Panel', 'Agenda', 'Pacientes', 'Servicios']);
    expect(labels(el, '.bottomnav .bottomnav__item')).toEqual(['Panel', 'Agenda', 'Pacientes', 'Más']);
    expect(el.querySelector('.topbar')).not.toBeNull();
    // Un logo por navegación (cabecera móvil y barra lateral), sin nombre repetido como texto.
    expect(el.querySelector('.topbar a.brand')?.getAttribute('aria-label')).toBe('Consultorio Ficticio, ir al panel');
    expect(el.querySelector('.sidebar .brand__logo')).not.toBeNull();
    expect(el.querySelector('.brand__name')).toBeNull();
    expect(el.textContent).not.toContain('Sonrisa');
  });

  it('oculta lo que el usuario no puede ver', () => {
    const { el } = setup([]);
    expect(labels(el, '.sidebar .navlink')).toEqual(['Panel']);
    expect(labels(el, '.bottomnav .bottomnav__item')).toEqual(['Panel', 'Más']);
  });

  it('"Más" abre una hoja con Servicios, cambiar contraseña y cerrar sesión', () => {
    const { el, fixture } = setup(['service:read']);
    el.querySelector<HTMLButtonElement>('.bottomnav button')!.click();
    fixture.detectChanges();
    const sheet = el.ownerDocument.querySelector('sn-sheet')!;
    expect(sheet.textContent).toContain('Servicios');
    expect(sheet.textContent).toContain('Cambiar contraseña');
    expect(sheet.textContent).toContain('Cerrar sesión');
    sheet.querySelector('[role="dialog"]')!.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
    fixture.detectChanges();
    expect(el.ownerDocument.querySelector('sn-sheet')).toBeNull();
  });

  it('conserva el menú de usuario con cambiar contraseña y cerrar sesión', () => {
    const { el, fixture } = setup([]);
    el.querySelector<HTMLButtonElement>('.usermenu__toggle')!.click();
    fixture.detectChanges();
    const panel = el.querySelector('#user-menu')!;
    expect(panel.textContent).toContain('Cambiar contraseña');
    expect(panel.textContent).toContain('Cerrar sesión');
  });

  it('muestra «Finanzas» solo con finance:read (en la hoja «Más»)', () => {
    const { el, fixture } = setup(['finance:read']);
    expect(labels(el, '.sidebar .navlink')).toEqual(['Panel', 'Finanzas']);
    el.querySelector<HTMLButtonElement>('.bottomnav button')!.click();
    fixture.detectChanges();
    expect(el.ownerDocument.querySelector('sn-sheet')!.textContent).toContain('Finanzas');
  });

  it('sin finance:read no aparece «Finanzas»', () => {
    const { el } = setup(['patient:read']);
    expect(labels(el, '.sidebar .navlink')).not.toContain('Finanzas');
  });

  it('agrupa la navegación y omite los grupos sin enlaces permitidos', () => {
    const { el } = setup(['finance:read', 'service:read', 'patient:read']);
    const groups = Array.from(el.querySelectorAll('.sidebar .navgroup')).map((g) => [
      g.querySelector('.navgroup__label')!.textContent,
      ...Array.from(g.querySelectorAll('.navlink')).map((n) => n.textContent?.trim()),
    ]);
    expect(groups).toEqual([
      ['Día a día', 'Panel', 'Pacientes'],
      ['Gestión', 'Finanzas', 'Servicios'],
    ]);
  });

  it('marca «Más» al abrir una sección secundaria y solo entonces', async () => {
    const { el, fixture } = setup(['patient:read', 'finance:read']);
    const router = TestBed.inject(Router);
    router.resetConfig([{ path: '**', component: EmptyPage }]);
    const current = async (url: string) => {
      await router.navigateByUrl(url);
      fixture.detectChanges();
      return el.querySelector('.bottomnav button')!.getAttribute('aria-current');
    };
    expect(await current('/finanzas/reportes?tipo=x')).toBe('true');
    expect(await current('/pacientes/p1/cuenta')).toBeNull();
    expect(await current('/')).toBeNull();
  });

  it('marca «Agenda» también en el detalle de una cita', async () => {
    const { el, fixture } = setup(['appointment:read']);
    const router = TestBed.inject(Router);
    router.resetConfig([{ path: '**', component: EmptyPage }]);
    await router.navigateByUrl('/citas/a1');
    fixture.detectChanges();
    const active = Array.from(el.querySelectorAll('[aria-current="page"]')).map((n) => n.textContent?.trim());
    expect(active).toEqual(['Agenda', 'Agenda']); // barra lateral y barra móvil
  });
});
