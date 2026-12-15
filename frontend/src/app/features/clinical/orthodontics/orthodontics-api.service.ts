import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { FieldKey, FieldState, FieldWriteRequest, OrthodonticsView, Version } from './orthodontics.models';

/** Orthodontic clinical data of a patient's record. No bulk-confirm endpoint exists: confirmation is one field at a time. */
@Injectable({ providedIn: 'root' })
export class OrthodonticsApi {
  private readonly http = inject(HttpClient);

  private base(patientId: string): string {
    return `/api/patients/${patientId}/clinical-record/orthodontics`;
  }

  get(patientId: string): Observable<OrthodonticsView> {
    return this.http.get<OrthodonticsView>(this.base(patientId));
  }

  save(patientId: string, key: FieldKey, body: FieldWriteRequest): Observable<FieldState> {
    return this.http.put<FieldState>(`${this.base(patientId)}/${key}`, body);
  }

  confirm(patientId: string, key: FieldKey, versionNo: number): Observable<FieldState> {
    return this.http.post<FieldState>(`${this.base(patientId)}/${key}/confirm`, { versionNo });
  }

  history(patientId: string, key: FieldKey): Observable<Version[]> {
    return this.http.get<Version[]>(`${this.base(patientId)}/${key}/history`);
  }
}
