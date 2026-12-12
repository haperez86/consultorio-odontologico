import { Routes } from '@angular/router';
import { permissionGuard } from '../../core/auth/auth.guards';

export const SERVICES_ROUTES: Routes = [
  {
    path: '',
    canActivate: [permissionGuard('service:read')],
    title: 'Servicios · Salud & Estética Dental',
    loadComponent: () => import('./services.page').then((m) => m.ServicesPage),
  },
];
