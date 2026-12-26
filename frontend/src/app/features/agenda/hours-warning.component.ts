import { HttpClient } from '@angular/common/http';
import { ChangeDetectionStrategy, Component, OnInit, computed, inject, input, signal } from '@angular/core';
import { SessionService } from '../../core/auth/session.service';
import { OpeningHours, OpeningRange, isOutsideHours } from './opening-hours';

/** Advisory only (RF-012): the appointment can still be saved, for instance an emergency. */
@Component({
  selector: 'sn-hours-warning',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `@if (outside()) {
    <p class="sn-hint" role="status">Esta cita queda fuera del horario de atención del consultorio. Puedes guardarla si así está acordado.</p>
  }`,
})
export class HoursWarningComponent implements OnInit {
  private readonly http = inject(HttpClient);
  private readonly session = inject(SessionService);

  readonly date = input('');
  readonly time = input('');
  readonly duration = input<number | null>(null);

  private readonly ranges = signal<OpeningRange[]>([]);
  protected readonly outside = computed(() => isOutsideHours(this.ranges(), this.date(), this.time(), this.duration()));

  ngOnInit(): void {
    if (!this.session.hasPermission('clinic:read')) return;
    this.http.get<OpeningHours>('/api/clinic/hours').subscribe({
      next: (hours) => this.ranges.set(hours.ranges),
      error: () => {
        // Without the hours there is simply no warning.
      },
    });
  }
}
