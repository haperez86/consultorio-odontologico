import { HttpClient, HttpParams } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import {
  Dentition,
  FindingRequest,
  OdontogramResponse,
  ToothCondition,
  ToothFindingEntry,
} from './odontogram.models';

@Injectable({ providedIn: 'root' })
export class OdontogramApi {
  private readonly http = inject(HttpClient);

  private base(patientId: string): string {
    return `/api/patients/${patientId}/clinical-record/odontogram`;
  }

  conditions(): Observable<ToothCondition[]> {
    return this.http.get<ToothCondition[]>('/api/clinical/tooth-conditions');
  }

  odontogram(patientId: string, dentition: Dentition): Observable<OdontogramResponse> {
    return this.http.get<OdontogramResponse>(this.base(patientId), {
      params: new HttpParams().set('dentition', dentition),
    });
  }

  history(patientId: string, toothCode: number): Observable<ToothFindingEntry[]> {
    return this.http.get<ToothFindingEntry[]>(`${this.base(patientId)}/teeth/${toothCode}/history`);
  }

  createFinding(patientId: string, body: FindingRequest): Observable<ToothFindingEntry> {
    return this.http.post<ToothFindingEntry>(`${this.base(patientId)}/findings`, body);
  }
}
