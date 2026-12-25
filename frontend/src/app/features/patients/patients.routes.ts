import { Routes } from '@angular/router';
import { permissionGuard } from '../../core/auth/auth.guards';
import { BY_IDENTITY } from '../../core/navigation/identity-reuse.strategy';
import { unsavedChangesGuard } from '../../core/navigation/unsaved-changes.service';

/** Rutas de pacientes. `nuevo` va antes de `:id` para que no se interprete como identificador. */
export const PATIENTS_ROUTES: Routes = [
  {
    path: '',
    canActivate: [permissionGuard('patient:read')],
    title: 'Pacientes · Salud & Estética Dental',
    loadComponent: () => import('./patient-list.page').then((m) => m.PatientListPage),
  },
  {
    path: 'nuevo',
    canActivate: [permissionGuard('patient:write')],
    canDeactivate: [unsavedChangesGuard],
    title: 'Nuevo paciente · Salud & Estética Dental',
    loadComponent: () => import('./patient-form.page').then((m) => m.PatientFormPage),
  },
  {
    path: ':id/editar',
    data: BY_IDENTITY,
    canActivate: [permissionGuard('patient:write')],
    canDeactivate: [unsavedChangesGuard],
    title: 'Editar paciente · Salud & Estética Dental',
    loadComponent: () => import('./patient-form.page').then((m) => m.PatientFormPage),
  },
  {
    path: ':id',
    data: BY_IDENTITY,
    canActivate: [permissionGuard('patient:read')],
    title: 'Ficha del paciente · Salud & Estética Dental',
    loadComponent: () => import('./patient-detail.page').then((m) => m.PatientDetailPage),
  },
];
