import { Routes } from '@angular/router';
import { permissionGuard } from '../../core/auth/auth.guards';
import { unsavedChangesGuard } from '../../core/navigation/unsaved-changes.service';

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
  {
    path: 'auditoria',
    canActivate: [permissionGuard('audit:read')],
    title: 'Auditoría · Salud & Estética Dental',
    loadComponent: () => import('./audit.page').then((m) => m.AuditPage),
  },
  {
    path: 'consultorio',
    canActivate: [permissionGuard('clinic:update')],
    canDeactivate: [unsavedChangesGuard],
    title: 'Datos del consultorio · Salud & Estética Dental',
    loadComponent: () => import('./clinic.page').then((m) => m.ClinicPage),
  },
];
