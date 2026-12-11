import { ChangeDetectionStrategy, Component, OnInit, inject, signal } from '@angular/core';
import { Router, RouterLink, RouterOutlet } from '@angular/router';
import { roleLabel } from '../../../core/auth/auth.models';
import { SessionService } from '../../../core/auth/session.service';
import { BrandingService } from '../../../core/branding/branding.service';

@Component({
  selector: 'app-shell',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [RouterOutlet, RouterLink],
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

  protected logout(): void {
    this.closeMenu();
    this.session.logout().subscribe(() => void this.router.navigate(['/login']));
  }
}
