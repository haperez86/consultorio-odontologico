import { HttpClient, HttpParams } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import {
  ApprovalView,
  ClinicalValuesView,
  TrailEntry,
  ProfessionalStatus,
  CreateDocumentRequest,
  DocumentSet,
  DocumentSummary,
  FidelityVerification,
  FieldInput,
  LinkIssued,
  PatientDocument,
  PublicLinkInfo,
  RuleInput,
  RuleView,
  SessionInput,
  SignRequest,
  SignResult,
  SignerInput,
  TemplateCatalogEntry,
  TemplateDetail,
  ImportReviewView,
  VersionDetail,
  Verification,
} from './document.models';

/** Cliente HTTP tipado del módulo documental (el backend decide la autorización). */
@Injectable({ providedIn: 'root' })
export class DocumentsApi {
  private readonly http = inject(HttpClient);
  private readonly templates = '/api/document-templates';
  private readonly rules = '/api/document-rules';
  private readonly docs = '/api/patient-documents';
  private readonly publicSigning = '/api/public/signing';

  // ---- plantillas ---------------------------------------------------------------------------------------------------

  catalog(): Observable<TemplateCatalogEntry[]> {
    return this.http.get<TemplateCatalogEntry[]>(this.templates);
  }

  template(id: string): Observable<TemplateDetail> {
    return this.http.get<TemplateDetail>(`${this.templates}/${id}`);
  }

  version(templateId: string, versionId: string): Observable<VersionDetail> {
    return this.http.get<VersionDetail>(`${this.templates}/${templateId}/versions/${versionId}`);
  }

  importReview(templateId: string, versionId: string): Observable<ImportReviewView> {
    return this.http.get<ImportReviewView>(`${this.templates}/${templateId}/versions/${versionId}/import-review`);
  }

  uploadTemplate(code: string, name: string, docClass: string, file: File): Observable<VersionDetail> {
    const form = new FormData();
    form.set('code', code);
    form.set('name', name);
    form.set('docClass', docClass);
    form.set('file', file);
    return this.http.post<VersionDetail>(this.templates, form);
  }

  uploadVersion(templateId: string, file: File): Observable<VersionDetail> {
    const form = new FormData();
    form.set('file', file);
    return this.http.post<VersionDetail>(`${this.templates}/${templateId}/versions`, form);
  }

  saveFields(templateId: string, versionId: string, fields: FieldInput[]): Observable<VersionDetail> {
    return this.http.put<VersionDetail>(`${this.templates}/${templateId}/versions/${versionId}/fields`, { fields });
  }

  saveSigners(templateId: string, versionId: string, signers: SignerInput[]): Observable<VersionDetail> {
    return this.http.put<VersionDetail>(`${this.templates}/${templateId}/versions/${versionId}/signers`, { signers });
  }

  versionAction(
    templateId: string,
    versionId: string,
    action: 'submit' | 'return' | 'approve' | 'deactivate' | 'reactivate',
    body: Record<string, unknown> = {},
  ): Observable<VersionDetail> {
    return this.http.post<VersionDetail>(`${this.templates}/${templateId}/versions/${versionId}/${action}`, body);
  }

  setTemplateActive(templateId: string, active: boolean): Observable<TemplateDetail> {
    return this.http.post<TemplateDetail>(`${this.templates}/${templateId}/${active ? 'activate' : 'deactivate'}`, {});
  }

  /** URL del DOCX original (descarga autenticada por cookie de sesión). */
  originalUrl(templateId: string, versionId: string): string {
    return `${this.templates}/${templateId}/versions/${versionId}/original`;
  }

  /** Attaches the reviewed field map; the backend generates and stores the base PDF with the version. */
  attachFieldMap(templateId: string, versionId: string, fieldMap: unknown): Observable<VersionDetail> {
    return this.http.put<VersionDetail>(`${this.templates}/${templateId}/versions/${versionId}/fieldmap`, fieldMap);
  }

  verifyFidelity(templateId: string, versionId: string): Observable<FidelityVerification> {
    return this.http.get<FidelityVerification>(`${this.templates}/${templateId}/versions/${versionId}/fidelity/verify`);
  }

  /** Download URLs (session cookie), same pattern as the original DOCX. */
  fieldMapUrl(templateId: string, versionId: string): string {
    return `${this.templates}/${templateId}/versions/${versionId}/fieldmap`;
  }

  basePdfUrl(templateId: string, versionId: string): string {
    return `${this.templates}/${templateId}/versions/${versionId}/base-pdf`;
  }

  // ---- reglas por servicio -------------------------------------------------------------------------------------------

  listRules(): Observable<RuleView[]> {
    return this.http.get<RuleView[]>(this.rules);
  }

  createRule(rule: RuleInput): Observable<RuleView> {
    return this.http.post<RuleView>(this.rules, rule);
  }

  updateRule(id: string, level: string): Observable<RuleView> {
    return this.http.put<RuleView>(`${this.rules}/${id}`, { level });
  }

  setRuleActive(id: string, active: boolean): Observable<RuleView> {
    return this.http.post<RuleView>(`${this.rules}/${id}/${active ? 'activate' : 'deactivate'}`, {});
  }

  resolveSet(patientId: string, serviceIds: string[]): Observable<DocumentSet> {
    let params = new HttpParams().set('patientId', patientId);
    for (const id of serviceIds) {
      params = params.append('serviceIds', id);
    }
    return this.http.get<DocumentSet>(`${this.rules}/resolve`, { params });
  }

  // ---- documentos del paciente ---------------------------------------------------------------------------------------

