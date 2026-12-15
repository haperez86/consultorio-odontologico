import { Routes } from '@angular/router';
import { permissionGuard } from '../../core/auth/auth.guards';

export const PROFESSIONALS_ROUTES: Routes = [
  {
    path: '',
    canActivate: [permissionGuard('clinic:update', 'professional:link')],
    title: 'Profesionales · Salud & Estética Dental',
    loadComponent: () => import('./professionals.page').then((m) => m.ProfessionalsPage),
  },
];
