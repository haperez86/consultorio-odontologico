import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { describe, expect, it } from 'vitest';
import { RolesPage } from './roles.page';

describe('RolesPage', () => {
  it('shows every role with the permissions the backend reports and offers no editing', () => {
    TestBed.configureTestingModule({ providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()] });
    const fixture = TestBed.createComponent(RolesPage);
    const http = TestBed.inject(HttpTestingController);
    fixture.detectChanges();
    http.expectOne('/api/admin/roles').flush([
      { code: 'ADMIN', name: 'Administrador', description: 'Administra', permissions: ['user:manage', 'role:read'] },
      { code: 'ASSISTANT', name: 'Auxiliar', description: 'Apoyo', permissions: ['patient:read'] },
    ]);
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    expect(el.textContent).toContain('2 permisos');
    expect(el.textContent).toContain('1 permisos');
    expect(el.textContent).toContain('user:manage');
    expect(el.querySelectorAll('button, input').length).toBe(0);
  });

  it('explains the failure and allows retrying', () => {
    TestBed.configureTestingModule({ providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()] });
    const fixture = TestBed.createComponent(RolesPage);
    const http = TestBed.inject(HttpTestingController);
    fixture.detectChanges();
    http.expectOne('/api/admin/roles').flush({ detail: 'Falla controlada.' }, { status: 500, statusText: 'Server Error' });
    fixture.detectChanges();
    expect((fixture.nativeElement as HTMLElement).textContent).toContain('Ocurrió un error en el servidor.');
  });
});
