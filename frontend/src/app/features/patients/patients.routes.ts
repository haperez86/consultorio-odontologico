import { Routes } from '@angular/router';
import { permissionGuard } from '../../core/auth/auth.guards';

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
    title: 'Nuevo paciente · Salud & Estética Dental',
    loadComponent: () => import('./patient-form.page').then((m) => m.PatientFormPage),
  },
  {
    path: ':id/editar',
    canActivate: [permissionGuard('patient:write')],
    title: 'Editar paciente · Salud & Estética Dental',
    loadComponent: () => import('./patient-form.page').then((m) => m.PatientFormPage),
  },
  {
    path: ':id',
    canActivate: [permissionGuard('patient:read')],
    title: 'Ficha del paciente · Salud & Estética Dental',
    loadComponent: () => import('./patient-detail.page').then((m) => m.PatientDetailPage),
  },
];