  /** Documentos del paciente; con `treatmentItemId` solo los asociados a ese procedimiento (el mismo documento oficial). */
  listForPatient(patientId: string, treatmentItemId?: string): Observable<DocumentSummary[]> {
    let params = new HttpParams().set('patientId', patientId);
    if (treatmentItemId) {
      params = params.set('treatmentItemId', treatmentItemId);
    }
    return this.http.get<DocumentSummary[]>(this.docs, { params });
  }

  get(id: string): Observable<PatientDocument> {
    return this.http.get<PatientDocument>(`${this.docs}/${id}`);
  }

  /** Whether the caller's official professional profile is verified (needed to issue documents a dentist signs). */
  professionalStatus(): Observable<ProfessionalStatus> {
    return this.http.get<ProfessionalStatus>(`${this.docs}/professional-status`);
  }

  create(request: CreateDocumentRequest): Observable<PatientDocument> {
    return this.http.post<PatientDocument>(this.docs, request);
  }

  saveSelections(id: string, selections: Record<string, { codes: string[]; other: string | null }>): Observable<PatientDocument> {
    return this.http.put<PatientDocument>(`${this.docs}/${id}/selections`, { selections });
  }

  saveFieldValues(id: string, values: Record<string, unknown>): Observable<PatientDocument> {
    return this.http.put<PatientDocument>(`${this.docs}/${id}/fields`, { values });
  }

  preview(id: string): Observable<Blob> {
    return this.http.get(`${this.docs}/${id}/preview`, { responseType: 'blob' });
  }

  /** `inline` shows the PDF on screen (audited as a view); `attachment` (default) is a download and is recorded as one. */
  pdf(id: string, file: 'final' | 'issued' | 'filled', disposition: 'inline' | 'attachment' = 'attachment'): Observable<Blob> {
    return this.http.get(`${this.docs}/${id}/pdf`, { params: { file, disposition }, responseType: 'blob' });
  }

  approval(id: string): Observable<ApprovalView> {
    return this.http.get<ApprovalView>(`${this.docs}/${id}/approval`);
  }

  approvalHistory(id: string): Observable<TrailEntry[]> {
    return this.http.get<TrailEntry[]>(`${this.docs}/${id}/approval/history`);
  }

  approve(id: string, checklist: Record<string, boolean>): Observable<ApprovalView> {
    return this.http.post<ApprovalView>(`${this.docs}/${id}/approval/approve`, { checklist });
  }

  returnForCorrection(id: string, reason: string): Observable<ApprovalView> {
    return this.http.post<ApprovalView>(`${this.docs}/${id}/approval/return`, { reason });
  }

  /** Orthodontic clinical data that the document incorporates (V20); `applies: false` when the template does not use it. */
  clinicalValues(id: string): Observable<ClinicalValuesView> {
    return this.http.get<ClinicalValuesView>(`${this.docs}/${id}/clinical-values`);
  }

  issue(id: string): Observable<PatientDocument> {
    return this.http.post<PatientDocument>(`${this.docs}/${id}/issue`, {});
  }

  expire(id: string): Observable<PatientDocument> {
    return this.http.post<PatientDocument>(`${this.docs}/${id}/expire`, {});
  }

  annul(id: string, reason: string): Observable<PatientDocument> {
    return this.http.post<PatientDocument>(`${this.docs}/${id}/annul`, { reason });
  }

  complete(id: string): Observable<PatientDocument> {
    return this.http.post<PatientDocument>(`${this.docs}/${id}/complete`, {});
  }

  verify(id: string): Observable<Verification> {
    return this.http.post<Verification>(`${this.docs}/${id}/verify`, {});
  }

  signInPerson(id: string, participantId: string, request: SignRequest): Observable<SignResult> {
    return this.http.post<SignResult>(`${this.docs}/${id}/participants/${participantId}/sign`, request);
  }

  rejectInPerson(id: string, participantId: string, reason: string | null): Observable<SignResult> {
    return this.http.post<SignResult>(`${this.docs}/${id}/participants/${participantId}/reject`, { reason });
  }

  createLink(id: string, participantId: string): Observable<LinkIssued> {
    return this.http.post<LinkIssued>(`${this.docs}/${id}/participants/${participantId}/signing-link`, {});
  }

  revokeLink(id: string, participantId: string): Observable<void> {
    return this.http.delete<void>(`${this.docs}/${id}/participants/${participantId}/signing-link`);
  }

  revokeDecision(id: string, key: string, reason: string): Observable<PatientDocument> {
    return this.http.post<PatientDocument>(`${this.docs}/${id}/decisions/${encodeURIComponent(key)}/revoke`, { reason });
  }

  addSessionControl(id: string, input: SessionInput): Observable<PatientDocument> {
    return this.http.post<PatientDocument>(`${this.docs}/${id}/session-controls`, input);
  }

  // ---- firma remota (sin sesión: token y código en el cuerpo, nunca en la URL) -----------------------------------------

  publicOpen(token: string): Observable<PublicLinkInfo> {
    return this.http.post<PublicLinkInfo>(`${this.publicSigning}/open`, { token });
  }

  publicDocument(token: string, otp: string): Observable<Blob> {
    return this.http.post(`${this.publicSigning}/document`, { token, otp }, { responseType: 'blob' });
  }

  publicSign(token: string, otp: string, signature: SignRequest): Observable<SignResult> {
    return this.http.post<SignResult>(`${this.publicSigning}/sign`, { token, otp, signature });
  }

  publicReject(token: string, otp: string, reason: string | null): Observable<SignResult> {
    return this.http.post<SignResult>(`${this.publicSigning}/reject`, { token, otp, reason });
  }
}
