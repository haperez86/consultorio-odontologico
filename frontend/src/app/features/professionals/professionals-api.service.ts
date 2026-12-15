import { HttpClient, HttpParams } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { AccountSummary, ProfessionalLink, ProfessionalRequest, ProfessionalResponse } from './professionals.models';

@Injectable({ providedIn: 'root' })
export class ProfessionalsApi {
  private readonly http = inject(HttpClient);
  private readonly clinic = '/api/clinic';

  list(): Observable<ProfessionalResponse[]> {
    return this.http.get<ProfessionalResponse[]>(`${this.clinic}/professionals`);
  }

  create(body: ProfessionalRequest): Observable<ProfessionalResponse> {
    return this.http.post<ProfessionalResponse>(`${this.clinic}/professionals`, body);
  }

  update(id: string, body: ProfessionalRequest): Observable<ProfessionalResponse> {
    return this.http.put<ProfessionalResponse>(`${this.clinic}/professionals/${id}`, body);
  }

  setActive(id: string, active: boolean): Observable<ProfessionalResponse> {
    return this.http.post<ProfessionalResponse>(`${this.clinic}/professionals/${id}/${active ? 'activate' : 'deactivate'}`, {});
  }

  /** Every link, including closed ones (history). Requires `professional:link`. */
  links(): Observable<ProfessionalLink[]> {
    return this.http.get<ProfessionalLink[]>(`${this.clinic}/professional-links`, { params: new HttpParams().set('current', 'false') });
  }

  link(userId: string, professionalId: string, note: string | null): Observable<ProfessionalLink> {
    return this.http.post<ProfessionalLink>(`${this.clinic}/professional-links`, { userId, professionalId, note });
  }

  unlink(linkId: string, reason: string): Observable<ProfessionalLink> {
    return this.http.post<ProfessionalLink>(`${this.clinic}/professional-links/${linkId}/unlink`, { reason });
  }

  /** Accounts that can be linked. Requires `user:read`. */
  accounts(): Observable<AccountSummary[]> {
    return this.http.get<AccountSummary[]>('/api/admin/users');
  }
}
