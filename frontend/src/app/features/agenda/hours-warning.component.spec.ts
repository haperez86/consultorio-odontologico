import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { HoursWarningComponent } from './hours-warning.component';
import { isOutsideHours } from './opening-hours';
import { signInWith } from '../../core/auth/testing';

// 2026-12-14 is a Monday.
const RANGES = [
  { weekday: 1, opensAt: '08:00', closesAt: '12:00' },
  { weekday: 1, opensAt: '14:00', closesAt: '18:00' },
];

describe('isOutsideHours', () => {
  it('accepts an appointment that fits one range of its day, including its edges', () => {
    expect(isOutsideHours(RANGES, '2026-12-14', '08:00', 30)).toBe(false);
    expect(isOutsideHours(RANGES, '2026-12-14', '17:30', 30)).toBe(false);
  });

  it('flags the lunch break, an appointment that ends late and a closed day', () => {
    expect(isOutsideHours(RANGES, '2026-12-14', '12:00', 30)).toBe(true);
    expect(isOutsideHours(RANGES, '2026-12-14', '11:45', 30)).toBe(true);
    expect(isOutsideHours(RANGES, '2026-12-15', '09:00', 30)).toBe(true);
  });

  it('says nothing without configured hours or without a date and time', () => {
    expect(isOutsideHours([], '2026-12-15', '23:00', 30)).toBe(false);
    expect(isOutsideHours(RANGES, '2026-12-15', '', 30)).toBe(false);
  });
});

describe('HoursWarningComponent', () => {
  function open(permissions: string[]) {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    const http = TestBed.inject(HttpTestingController);
    signInWith(permissions);
    const fixture = TestBed.createComponent(HoursWarningComponent);
    fixture.componentRef.setInput('date', '2026-12-14');
    fixture.componentRef.setInput('time', '20:00');
    fixture.detectChanges();
    return { http, fixture, el: fixture.nativeElement as HTMLElement };
  }

  it('warns about a time outside the configured hours', () => {
    const { http, fixture, el } = open(['clinic:read']);
    http.expectOne('/api/clinic/hours').flush({ ranges: RANGES });
    fixture.detectChanges();
    expect(el.textContent).toContain('fuera del horario de atención');
    http.verify();
  });

  it('does not ask for the hours without permission to read the clinic', () => {
    const { http, el } = open([]);
    http.expectNone('/api/clinic/hours');
    expect(el.textContent).toBe('');
  });
});
