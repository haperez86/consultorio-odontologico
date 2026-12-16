import { HttpClient, HttpParams } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { ProposePriceRequest, ServicePrice, ServiceRequest, ServiceResponse } from './service.models';

@Injectable({ providedIn: 'root' })
export class ServicesApi {
  private readonly http = inject(HttpClient);
  private readonly base = '/api/services';

  /** `active` ausente = todos. */
  list(active?: boolean): Observable<ServiceResponse[]> {
    let params = new HttpParams();
    if (active !== undefined) {
      params = params.set('active', String(active));
    }
    return this.http.get<ServiceResponse[]>(this.base, { params });
  }

  get(id: string): Observable<ServiceResponse> {
    return this.http.get<ServiceResponse>(`${this.base}/${id}`);
  }

  create(body: ServiceRequest): Observable<ServiceResponse> {
    return this.http.post<ServiceResponse>(this.base, body);
  }

  update(id: string, body: ServiceRequest): Observable<ServiceResponse> {
    return this.http.put<ServiceResponse>(`${this.base}/${id}`, body);
  }

  deactivate(id: string): Observable<ServiceResponse> {
    return this.http.post<ServiceResponse>(`${this.base}/${id}/deactivate`, {});
  }

  activate(id: string): Observable<ServiceResponse> {
    return this.http.post<ServiceResponse>(`${this.base}/${id}/activate`, {});
  }

  // Tarifas con historial (módulo financiero, S7).
  prices(id: string): Observable<ServicePrice[]> {
    return this.http.get<ServicePrice[]>(`${this.base}/${id}/prices`);
  }

  proposePrice(id: string, body: ProposePriceRequest): Observable<ServicePrice> {
    return this.http.post<ServicePrice>(`${this.base}/${id}/prices`, body);
  }

  validatePrice(id: string, priceId: string): Observable<ServicePrice> {
    return this.http.post<ServicePrice>(`${this.base}/${id}/prices/${priceId}/validate`, {});
  }

  rejectPrice(id: string, priceId: string, reason: string): Observable<ServicePrice> {
    return this.http.post<ServicePrice>(`${this.base}/${id}/prices/${priceId}/reject`, { reason });
  }
}
