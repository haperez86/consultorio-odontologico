import { Routes } from '@angular/router';
import { permissionGuard } from '../../core/auth/auth.guards';

/** Mounted under `pacientes/:id/historia` in app.routes.ts. The UI guard is convenience: the backend authorizes. */
export const CLINICAL_ROUTES: Routes = [
  {
    path: '',
    canActivate: [permissionGuard('clinical:read')],
    title: 'Historia clínica · Salud & Estética Dental',
    loadComponent: () => import('./core/clinical-record.page').then((m) => m.ClinicalRecordPage),
  },
];
