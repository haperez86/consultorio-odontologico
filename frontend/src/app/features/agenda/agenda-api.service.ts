import { HttpClient, HttpParams } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import {
  AppointmentDetail,
  AppointmentQuery,
  AppointmentRequest,
  AppointmentResponse,
  DashboardResponse,
  RescheduleRequest,
  TransitionRequest,
} from './agenda.models';

/** Cliente HTTP tipado de /api/appointments (el backend decide la autorización y las reglas). */
@Injectable({ providedIn: 'root' })
export class AgendaApi {
  private readonly http = inject(HttpClient);
  private readonly base = '/api/appointments';

  list(query: AppointmentQuery): Observable<AppointmentResponse[]> {
    let params = new HttpParams().set('from', query.from).set('to', query.to);
    if (query.status) {
      params = params.set('status', query.status);
    }
    if (query.patientId) {
      params = params.set('patientId', query.patientId);
    }
    return this.http.get<AppointmentResponse[]>(this.base, { params });
  }

  get(id: string): Observable<AppointmentDetail> {
    return this.http.get<AppointmentDetail>(`${this.base}/${id}`);
  }

  create(body: AppointmentRequest): Observable<AppointmentResponse> {
    return this.http.post<AppointmentResponse>(this.base, body);
  }

  transition(id: string, body: TransitionRequest): Observable<unknown> {
    return this.http.post(`${this.base}/${id}/transition`, body);
  }

  reschedule(id: string, body: RescheduleRequest): Observable<AppointmentDetail> {
    return this.http.post<AppointmentDetail>(`${this.base}/${id}/reschedule`, body);
  }

  simulateReminder(id: string): Observable<unknown> {
    return this.http.post(`${this.base}/${id}/reminder/simulate`, {});
  }
}

/** Cliente HTTP del panel (GET /api/dashboard). */
@Injectable({ providedIn: 'root' })
export class DashboardApi {
  private readonly http = inject(HttpClient);

  get(): Observable<DashboardResponse> {
    return this.http.get<DashboardResponse>('/api/dashboard');
  }
}
