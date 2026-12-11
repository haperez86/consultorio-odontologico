import { Routes } from '@angular/router';
import { authGuard, guestGuard, sessionGuard } from './core/auth/auth.guards';

export const routes: Routes = [
  {
    path: 'login',
    canActivate: [guestGuard],
    title: 'Iniciar sesión · Sonrisa',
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
        title: 'Cambiar contraseña · Sonrisa',
        loadComponent: () =>
          import('./features/auth/change-password/change-password.page').then(
            (m) => m.ChangePasswordPage,
          ),
      },
      {
        path: '',
        pathMatch: 'full',
        canActivate: [authGuard],
        title: 'Panel · Sonrisa',
        loadComponent: () => import('./features/shell/home/home.page').then((m) => m.HomePage),
      },
      {
        path: 'sin-acceso',
        title: 'Sin acceso · Sonrisa',
        loadComponent: () =>
          import('./features/shell/errors/no-access.page').then((m) => m.NoAccessPage),
      },
    ],
  },
  {
    path: '**',
    title: 'Página no encontrada · Sonrisa',
    loadComponent: () =>
      import('./features/shell/errors/not-found.page').then((m) => m.NotFoundPage),
  },
];
