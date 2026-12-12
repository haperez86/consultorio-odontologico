import { HttpClient, HttpParams } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import {
  DiagnosisCreateRequest,
  DiagnosisEntry,
  DiagnosisFilter,
  DiagnosisReviseRequest,
} from './diagnoses.models';

@Injectable({ providedIn: 'root' })
export class DiagnosesApi {
  private readonly http = inject(HttpClient);

  private base(patientId: string): string {
    return `/api/patients/${patientId}/clinical-record/diagnoses`;
  }

  list(patientId: string, status: DiagnosisFilter): Observable<DiagnosisEntry[]> {
    return this.http.get<DiagnosisEntry[]>(this.base(patientId), { params: new HttpParams().set('status', status) });
  }

  history(patientId: string, id: string): Observable<DiagnosisEntry[]> {
    return this.http.get<DiagnosisEntry[]>(`${this.base(patientId)}/${id}/history`);
  }

  create(patientId: string, body: DiagnosisCreateRequest): Observable<DiagnosisEntry> {
    return this.http.post<DiagnosisEntry>(this.base(patientId), body);
  }

  revise(patientId: string, id: string, body: DiagnosisReviseRequest): Observable<DiagnosisEntry> {
    return this.http.post<DiagnosisEntry>(`${this.base(patientId)}/${id}/revise`, body);
  }
}
