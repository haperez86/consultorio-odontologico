import { HttpClient, HttpParams } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { AppointmentOption,
  Addendum,
  AddendumRequest,
  Allergy,
  AllergyRequest,
  AnamnesisRequest,
  Anamnesis,
  AnamnesisResponse,
  ClinicalSummary,
  ClinicalSummaryResponse,
  EncounterDetail,
  EncounterSummary,
  EncounterUpdateRequest,
  EntryKind,
  Exam,
  ExamRequest,
  Medication,
  MedicationRequest,
  PageResponse,
  PlanDetailRef,
  PlanSummaryRef,
  Procedure,
  ProcedureRequest,
  TimelineItem,
  TimelineType,
} from './clinical-record.models';

/** Typed client of /api/patients/{id}/clinical-record (the backend decides authorization). */
@Injectable({ providedIn: 'root' })
export class ClinicalRecordApi {
  private readonly http = inject(HttpClient);

  private base(patientId: string): string {
    return `/api/patients/${patientId}/clinical-record`;
  }

  summary(patientId: string): Observable<ClinicalSummaryResponse> {
    return this.http.get<ClinicalSummaryResponse>(`${this.base(patientId)}`);
  }

  open(patientId: string): Observable<ClinicalSummaryResponse> {
    return this.http.post<ClinicalSummaryResponse>(`${this.base(patientId)}`, {});
  }

  /** One-time, permanent assignment of the clinical record number. `confirmed` must be true. */
  assignNumber(patientId: string, mode: 'SEQUENCE' | 'PHYSICAL', number: string | null, confirmed: boolean): Observable<ClinicalSummary> {
    return this.http.post<ClinicalSummary>(`${this.base(patientId)}/number`, { mode, number, confirmed });
  }

  anamnesis(patientId: string): Observable<AnamnesisResponse> {
    return this.http.get<AnamnesisResponse>(`${this.base(patientId)}/anamnesis`);
  }

  saveAnamnesis(patientId: string, body: AnamnesisRequest): Observable<Anamnesis> {
    return this.http.post<Anamnesis>(`${this.base(patientId)}/anamnesis`, body);
  }

  /** `activeOnly` true -> only active entries; false -> also the ended ones. */
  entries<T extends Allergy | Medication>(patientId: string, kind: EntryKind, activeOnly: boolean): Observable<T[]> {
    let params = new HttpParams();
    if (activeOnly) {
      params = params.set('active', 'true');
    }
    return this.http.get<T[]>(`${this.base(patientId)}/${kind}`, { params });
  }

  addEntry(patientId: string, kind: EntryKind, body: AllergyRequest | MedicationRequest): Observable<Allergy | Medication> {
    return this.http.post<Allergy | Medication>(`${this.base(patientId)}/${kind}`, body);
  }

  endEntry(patientId: string, kind: EntryKind, id: string, reason: string): Observable<Allergy | Medication> {
    return this.http.post<Allergy | Medication>(`${this.base(patientId)}/${kind}/${id}/end`, { reason });
  }

  encounters(patientId: string, page: number, size: number): Observable<PageResponse<EncounterSummary>> {
    const params = new HttpParams().set('page', page).set('size', size);
    return this.http.get<PageResponse<EncounterSummary>>(`${this.base(patientId)}/encounters`, { params });
  }

  /** Appointments in attention that a new encounter can be linked to. */
  appointmentOptions(patientId: string): Observable<AppointmentOption[]> {
    return this.http.get<AppointmentOption[]>(`${this.base(patientId)}/encounters/appointment-options`);
  }

  openEncounter(patientId: string, reason: string, appointmentId: string | null = null): Observable<EncounterSummary> {
    const body = appointmentId ? { reason, appointmentId } : { reason };
    return this.http.post<EncounterSummary>(`${this.base(patientId)}/encounters`, body);
  }

  encounter(patientId: string, id: string): Observable<EncounterDetail> {
    return this.http.get<EncounterDetail>(`${this.base(patientId)}/encounters/${id}`);
  }

  updateEncounter(patientId: string, id: string, body: EncounterUpdateRequest): Observable<EncounterDetail> {
    return this.http.put<EncounterDetail>(`${this.base(patientId)}/encounters/${id}`, body);
  }

  saveExam(patientId: string, id: string, body: ExamRequest): Observable<Exam> {
    return this.http.put<Exam>(`${this.base(patientId)}/encounters/${id}/exam`, body);
  }

  addProcedure(patientId: string, id: string, body: ProcedureRequest): Observable<Procedure> {
    return this.http.post<Procedure>(`${this.base(patientId)}/encounters/${id}/procedures`, body);
  }

  closeEncounter(patientId: string, id: string, version: number): Observable<EncounterDetail> {
    return this.http.post<EncounterDetail>(`${this.base(patientId)}/encounters/${id}/close`, { version });
  }

  addenda(patientId: string, targetType: string, targetId: string): Observable<Addendum[]> {
    const params = new HttpParams().set('targetType', targetType).set('targetId', targetId);
    return this.http.get<Addendum[]>(`${this.base(patientId)}/addenda`, { params });
  }

  createAddendum(patientId: string, body: AddendumRequest): Observable<Addendum> {
    return this.http.post<Addendum>(`${this.base(patientId)}/addenda`, body);
  }

  timeline(patientId: string, types: TimelineType[], page: number, size: number): Observable<PageResponse<TimelineItem>> {
    let params = new HttpParams().set('page', page).set('size', size);
    if (types.length > 0) {
      params = params.set('types', types.join(','));
    }
    return this.http.get<PageResponse<TimelineItem>>(`${this.base(patientId)}/timeline`, { params });
  }

  /** Plans (summary) and detail: only used to offer plan items when registering a procedure. */
  plans(patientId: string): Observable<PlanSummaryRef[]> {
    return this.http.get<PlanSummaryRef[]>(`${this.base(patientId)}/treatment-plans`);
  }

  plan(patientId: string, id: string): Observable<PlanDetailRef> {
    return this.http.get<PlanDetailRef>(`${this.base(patientId)}/treatment-plans/${id}`);
  }
}
