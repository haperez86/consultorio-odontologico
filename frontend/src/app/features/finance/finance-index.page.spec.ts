import { provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { signInWith } from '../../core/auth/testing';
import { FinanceIndexPage } from './finance-index.page';

describe('FinanceIndexPage', () => {
  function render(permissions: string[]) {
    TestBed.configureTestingModule({ providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()] });
    signInWith(permissions);
    const fixture = TestBed.createComponent(FinanceIndexPage);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  it('enlaza a buscar paciente y, con permiso, a la configuración', () => {
    const el = render(['finance:read', 'finance:config:manage']);
    expect(el.querySelector('a[href="/pacientes"]')).not.toBeNull();
    expect(el.querySelector('a[href="/finanzas/configuracion"]')).not.toBeNull();
  });

  it('sin finance:config:manage no muestra la configuración', () => {
    const el = render(['finance:read']);
    expect(el.querySelector('a[href="/finanzas/configuracion"]')).toBeNull();
  });

  it('muestra gastos y laboratorios solo con sus permisos de lectura', () => {
    const all = render(['finance:read', 'finance:expense:read', 'finance:lab:read']);
    expect(all.querySelector('a[href="/finanzas/gastos"]')).not.toBeNull();
    expect(all.querySelector('a[href="/finanzas/laboratorios"]')).not.toBeNull();
  });

  it('sin permisos de gastos ni laboratorios no ofrece esos enlaces', () => {
    TestBed.resetTestingModule();
    const el = render(['finance:read']);
    expect(el.querySelector('a[href="/finanzas/gastos"]')).toBeNull();
    expect(el.querySelector('a[href="/finanzas/laboratorios"]')).toBeNull();
  });

  it('el subtítulo no menciona lo que la persona no puede ver', () => {
    const sub = () => document.querySelector('.sn-page-head__sub')!.textContent!.trim();
    render(['finance:read']);
    expect(sub()).toBe('Cuentas de pacientes del consultorio.');
    TestBed.resetTestingModule();
    const el = render(['finance:read', 'finance:expense:read', 'finance:lab:read', 'finance:report:read']);
    expect(el.querySelector('.sn-page-head__sub')!.textContent!.trim()).toBe('Cuentas de pacientes, gastos, laboratorios y reportes del consultorio.');
  });

  it('enlaza a reportes solo con finance:report:read', () => {
    expect(render(['finance:read', 'finance:report:read']).querySelector('a[href="/finanzas/reportes"]')).not.toBeNull();
    TestBed.resetTestingModule();
    expect(render(['finance:read']).querySelector('a[href="/finanzas/reportes"]')).toBeNull();
  });
});
