import { HttpClient, HttpParams } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import {
  PlanCreateRequest,
  PlanDetail,
  PlanItemBody,
  PlanItemUpdateRequest,
  PlanStatus,
  PlanSummary,
  PlanUpdateRequest,
} from './plans.models';

@Injectable({ providedIn: 'root' })
export class PlansApi {
  private readonly http = inject(HttpClient);

  private base(patientId: string): string {
    return `/api/patients/${patientId}/clinical-record/treatment-plans`;
  }

  list(patientId: string, status?: PlanStatus): Observable<PlanSummary[]> {
    let params = new HttpParams();
    if (status) {
      params = params.set('status', status);
    }
    return this.http.get<PlanSummary[]>(this.base(patientId), { params });
  }

  get(patientId: string, planId: string): Observable<PlanDetail> {
    return this.http.get<PlanDetail>(`${this.base(patientId)}/${planId}`);
  }

  create(patientId: string, body: PlanCreateRequest): Observable<unknown> {
    return this.http.post<unknown>(this.base(patientId), body);
  }

  update(patientId: string, planId: string, body: PlanUpdateRequest): Observable<unknown> {
    return this.http.put<unknown>(`${this.base(patientId)}/${planId}`, body);
  }

  cancel(patientId: string, planId: string, reason?: string): Observable<unknown> {
    return this.http.post<unknown>(`${this.base(patientId)}/${planId}/status`, {
      to: 'CANCELADO',
      ...(reason ? { reason } : {}),
    });
  }

  addItem(patientId: string, planId: string, body: PlanItemBody): Observable<unknown> {
    return this.http.post<unknown>(`${this.base(patientId)}/${planId}/items`, body);
  }

  updateItem(patientId: string, planId: string, itemId: string, body: PlanItemUpdateRequest): Observable<unknown> {
    return this.http.put<unknown>(`${this.base(patientId)}/${planId}/items/${itemId}`, body);
  }

  decide(patientId: string, planId: string, accepted: boolean, reason?: string): Observable<unknown> {
    return this.http.post<unknown>(`${this.base(patientId)}/${planId}/decision`, { accepted, ...(reason ? { reason } : {}) });
  }

  cancelItem(patientId: string, planId: string, itemId: string, reason?: string): Observable<unknown> {
    return this.http.post<unknown>(`${this.base(patientId)}/${planId}/items/${itemId}/cancel`, reason ? { reason } : {});
  }
}
