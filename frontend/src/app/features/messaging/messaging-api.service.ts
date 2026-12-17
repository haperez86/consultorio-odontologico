import { HttpClient, HttpParams } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import {
  Connection,
  ConnectionUpdate,
  MessageHistoryEntry,
  MessageStatus,
  MessageTemplate,
  MessagingSettings,
  OutboundMessage,
  ProcessResult,
  SettingsUpdate,
} from './messaging.models';

/** Messaging API. The backend authorizes every call (`messaging:read`, `messaging:config`, `messaging:send`). */
@Injectable({ providedIn: 'root' })
export class MessagingApi {
  private readonly http = inject(HttpClient);
  private readonly base = '/api/messaging';

  connection(): Observable<Connection> {
    return this.http.get<Connection>(`${this.base}/connection`);
  }

  updateConnection(body: ConnectionUpdate): Observable<Connection> {
    return this.http.put<Connection>(`${this.base}/connection`, body);
  }

  /** Read-only check against Meta. It never sends a message nor enables sending. */
  validateConnection(): Observable<Connection> {
    return this.http.post<Connection>(`${this.base}/connection/validate`, {});
  }

  syncTemplates(): Observable<{ updated: number }> {
    return this.http.post<{ updated: number }>(`${this.base}/templates/sync`, {});
  }

  settings(): Observable<MessagingSettings> {
    return this.http.get<MessagingSettings>(`${this.base}/settings`);
  }

  updateSettings(body: SettingsUpdate): Observable<MessagingSettings> {
    return this.http.put<MessagingSettings>(`${this.base}/settings`, body);
  }

  templates(): Observable<MessageTemplate[]> {
    return this.http.get<MessageTemplate[]>(`${this.base}/templates`);
  }

  messages(status: MessageStatus | null): Observable<OutboundMessage[]> {
    let params = new HttpParams().set('limit', '50');
    if (status) {
      params = params.set('status', status);
    }
    return this.http.get<OutboundMessage[]>(`${this.base}/messages`, { params });
  }

  history(id: string): Observable<MessageHistoryEntry[]> {
    return this.http.get<MessageHistoryEntry[]>(`${this.base}/messages/${id}/history`);
  }

  process(): Observable<ProcessResult> {
    return this.http.post<ProcessResult>(`${this.base}/messages/process`, {});
  }

  /** `confirmUncertain` is required when the send outcome is unknown (the message may already have gone out). */
  retry(id: string, confirmUncertain = false): Observable<OutboundMessage> {
    const url = `${this.base}/messages/${id}/retry`;
    return this.http.post<OutboundMessage>(confirmUncertain ? `${url}?confirmUncertain=true` : url, {});
  }

  cancel(id: string): Observable<OutboundMessage> {
    return this.http.post<OutboundMessage>(`${this.base}/messages/${id}/cancel`, {});
  }
}
