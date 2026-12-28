import { Routes } from '@angular/router';
import { authGuard, guestGuard, permissionGuard, sessionGuard } from './core/auth/auth.guards';
import { BY_IDENTITY } from './core/navigation/identity-reuse.strategy';

export const routes: Routes = [
  {
    path: 'login',
    canActivate: [guestGuard],
    title: 'Iniciar sesión · Salud & Estética Dental',
    loadComponent: () => import('./features/auth/login/login.page').then((m) => m.LoginPage),
  },
  // Sin sesión ni guardia: el enlace de recuperación lleva el token en el fragmento (#).
  {
    path: 'recuperar-contrasena',
    title: 'Recuperar contraseña · Salud & Estética Dental',
    loadComponent: () => import('./features/auth/recovery/recovery.page').then((m) => m.RecoveryPage),
  },
  // F3: firma remota pública (sin sesión): el enlace lleva el token en el fragmento (#), nunca en la ruta ni en la consulta.
  {
    path: 'firmar',
    loadChildren: () => import('./features/signing/signing.routes').then((m) => m.SIGNING_ROUTES),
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
        data: BY_IDENTITY,
        canActivate: [authGuard],
        loadChildren: () => import('./features/clinical/clinical.routes').then((m) => m.CLINICAL_ROUTES),
      },
      // F3: documentos del paciente. También antes de 'pacientes'.
      {
        path: 'pacientes/:id/documentos',
        data: BY_IDENTITY,
        canActivate: [authGuard],
        loadChildren: () =>
          import('./features/documents/patient/patient-documents.routes').then((m) => m.PATIENT_DOCUMENT_ROUTES),
      },
      // Módulo financiero: cuenta del paciente (antes de 'pacientes') y /finanzas.
      {
        path: 'pacientes/:id/cuenta',
        data: BY_IDENTITY,
        canActivate: [authGuard],
        loadChildren: () => import('./features/finance/finance.routes').then((m) => m.PATIENT_ACCOUNT_ROUTES),
      },
      {
        path: 'finanzas',
        canActivate: [authGuard],
        loadChildren: () => import('./features/finance/finance.routes').then((m) => m.FINANCE_ROUTES),
      },
      {
        path: 'documentos',
        canActivate: [authGuard],
        loadChildren: () => import('./features/documents/catalog.routes').then((m) => m.DOCUMENT_CATALOG_ROUTES),
      },
      {
        path: 'pacientes',
        canActivate: [authGuard],
        loadChildren: () => import('./features/patients/patients.routes').then((m) => m.PATIENTS_ROUTES),
      },
      {
        path: 'profesionales',
        canActivate: [authGuard],
        loadChildren: () => import('./features/professionals/professionals.routes').then((m) => m.PROFESSIONALS_ROUTES),
      },
      {
        path: 'administracion',
        canActivate: [authGuard],
        loadChildren: () => import('./features/admin/admin.routes').then((m) => m.ADMIN_ROUTES),
      },
      {
        path: 'whatsapp',
        canActivate: [authGuard, permissionGuard('messaging:read')],
        title: 'WhatsApp · Salud & Estética Dental',
        loadComponent: () => import('./features/messaging/whatsapp.page').then((m) => m.WhatsappPage),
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
