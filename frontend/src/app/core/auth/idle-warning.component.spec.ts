import { TestBed } from '@angular/core/testing';
import { IdleWarningComponent } from './idle-warning.component';
import { signInWith } from './testing';
import { provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { IDLE_MS, UserActivity } from './user-activity.service';

describe('IdleWarningComponent', () => {
  beforeEach(() => {
    localStorage.clear();
    vi.useFakeTimers({ toFake: ['Date', 'setInterval', 'clearInterval'] });
    vi.setSystemTime(new Date('2026-12-26T12:00:00Z'));
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
  });
  afterEach(() => vi.useRealTimers());

  function open(signedIn = true) {
    if (signedIn) signInWith(['patient:read']);
    TestBed.inject(UserActivity).mark();
    const fixture = TestBed.createComponent(IdleWarningComponent);
    const text = (ms: number) => {
      vi.advanceTimersByTime(ms);
      fixture.detectChanges();
      return (fixture.nativeElement as HTMLElement).textContent!.trim();
    };
    fixture.detectChanges();
    return text;
  }

  it('avisa solo en los últimos 30 segundos antes del bloqueo', () => {
    const text = open();
    expect(text(IDLE_MS - 31_000)).toBe('');
    expect(text(1_000)).toContain('Tu sesión se bloqueará');
    expect(text(30_000)).toBe('');
  });

  it('se retira cuando hay actividad', () => {
    const text = open();
    expect(text(IDLE_MS - 20_000)).not.toBe('');
    TestBed.inject(UserActivity).mark();
    expect(text(1_000)).toBe('');
  });

  it('sin sesión no avisa', () => {
    const text = open(false);
    expect(text(IDLE_MS - 10_000)).toBe('');
  });
});
