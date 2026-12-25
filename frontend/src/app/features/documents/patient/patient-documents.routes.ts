import { Routes } from '@angular/router';
import { permissionGuard } from '../../../core/auth/auth.guards';
import { unsavedChangesGuard } from '../../../core/navigation/unsaved-changes.service';

/** Montadas en `pacientes/:id/documentos`. La guarda de UI es comodidad: el backend autoriza. */
export const PATIENT_DOCUMENT_ROUTES: Routes = [
  {
    path: '',
    canActivate: [permissionGuard('document:read', 'document:issue', 'document:sign')],
    title: 'Documentos del paciente · Salud & Estética Dental',
    loadComponent: () => import('./patient-documents.page').then((m) => m.PatientDocumentsPage),
  },
  {
    path: 'nuevo',
    canActivate: [permissionGuard('document:issue')],
    title: 'Nuevo documento · Salud & Estética Dental',
    loadComponent: () => import('./new-document.page').then((m) => m.NewDocumentPage),
  },
  {
    path: ':docId',
    canActivate: [permissionGuard('document:read', 'document:issue', 'document:sign')],
    canDeactivate: [unsavedChangesGuard],
    title: 'Documento · Salud & Estética Dental',
    loadComponent: () => import('./document-detail.page').then((m) => m.DocumentDetailPage),
  },
];
