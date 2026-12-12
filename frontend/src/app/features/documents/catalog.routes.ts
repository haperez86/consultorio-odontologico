import { Routes } from '@angular/router';
import { permissionGuard } from '../../core/auth/auth.guards';

/** Catálogo de plantillas documentales y reglas por servicio. El padre decide dónde se monta. */
export const DOCUMENT_CATALOG_ROUTES: Routes = [
  {
    path: '',
    canActivate: [permissionGuard('template:manage', 'document:read', 'document:issue')],
    title: 'Plantillas documentales · Salud & Estética Dental',
    loadComponent: () => import('./templates/catalog.page').then((m) => m.CatalogPage),
  },
  {
    path: 'reglas',
    canActivate: [permissionGuard('template:manage')],
    title: 'Reglas por servicio · Salud & Estética Dental',
    loadComponent: () => import('./rules/rules.page').then((m) => m.RulesPage),
  },
  {
    path: ':id',
    canActivate: [permissionGuard('template:manage')],
    title: 'Plantilla · Salud & Estética Dental',
    loadComponent: () => import('./templates/template-detail.page').then((m) => m.TemplateDetailPage),
  },
  {
    path: ':id/versiones/:versionId',
    canActivate: [permissionGuard('template:manage', 'document:read', 'document:issue')],
    title: 'Revisión de versión · Salud & Estética Dental',
    loadComponent: () => import('./templates/version-review.page').then((m) => m.VersionReviewPage),
  },
];
