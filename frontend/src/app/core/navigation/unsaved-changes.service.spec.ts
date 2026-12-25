import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { SessionService } from '../auth/session.service';
import { UnsavedChanges } from './unsaved-changes.service';

describe('UnsavedChanges', () => {
  const isAuthenticated = signal(true);
  let unsaved: UnsavedChanges;

  beforeEach(() => {
    isAuthenticated.set(true);
    TestBed.configureTestingModule({ providers: [{ provide: SessionService, useValue: { isAuthenticated } }] });
    unsaved = TestBed.inject(UnsavedChanges);
  });

  it('sin sesión no retiene la salida, aunque el formulario siga montado y con cambios', () => {
    unsaved.watch(() => true);
    isAuthenticated.set(false);
    expect(unsaved.canLeave()).toBe(true);
    expect(unsaved.asking()).toBe(false);
    expect(unsaved.pending()).toBe(false);
  });

  it('si la sesión termina con el aviso abierto, la salida del bloqueo lo cierra y continúa', async () => {
    unsaved.watch(() => true);
    const first = unsaved.canLeave();
    expect(unsaved.asking()).toBe(true);
    isAuthenticated.set(false);
    expect(unsaved.canLeave()).toBe(true);
    expect(unsaved.asking()).toBe(false);
    expect(await first).toBe(false);
  });

  it('deja de vigilar al cerrarse el formulario', () => {
    const stop = unsaved.watch(() => true);
    stop();
    expect(unsaved.canLeave()).toBe(true);
  });
});
