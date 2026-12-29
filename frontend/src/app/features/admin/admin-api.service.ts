import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { AdminUser, ClinicSettings, CreatedUser, RoleDefinition, TemporaryPassword } from './admin.models';

/** Administration API. The backend authorizes every call (`user:read`, `user:manage`, `role:read`). */
@Injectable({ providedIn: 'root' })
export class AdminApi {
  private readonly http = inject(HttpClient);
  private readonly base = '/api/admin';

  users(): Observable<AdminUser[]> {
    return this.http.get<AdminUser[]>(`${this.base}/users`);
  }

  createUser(body: { username: string; email: string; displayName: string; roles: string[] }): Observable<CreatedUser> {
    return this.http.post<CreatedUser>(`${this.base}/users`, body);
  }

  replaceRoles(id: string, roles: string[]): Observable<AdminUser> {
    return this.http.put<AdminUser>(`${this.base}/users/${id}/roles`, { roles });
  }

  setActive(id: string, active: boolean): Observable<AdminUser> {
    return this.http.post<AdminUser>(`${this.base}/users/${id}/${active ? 'activate' : 'deactivate'}`, {});
  }

  changeUsername(id: string, username: string): Observable<AdminUser> {
    return this.http.put<AdminUser>(`/api/admin/users/${id}/username`, { username });
  }

  resetPassword(id: string): Observable<TemporaryPassword> {
    return this.http.post<TemporaryPassword>(`${this.base}/users/${id}/reset-password`, {});
  }

  clinic(): Observable<ClinicSettings> {
    return this.http.get<ClinicSettings>('/api/clinic');
  }

  updateClinic(body: ClinicSettings): Observable<ClinicSettings> {
    return this.http.put<ClinicSettings>('/api/clinic', body);
  }

  roles(): Observable<RoleDefinition[]> {
    return this.http.get<RoleDefinition[]>(`${this.base}/roles`);
  }
}
