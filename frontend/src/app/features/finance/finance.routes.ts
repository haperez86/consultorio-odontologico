import { Routes } from '@angular/router';
import { permissionGuard } from '../../core/auth/auth.guards';
import { BY_IDENTITY } from '../../core/navigation/identity-reuse.strategy';

/** Rutas de /finanzas. La autorización real es del backend; las guardas solo mejoran la experiencia. */
export const FINANCE_ROUTES: Routes = [
  {
    path: '',
    canActivate: [permissionGuard('finance:read')],
    title: 'Finanzas · Salud & Estética Dental',
    loadComponent: () => import('./finance-index.page').then((m) => m.FinanceIndexPage),
  },
  {
    path: 'configuracion',
    canActivate: [permissionGuard('finance:config:manage')],
    title: 'Configuración financiera · Salud & Estética Dental',
    loadComponent: () => import('./config/finance-config.page').then((m) => m.FinanceConfigPage),
  },
  {
    path: 'gastos',
    canActivate: [permissionGuard('finance:expense:read')],
    title: 'Gastos · Salud & Estética Dental',
    loadComponent: () => import('./expenses/expenses.page').then((m) => m.ExpensesPage),
  },
  {
    path: 'laboratorios',
    canActivate: [permissionGuard('finance:lab:read')],
    title: 'Laboratorios · Salud & Estética Dental',
    loadComponent: () => import('./labs/laboratories.page').then((m) => m.LaboratoriesPage),
  },
  {
    path: 'laboratorios/:id',
    data: BY_IDENTITY,
    canActivate: [permissionGuard('finance:lab:read')],
    title: 'Laboratorio · Salud & Estética Dental',
    loadComponent: () => import('./labs/laboratory-detail.page').then((m) => m.LaboratoryDetailPage),
  },
  {
    path: 'reportes',
    canActivate: [permissionGuard('finance:report:read')],
    title: 'Reportes financieros · Salud & Estética Dental',
    loadComponent: () => import('./reports/finance-reports.page').then((m) => m.FinanceReportsPage),
  },
  {
    path: 'ordenes/:id',
    data: BY_IDENTITY,
    canActivate: [permissionGuard('finance:read')],
    title: 'Orden de trabajo · Salud & Estética Dental',
    loadComponent: () => import('./orders/order-detail.page').then((m) => m.OrderDetailPage),
  },
];

/** Ruta `/pacientes/:id/cuenta`. */
export const PATIENT_ACCOUNT_ROUTES: Routes = [
  {
    path: '',
    canActivate: [permissionGuard('finance:read')],
    title: 'Cuenta del paciente · Salud & Estética Dental',
    loadComponent: () => import('./account/patient-account.page').then((m) => m.PatientAccountPage),
  },
];
