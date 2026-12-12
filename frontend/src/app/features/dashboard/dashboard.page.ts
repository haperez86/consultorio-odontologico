import { ChangeDetectionStrategy, Component, OnInit, computed, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { SessionService } from '../../core/auth/session.service';
import { IconComponent } from '../../shared/ui/icon.component';
import { StateMessageComponent } from '../../shared/ui/state-message.component';
import { StatusBadgeComponent } from '../../shared/ui/status-badge.component';
import { errorMessage } from '../../shared/util/http-errors';
import { DashboardApi } from '../agenda/agenda-api.service';
import { dayKey, formatDayLong, formatTime, formatTimeRange } from '../agenda/agenda-dates';
import { DashboardAppointment, DashboardResponse, statusLabel, statusTone } from '../agenda/agenda.models';

/**
 * Panel (S9): indicadores de agenda con una acción cada uno. Una columna en móvil, rejilla desde 1024 px.
 * Sin `dashboard:read` solo se muestran los accesos rápidos.
 */
@Component({
  selector: 'app-dashboard-page',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [RouterLink, IconComponent, StateMessageComponent, StatusBadgeComponent],
  templateUrl: './dashboard.page.html',
  styleUrl: './dashboard.page.scss',
})
export class DashboardPage implements OnInit {
  private readonly api = inject(DashboardApi);
  private readonly session = inject(SessionService);

  protected readonly user = this.session.user;
  protected readonly status = signal<'loading' | 'ready' | 'error'>('loading');
  protected readonly loadError = signal('');
  protected readonly data = signal<DashboardResponse | null>(null);

  protected readonly perms = computed(() => {
    this.session.user();
    const has = (p: string) => this.session.hasPermission(p);
    return {
      dashboard: has('dashboard:read'),
      appointmentRead: has('appointment:read'),
      appointmentWrite: has('appointment:write'),
      patientRead: has('patient:read'),
      patientWrite: has('patient:write'),
    };
  });

  protected readonly tz = computed(() => this.data()?.timezone ?? 'America/Bogota');
  protected readonly dateText = computed(() => {
    const d = this.data();
    return d ? formatDayLong(d.date) : '';
  });
  protected readonly byStatus = computed(() =>
    Object.entries(this.data()?.today.byStatus ?? {})
      .filter(([, n]) => n > 0)
      .map(([status, n]) => ({ status, n })),
  );

  protected readonly statusLabel = statusLabel;
  protected readonly statusTone = statusTone;

  ngOnInit(): void {
    if (this.perms().dashboard) {
      this.load();
    } else {
      this.status.set('ready');
    }
  }

  protected load(): void {
    this.status.set('loading');
    this.api.get().subscribe({
      next: (d) => {
        this.data.set(d);
        this.status.set('ready');
      },
      error: (e) => {
        this.loadError.set(errorMessage(e, 'No se pudo cargar el panel.'));
        this.status.set('error');
      },
    });
  }

  protected time(a: DashboardAppointment): string {
    return formatTimeRange(a.startsAt, a.endsAt, this.tz());
  }

  protected startTime(a: DashboardAppointment): string {
    return formatTime(a.startsAt, this.tz());
  }

  protected dayOf(a: DashboardAppointment): string {
    return formatDayLong(dayKey(a.startsAt, this.tz()));
  }
}
