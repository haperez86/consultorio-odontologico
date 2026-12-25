import { TestBed } from '@angular/core/testing';
import { Subscription } from 'rxjs';
import { LAST_ACTIVITY_KEY } from './browser-store';
import { IDLE_MS, IS_USER_EVENT, UserActivity } from './user-activity.service';

const MINUTE = 60_000;

describe('UserActivity', () => {
  let sub: Subscription | undefined;
  let seen: string[];

  beforeEach(() => {
    localStorage.clear();
    vi.useFakeTimers({ toFake: ['Date', 'setTimeout', 'clearTimeout'] });
    vi.setSystemTime(new Date('2026-12-11T12:00:00Z'));
  });
  afterEach(() => {
    sub?.unsubscribe();
    vi.useRealTimers();
  });

  function watch(trustAll = true): UserActivity {
    if (trustAll) {
      TestBed.configureTestingModule({ providers: [{ provide: IS_USER_EVENT, useValue: () => true }] });
    }
    const activity = TestBed.inject(UserActivity);
    seen = [];
    sub = activity.changes$.subscribe((s) => seen.push(s));
    return activity;
  }
  const fire = (type: string, init: KeyboardEventInit = {}) =>
    document.body.dispatchEvent(type === 'keydown' ? new KeyboardEvent(type, { bubbles: true, ...init }) : new Event(type, { bubbles: true }));

  it('el plazo es de 5 minutos y avisa una sola vez', () => {
    expect(IDLE_MS).toBe(5 * MINUTE);
    watch();
    vi.advanceTimersByTime(5 * MINUTE - 1);
    expect(seen).toEqual([]);
    vi.advanceTimersByTime(1);
    expect(seen).toEqual(['inactivo']);
    vi.advanceTimersByTime(60 * MINUTE);
    expect(seen).toEqual(['inactivo']);
  });

  for (const type of ['click', 'touchend', 'wheel', 'keydown']) {
    it(`${type} reinicia el plazo`, () => {
      watch();
      vi.advanceTimersByTime(4 * MINUTE);
      fire(type, { key: 'a' });
      vi.advanceTimersByTime(5 * MINUTE - 1);
      expect(seen).toEqual(['activo']);
      vi.advanceTimersByTime(1);
      expect(seen).toEqual(['activo', 'inactivo']);
    });
  }

  it('no cuentan el movimiento, el foco, volver a la pestaña, las teclas repetidas ni las de cambio de ventana', () => {
    watch();
    for (let i = 0; i < 5; i++) {
      vi.advanceTimersByTime(MINUTE - 1);
      ['mousemove', 'pointermove', 'scroll'].forEach((t) => fire(t));
      window.dispatchEvent(new Event('focus'));
      document.dispatchEvent(new Event('visibilitychange'));
      fire('keydown', { key: 'a', repeat: true });
      ['Control', 'Alt', 'Shift', 'Meta'].forEach((key) => fire('keydown', { key }));
    }
    vi.advanceTimersByTime(5);
    expect(seen).toEqual(['inactivo']);
  });

  it('no cuentan los eventos creados por código', () => {
    watch(false);
    fire('click');
    fire('keydown', { key: 'a' });
    document.body.click();
    expect(seen).toEqual([]);
  });

  it('una interacción que llega después del plazo, tras suspender el equipo, no lo salva', () => {
    watch();
    vi.setSystemTime(Date.now() + 40 * MINUTE);
    fire('click');
    expect(seen).toEqual(['inactivo']);
  });

  it('al volver a la pestaña comprueba el plazo sin esperar al temporizador', () => {
    watch();
    vi.setSystemTime(Date.now() + 6 * MINUTE);
    document.dispatchEvent(new Event('visibilitychange'));
    expect(seen).toEqual(['inactivo']);
  });

  it('el uso en otra pestaña cuenta, y un reloj que se atrasa no amplía el plazo', () => {
    const activity = watch();
    vi.advanceTimersByTime(4 * MINUTE);
    localStorage.setItem(LAST_ACTIVITY_KEY, String(Date.now()));
    vi.advanceTimersByTime(4 * MINUTE);
    expect(seen).toEqual([]);
    vi.setSystemTime(Date.now() - 60 * MINUTE);
    expect(activity.isIdle()).toBe(false);
    vi.advanceTimersByTime(6 * MINUTE);
    expect(seen).toEqual(['inactivo']);
  });

  it('sin nadie que observe no quedan temporizadores ni escuchas', () => {
    watch();
    sub!.unsubscribe();
    expect(vi.getTimerCount()).toBe(0);
    fire('click');
    expect(seen).toEqual([]);
  });
});
