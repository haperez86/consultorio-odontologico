import { Routes } from '@angular/router';
import { permissionGuard } from '../../core/auth/auth.guards';
import { unsavedChangesGuard } from '../../core/navigation/unsaved-changes.service';

/** Mounted under `pacientes/:id/historia` in app.routes.ts. The UI guard is convenience: the backend authorizes. */
export const CLINICAL_ROUTES: Routes = [
  {
    path: '',
    canActivate: [permissionGuard('clinical:read')],
    canDeactivate: [unsavedChangesGuard],
    // La sección y la atención van en la dirección: Atrás entre ellas también pregunta por los cambios sin guardar.
    runGuardsAndResolvers: 'paramsOrQueryParamsChange',
    title: 'Historia clínica · Salud & Estética Dental',
    loadComponent: () => import('./core/clinical-record.page').then((m) => m.ClinicalRecordPage),
  },
];
