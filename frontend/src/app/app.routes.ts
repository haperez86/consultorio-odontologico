import { Routes } from '@angular/router';
import { authGuard, guestGuard, sessionGuard } from './core/auth/auth.guards';

export const routes: Routes = [
  {
    path: 'login',
    canActivate: [guestGuard],
    title: 'Iniciar sesión · Salud & Estética Dental',
    loadComponent: () => import('./features/auth/login/login.page').then((m) => m.LoginPage),
  },
  {
    path: '',
    loadComponent: () =>
      import('./features/shell/layout/shell.component').then((m) => m.ShellComponent),
    canActivate: [sessionGuard],
    children: [
      {
        path: 'cambiar-contrasena',
        title: 'Cambiar contraseña · Salud & Estética Dental',
        loadComponent: () =>
          import('./features/auth/change-password/change-password.page').then(
            (m) => m.ChangePasswordPage,
          ),
      },
      {
        path: '',
        pathMatch: 'full',
        canActivate: [authGuard],
        title: 'Panel · Salud & Estética Dental',
        loadComponent: () =>
          import('./features/dashboard/dashboard.page').then((m) => m.DashboardPage),
      },
      // F1: rutas por feature (carga perezosa). authGuard conserva el redirect de "cambiar contraseña";
      // cada feature añade su permissionGuard.
      {
        path: 'agenda',
        canActivate: [authGuard],
        loadChildren: () => import('./features/agenda/agenda.routes').then((m) => m.AGENDA_ROUTES),
      },
      {
        path: 'citas',
        canActivate: [authGuard],
        loadChildren: () => import('./features/agenda/agenda.routes').then((m) => m.APPOINTMENT_ROUTES),
      },
      // F2: historia clínica del paciente. Antes de 'pacientes' para que `:id/historia` no se confunda con la ficha.
      {
        path: 'pacientes/:id/historia',
        canActivate: [authGuard],
        loadChildren: () => import('./features/clinical/clinical.routes').then((m) => m.CLINICAL_ROUTES),
      },
      {
        path: 'pacientes',
        canActivate: [authGuard],
        loadChildren: () => import('./features/patients/patients.routes').then((m) => m.PATIENTS_ROUTES),
      },
      {
        path: 'servicios',
        canActivate: [authGuard],
        loadChildren: () => import('./features/services/services.routes').then((m) => m.SERVICES_ROUTES),
      },
      {
        path: 'sin-acceso',
        title: 'Sin acceso · Salud & Estética Dental',
        loadComponent: () =>
          import('./features/shell/errors/no-access.page').then((m) => m.NoAccessPage),
      },
    ],
  },
  {
    path: '**',
    title: 'Página no encontrada · Salud & Estética Dental',
    loadComponent: () =>
      import('./features/shell/errors/not-found.page').then((m) => m.NotFoundPage),
  },
];
