import { Routes } from '@angular/router';
import { permissionGuard } from '../../core/auth/auth.guards';

export const ADMIN_ROUTES: Routes = [
  { path: '', pathMatch: 'full', redirectTo: 'usuarios' },
  {
    path: 'usuarios',
    canActivate: [permissionGuard('user:read')],
    title: 'Usuarios · Salud & Estética Dental',
    loadComponent: () => import('./users.page').then((m) => m.UsersPage),
  },
  {
    path: 'roles',
    canActivate: [permissionGuard('role:read')],
    title: 'Roles y permisos · Salud & Estética Dental',
    loadComponent: () => import('./roles.page').then((m) => m.RolesPage),
  },
];
