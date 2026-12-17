import { ChangeDetectionStrategy, Component, OnInit, computed, inject, signal } from '@angular/core';
import { Router, RouterLink, RouterLinkActive, RouterOutlet } from '@angular/router';
import { roleLabel } from '../../../core/auth/auth.models';
import { SessionService } from '../../../core/auth/session.service';
import { BrandingService } from '../../../core/branding/branding.service';
import { BrandComponent } from '../../../shared/ui/brand.component';
import { IconComponent } from '../../../shared/ui/icon.component';
import { SheetComponent } from '../../../shared/ui/sheet.component';

interface NavItem {
  label: string;
  link: string;
  icon: string;
  /** Permiso requerido (solo UX; el backend autoriza). Sin permiso = siempre visible. */
  permission?: string;
  /** Visible with at least one of these permissions (in addition to `permission`, when both are set). */
  anyPermission?: string[];
  /** En móvil va en la hoja "Más" en vez de la barra inferior. */
  secondary?: boolean;
}

/**
 * Navegación del shell. Las rutas /agenda y /citas/:id las añade T4 (agenda.routes.ts);
 * hasta entonces /agenda cae en "Página no encontrada". T4 solo debe cablear la ruta en app.routes.ts.
 */
const NAV_ITEMS: NavItem[] = [
  { label: 'Panel', link: '/', icon: 'home' },
  { label: 'Agenda', link: '/agenda', icon: 'calendar', permission: 'appointment:read' },
  { label: 'Pacientes', link: '/pacientes', icon: 'users', permission: 'patient:read' },
  { label: 'Documentos', link: '/documentos', icon: 'file', permission: 'template:manage', secondary: true },
  { label: 'Profesionales', link: '/profesionales', icon: 'users', anyPermission: ['clinic:update', 'professional:link'], secondary: true },
  { label: 'Finanzas', link: '/finanzas', icon: 'tag', permission: 'finance:read', secondary: true },
  { label: 'Administración', link: '/administracion', icon: 'sliders', anyPermission: ['user:read', 'role:read'], secondary: true },
  { label: 'WhatsApp', link: '/whatsapp', icon: 'clipboard', permission: 'messaging:read', secondary: true },
  { label: 'Servicios', link: '/servicios', icon: 'tag', permission: 'service:read', secondary: true },
];

/**
 * Shell responsive (S13): >= 1024 px barra lateral ancha; 768-1023 px barra lateral compacta
 * (icono + texto corto); < 768 px cabecera mínima + barra inferior (Panel, Agenda, Pacientes, Más).
 * Ambas navegaciones existen en el DOM y CSS decide cuál se ve (sin lógica de ancho en JS).
 */
@Component({
  selector: 'app-shell',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [RouterOutlet, RouterLink, RouterLinkActive, IconComponent, SheetComponent, BrandComponent],
  templateUrl: './shell.component.html',
  styleUrl: './shell.component.scss',
  host: { '(document:keydown.escape)': 'closeMenu()' },
})
export class ShellComponent implements OnInit {
  private readonly session = inject(SessionService);
  private readonly router = inject(Router);
  private readonly brandingService = inject(BrandingService);

  protected readonly user = this.session.user;
  protected readonly branding = this.brandingService.branding;
  protected readonly menuOpen = signal(false);
  protected readonly moreOpen = signal(false);

  /** Enlaces visibles según los permisos de la sesión. */
  protected readonly items = computed(() => {
    this.user(); // dependencia reactiva: recalcula al cambiar la sesión
    return NAV_ITEMS.filter(
      (i) =>
        (!i.permission || this.session.hasPermission(i.permission)) &&
        (!i.anyPermission || i.anyPermission.some((p) => this.session.hasPermission(p))),
    );
  });
  protected readonly primaryItems = computed(() => this.items().filter((i) => !i.secondary));
  protected readonly moreItems = computed(() => this.items().filter((i) => i.secondary));

  ngOnInit(): void {
    this.brandingService.load();
  }

  protected roles(): string {
    return (this.user()?.roles ?? []).map(roleLabel).join(', ');
  }

  protected toggleMenu(): void {
    this.menuOpen.update((open) => !open);
  }

  protected closeMenu(): void {
    this.menuOpen.set(false);
  }

  protected openMore(): void {
    this.moreOpen.set(true);
  }

  protected closeMore(): void {
    this.moreOpen.set(false);
  }

  protected logout(): void {
    this.closeMenu();
    this.closeMore();
    this.session.logout().subscribe(() => void this.router.navigate(['/login']));
  }
}
