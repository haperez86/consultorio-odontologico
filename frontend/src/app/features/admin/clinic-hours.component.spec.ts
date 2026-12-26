import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { ClinicHoursComponent } from './clinic-hours.component';

describe('ClinicHoursComponent', () => {
  let http: HttpTestingController;

  function open() {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
    const fixture = TestBed.createComponent(ClinicHoursComponent);
    fixture.detectChanges();
    http.expectOne('/api/clinic/hours').flush({ ranges: [{ weekday: 1, opensAt: '08:00', closesAt: '12:00' }] });
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    const set = (id: string, value: string) => {
      const input = el.querySelector<HTMLInputElement>('#' + id)!;
      input.value = value;
      input.dispatchEvent(new Event('input'));
    };
    const submit = () => {
      el.querySelector<HTMLFormElement>('form')!.dispatchEvent(new Event('submit'));
      fixture.detectChanges();
    };
    return { fixture, el, set, submit };
  }

  afterEach(() => http.verify());

  it('shows the saved hours and sends the whole week', () => {
    const { el, set, submit } = open();
    expect(el.querySelector<HTMLInputElement>('#hours-0-from1')!.value).toBe('08:00');
    set('hours-5-from1', '09:00');
    set('hours-5-to1', '13:00');
    submit();
    const request = http.expectOne((r) => r.method === 'PUT');
    expect(request.request.body).toEqual({
      ranges: [
        { weekday: 1, opensAt: '08:00', closesAt: '12:00' },
        { weekday: 6, opensAt: '09:00', closesAt: '13:00' },
      ],
    });
    request.flush({ ranges: request.request.body.ranges });
  });

  it('sends nothing while a range is half filled', () => {
    const { el, set, submit } = open();
    set('hours-1-from1', '09:00');
    submit();
    expect(el.querySelector('[role="alert"]')?.textContent).toContain('Completa la hora');
  });
});
