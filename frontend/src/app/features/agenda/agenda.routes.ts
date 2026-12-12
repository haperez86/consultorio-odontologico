import { Routes } from '@angular/router';
import { permissionGuard } from '../../core/auth/auth.guards';

const BRAND = 'Salud & Estética Dental';

/** Rutas de agenda bajo `/agenda` (vistas, nueva cita). El detalle `/citas/:id` está en APPOINTMENT_ROUTES. */
export const AGENDA_ROUTES: Routes = [
  {
    path: '',
    canActivate: [permissionGuard('appointment:read')],
    title: `Agenda · ${BRAND}`,
    loadComponent: () => import('./agenda.page').then((m) => m.AgendaPage),
  },
  {
    path: 'nueva',
    canActivate: [permissionGuard('appointment:write')],
    title: `Nueva cita · ${BRAND}`,
    loadComponent: () => import('./appointment-form.page').then((m) => m.AppointmentFormPage),
  },
];

/** Rutas de detalle de cita bajo `/citas`. */
export const APPOINTMENT_ROUTES: Routes = [
  {
    path: ':id',
    canActivate: [permissionGuard('appointment:read')],
    title: `Cita · ${BRAND}`,
    loadComponent: () => import('./appointment-detail.page').then((m) => m.AppointmentDetailPage),
  },
];
