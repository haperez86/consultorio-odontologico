import { HttpClient, HttpParams } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import {
  CommunicationPreference,
  CommunicationPreferenceRequest,
  CommunicationPreferencesResponse,
  DocumentType,
  DuplicateQuery,
  DuplicatesResponse,
  PageResponse,
  PatientQuery,
  PatientRequest,
  PatientResponse,
  PatientSummary,
  PrivacyConsent,
  PrivacyConsentRequest,
  PrivacyConsentsResponse,
  RepresentativeRequest,
  RepresentativeResponse,
} from './patient.models';

/** Cliente HTTP tipado de /api/patients (el backend decide la autorización). */
@Injectable({ providedIn: 'root' })
export class PatientsApi {
  private readonly http = inject(HttpClient);
  private readonly base = '/api/patients';

  documentTypes(): Observable<DocumentType[]> {
    return this.http.get<DocumentType[]>(`${this.base}/document-types`);
  }

  list(query: PatientQuery): Observable<PageResponse<PatientSummary>> {
    let params = new HttpParams();
    if (query.q?.trim()) {
      params = params.set('q', query.q.trim());
    }
    if (query.status) {
      params = params.set('status', query.status);
    }
    params = params.set('page', String(query.page ?? 0)).set('size', String(query.size ?? 20));
    return this.http.get<PageResponse<PatientSummary>>(this.base, { params });
  }

  duplicates(query: DuplicateQuery): Observable<DuplicatesResponse> {
    const params = new HttpParams({ fromObject: { ...query } });
    return this.http.get<DuplicatesResponse>(`${this.base}/duplicates`, { params });
  }

  get(id: string): Observable<PatientResponse> {
    return this.http.get<PatientResponse>(`${this.base}/${id}`);
  }

  create(body: PatientRequest): Observable<PatientResponse> {
    return this.http.post<PatientResponse>(this.base, body);
  }

  update(id: string, body: PatientRequest): Observable<PatientResponse> {
    return this.http.put<PatientResponse>(`${this.base}/${id}`, body);
  }

  deactivate(id: string, reason: string): Observable<PatientResponse> {
    return this.http.post<PatientResponse>(`${this.base}/${id}/deactivate`, { reason });
  }

  reactivate(id: string): Observable<PatientResponse> {
    return this.http.post<PatientResponse>(`${this.base}/${id}/reactivate`, {});
  }

  representatives(id: string): Observable<RepresentativeResponse[]> {
    return this.http.get<RepresentativeResponse[]>(`${this.base}/${id}/representatives`);
  }

  createRepresentative(id: string, body: RepresentativeRequest): Observable<RepresentativeResponse> {
    return this.http.post<RepresentativeResponse>(`${this.base}/${id}/representatives`, body);
  }

  updateRepresentative(id: string, rid: string, body: RepresentativeRequest): Observable<RepresentativeResponse> {
    return this.http.put<RepresentativeResponse>(`${this.base}/${id}/representatives/${rid}`, body);
  }

  setRepresentativeActive(id: string, rid: string, active: boolean): Observable<RepresentativeResponse> {
    return this.http.post<RepresentativeResponse>(
      `${this.base}/${id}/representatives/${rid}/${active ? 'activate' : 'deactivate'}`,
      {},
    );
  }

  privacyConsents(id: string): Observable<PrivacyConsentsResponse> {
    return this.http.get<PrivacyConsentsResponse>(`${this.base}/${id}/privacy-consents`);
  }

  recordPrivacyConsent(id: string, body: PrivacyConsentRequest): Observable<PrivacyConsent> {
    return this.http.post<PrivacyConsent>(`${this.base}/${id}/privacy-consents`, body);
  }

  communicationPreferences(id: string): Observable<CommunicationPreferencesResponse> {
    return this.http.get<CommunicationPreferencesResponse>(`${this.base}/${id}/communication-preferences`);
  }

  recordCommunicationPreference(id: string, body: CommunicationPreferenceRequest): Observable<CommunicationPreference> {
    return this.http.post<CommunicationPreference>(`${this.base}/${id}/communication-preferences`, body);
  }
}
