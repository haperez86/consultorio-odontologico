import { ChangeDetectionStrategy, Component, OnInit, computed, inject, signal } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { NavigationEnd, Router, RouterLink, RouterLinkActive, RouterOutlet } from '@angular/router';
import { filter, map } from 'rxjs';
import { roleLabel } from '../../../core/auth/auth.models';
import { SessionLock } from '../../../core/auth/session-lock.service';
import { SessionService } from '../../../core/auth/session.service';
import { UnsavedChanges } from '../../../core/navigation/unsaved-changes.service';
import { BrandingService } from '../../../core/branding/branding.service';
import { BrandComponent } from '../../../shared/ui/brand.component';
import { IconComponent } from '../../../shared/ui/icon.component';
import { SheetComponent } from '../../../shared/ui/sheet.component';
import { ClinicalNoticesComponent } from '../../clinical/core/clinical-notices.component';
import { AppointmentOrigin } from '../../agenda/appointment-origin.service';

interface NavItem {
  label: string;
  link: string;
  icon: string;
  /** Otras rutas que pertenecen a esta sección. */
  also?: string;
  /** Permiso requerido (solo UX; el backend autoriza). Sin permiso = siempre visible. */
  permission?: string;
  /** Visible with at least one of these permissions (in addition to `permission`, when both are set). */
  anyPermission?: string[];
  /** En móvil va en la hoja "Más" en vez de la barra inferior. */
  secondary?: boolean;
}

interface NavGroup {
  id: string;
  label: string;
  items: NavItem[];
}

/** Navegación por frecuencia de uso: trabajo diario, gestión y configuración. */
const NAV_GROUPS: NavGroup[] = [
  {
    id: 'daily',
    label: 'Día a día',
    items: [
      { label: 'Panel', link: '/', icon: 'home' },
      { label: 'Agenda', link: '/agenda', also: '/citas', icon: 'calendar', permission: 'appointment:read' },
      { label: 'Pacientes', link: '/pacientes', icon: 'users', permission: 'patient:read' },
    ],
  },
  {
    id: 'management',
    label: 'Gestión',
    items: [
      { label: 'Finanzas', link: '/finanzas', icon: 'wallet', permission: 'finance:read', secondary: true },
      { label: 'Documentos', link: '/documentos', icon: 'file', permission: 'template:manage', secondary: true },
      { label: 'Servicios', link: '/servicios', icon: 'tag', permission: 'service:read', secondary: true },
    ],
  },
  {
    id: 'settings',
    label: 'Configuración',
    items: [
      { label: 'Profesionales', link: '/profesionales', icon: 'id-card', anyPermission: ['clinic:update', 'professional:link'], secondary: true },
      { label: 'Administración', link: '/administracion', icon: 'sliders', anyPermission: ['user:read', 'role:read', 'audit:read'], secondary: true },
      { label: 'WhatsApp', link: '/whatsapp', icon: 'message', permission: 'messaging:read', secondary: true },
    ],
  },
];

/**
 * Shell responsive (S13): >= 1024 px barra lateral ancha; 768-1023 px barra lateral compacta
 * (icono + texto corto); < 768 px cabecera mínima + barra inferior (Panel, Agenda, Pacientes, Más).
 * Ambas navegaciones existen en el DOM y CSS decide cuál se ve (sin lógica de ancho en JS).
 */
@Component({
  selector: 'app-shell',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [RouterOutlet, RouterLink, RouterLinkActive, IconComponent, SheetComponent, BrandComponent, ClinicalNoticesComponent],
  templateUrl: './shell.component.html',
  styleUrl: './shell.component.scss',
  host: { '(document:keydown.escape)': 'closeMenu()' },
})
export class ShellComponent implements OnInit {
  private readonly session = inject(SessionService);
  private readonly lock = inject(SessionLock);
  private readonly unsaved = inject(UnsavedChanges);
  private readonly router = inject(Router);
  private readonly brandingService = inject(BrandingService);
  /** Se crea aquí para que registre las pantallas visitadas antes de abrir una cita. */
  protected readonly appointmentOrigin = inject(AppointmentOrigin);

  protected readonly user = this.session.user;
  protected readonly branding = this.brandingService.branding;
  protected readonly menuOpen = signal(false);
  protected readonly moreOpen = signal(false);

  /** Grupos con sus enlaces visibles según los permisos de la sesión; un grupo sin enlaces no se muestra. */
  protected readonly groups = computed(() => {
    this.user(); // dependencia reactiva: recalcula al cambiar la sesión
    return this.visible(() => true);
  });
  protected readonly primaryItems = computed(() => this.groups().flatMap((g) => g.items.filter((i) => !i.secondary)));
  protected readonly moreGroups = computed(() => {
    this.user();
    return this.visible((i) => !!i.secondary);
  });

  private readonly url = toSignal(
    this.router.events.pipe(
      filter((e) => e instanceof NavigationEnd),
      map((e) => e.urlAfterRedirects),
    ),
    { initialValue: this.router.url },
  );
  /** «Más» queda marcado cuando la sección abierta solo se alcanza desde esa hoja. */
  protected readonly moreActive = computed(() => {
    return this.inSection('/cambiar-contrasena') || this.moreGroups().some((g) => g.items.some((i) => this.isActive(i)));
  });

  ngOnInit(): void {
    this.brandingService.load();
  }

  protected isActive(item: NavItem): boolean {
    return this.inSection(item.link) || (!!item.also && this.inSection(item.also));
  }

  private inSection(link: string): boolean {
    const path = this.url().split(/[?#]/)[0];
    return path === link || (link !== '/' && path.startsWith(link + '/'));
  }

  private visible(include: (item: NavItem) => boolean): NavGroup[] {
    return NAV_GROUPS.map((g) => ({
      ...g,
      items: g.items.filter(
        (i) =>
          include(i) &&
          (!i.permission || this.session.hasPermission(i.permission)) &&
          (!i.anyPermission || i.anyPermission.some((p) => this.session.hasPermission(p))),
      ),
    })).filter((g) => g.items.length > 0);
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

  protected async logout(): Promise<void> {
    const leave = this.unsaved.canLeave();
    if (leave === true || (await leave)) {
      this.lock.logout();
    }
  }
}
