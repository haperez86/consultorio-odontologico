import { DatePipe } from '@angular/common';
import { ChangeDetectionStrategy, Component, OnInit, computed, inject, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { SessionService } from '../../core/auth/session.service';
import { roleLabel } from '../../core/auth/auth.models';
import { SheetComponent } from '../../shared/ui/sheet.component';
import { StateMessageComponent } from '../../shared/ui/state-message.component';
import { StatusBadgeComponent } from '../../shared/ui/status-badge.component';
import { StickyActionsComponent } from '../../shared/ui/sticky-actions.component';
import { errorMessage } from '../../shared/util/http-errors';
import { ProfessionalsApi } from './professionals-api.service';
import {
  AccountSummary,
  FLAG_LABELS,
  ProfessionalLink,
  ProfessionalRequest,
  ProfessionalResponse,
  missingFields,
  profileFlags,
} from './professionals.models';

type LinkStep = 'choose' | 'confirm';

/**
 * Professional profiles and their link to a user account (H-02).
 * `clinic:update` manages profiles; `professional:link` links and unlinks. The backend authorizes every call;
 * the checks here only explain to the administrator why an action is not offered.
 */
@Component({
  selector: 'app-professionals-page',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [ReactiveFormsModule, DatePipe, SheetComponent, StateMessageComponent, StatusBadgeComponent, StickyActionsComponent],
  templateUrl: './professionals.page.html',
  styles: `
    .pro-intro { max-width: 78ch; margin-bottom: var(--sn-space-4); }
    .pro-grid { display: grid; gap: var(--sn-space-4); grid-template-columns: repeat(auto-fit, minmax(min(100%, 30rem), 1fr)); list-style: none; margin: 0; padding: 0; }
    .pro { display: flex; flex-direction: column; gap: var(--sn-space-3); min-width: 0; padding: var(--sn-space-4); background: var(--sn-white); border: 1px solid var(--sn-border); border-radius: var(--sn-radius-lg); }
    .pro__head { display: grid; gap: var(--sn-space-2); }
    .pro h2 { margin: 0; font-size: var(--sn-fs-lg); line-height: 1.25; overflow-wrap: anywhere; }
    .pro__title { font-weight: 500; color: var(--sn-text-muted); }
    .pro__badges { display: flex; flex-wrap: wrap; gap: var(--sn-space-1); margin: 0; }
    .pro__meta { display: grid; grid-template-columns: repeat(auto-fit, minmax(12rem, 1fr)); gap: var(--sn-space-3) var(--sn-space-4); margin: 0; padding-top: var(--sn-space-3); border-top: 1px solid var(--sn-border); }
    .pro__meta dt { font-size: var(--sn-fs-sm); color: var(--sn-text-muted); }
    .pro__meta dd { margin: 0; overflow-wrap: anywhere; }
    .pro__since { display: block; font-size: var(--sn-fs-sm); color: var(--sn-text-muted); }
    .pro__actions { display: flex; flex-wrap: wrap; justify-content: space-between; gap: var(--sn-space-2); margin-top: auto; padding-top: var(--sn-space-3); border-top: 1px solid var(--sn-border); }
    .pro__group { display: flex; flex-wrap: wrap; gap: var(--sn-space-2); }
    .pro__group--end .sn-btn--danger { border-color: transparent; }
  `,
})
export class ProfessionalsPage implements OnInit {
  private readonly api = inject(ProfessionalsApi);
  private readonly session = inject(SessionService);
  private readonly fb = inject(FormBuilder);

  protected readonly roleLabel = roleLabel;
  protected readonly flagLabels = FLAG_LABELS;
  protected readonly missingFields = missingFields;

  protected readonly canEdit = computed(() => (this.session.user(), this.session.hasPermission('clinic:update')));
  protected readonly canLink = computed(() => (this.session.user(), this.session.hasPermission('professional:link')));

  protected readonly status = signal<'loading' | 'ready' | 'error'>('loading');
  protected readonly loadError = signal('');
  protected readonly professionals = signal<ProfessionalResponse[]>([]);
  protected readonly links = signal<ProfessionalLink[]>([]);
  protected readonly accounts = signal<AccountSummary[]>([]);
  protected readonly linksError = signal<string | null>(null);
  protected readonly notice = signal<string | null>(null);
  protected readonly actionError = signal<string | null>(null);

  protected readonly flags = computed(() => profileFlags(this.professionals()));
  protected readonly currentLinks = computed(() => new Map(this.links().filter((l) => l.current).map((l) => [l.professionalId, l])));
  protected readonly linkedUserIds = computed(() => new Map(this.links().filter((l) => l.current).map((l) => [l.userId, l])));

  // Create / edit
  protected readonly formOpen = signal(false);
  protected readonly editing = signal<ProfessionalResponse | null>(null);
  protected readonly saving = signal(false);
  protected readonly formError = signal<string | null>(null);
  protected readonly form = this.fb.group({
    fullName: this.fb.nonNullable.control('', [Validators.required, Validators.maxLength(150)]),
    title: this.fb.nonNullable.control('', [Validators.maxLength(100)]),
    specialty: this.fb.nonNullable.control('', [Validators.maxLength(100)]),
    licenseNumber: this.fb.nonNullable.control('', [Validators.maxLength(50)]),
    displayOrder: this.fb.control<number | null>(0, [Validators.min(0), Validators.max(10000)]),
  });

  // Activate / deactivate
  protected readonly confirmToggle = signal<ProfessionalResponse | null>(null);

  // Link
  protected readonly linkTarget = signal<ProfessionalResponse | null>(null);
  protected readonly linkStep = signal<LinkStep>('choose');
  protected readonly selectedUserId = signal('');
  protected readonly linkNote = signal('');
  protected readonly linkConfirmed = signal(false);
  protected readonly linkBusy = signal(false);
  protected readonly linkError = signal<string | null>(null);
  protected readonly selectedUser = computed(() => this.accounts().find((a) => a.id === this.selectedUserId()) ?? null);
  protected readonly selectedUserBlock = computed(() => {
    const user = this.selectedUser();
    return user ? this.userBlock(user) : null;
  });
  protected readonly profileBlock = computed(() => {
    const p = this.linkTarget();
    if (!p) return null;
    if (!p.active) return 'El perfil profesional está inactivo. Actívelo antes de asociarlo.';
    const current = this.currentLinks().get(p.id);
    return current ? `El perfil ya está asociado a ${current.userDisplayName}. Desvincúlelo primero.` : null;
  });

  // Unlink
  protected readonly unlinkTarget = signal<ProfessionalLink | null>(null);
  protected readonly unlinkReason = signal('');
  protected readonly unlinkBusy = signal(false);
  protected readonly unlinkError = signal<string | null>(null);

  // History
  protected readonly historyOf = signal<ProfessionalResponse | null>(null);
  protected readonly history = computed(() => {
    const p = this.historyOf();
    return p ? this.links().filter((l) => l.professionalId === p.id) : [];
  });

  ngOnInit(): void {
    this.load();
  }

  protected load(): void {
    this.status.set('loading');
    this.api.list().subscribe({
      next: (list) => {
        this.professionals.set(list);
        this.status.set('ready');
        this.loadLinks();
      },
      error: (e) => {
        this.loadError.set(errorMessage(e, 'No se pudieron cargar los perfiles profesionales.'));
        this.status.set('error');
      },
    });
  }

  private loadLinks(): void {
    if (!this.canLink()) {
      return;
    }
    this.linksError.set(null);
    this.api.links().subscribe({
      next: (l) => this.links.set(l),
      error: (e) => this.linksError.set(errorMessage(e, 'No se pudo cargar el historial de asociaciones.')),
    });
    this.api.accounts().subscribe({
      next: (a) => this.accounts.set(a),
      error: (e) => this.linksError.set(errorMessage(e, 'No se pudo cargar la lista de usuarios para asociar.')),
    });
  }

  protected linkedTo(p: ProfessionalResponse): ProfessionalLink | null {
    return this.currentLinks().get(p.id) ?? null;
  }

  protected isOwn(link: ProfessionalLink): boolean {
    return link.userEmail.toLowerCase() === (this.session.user()?.email ?? '').toLowerCase();
  }

  protected closedCount(p: ProfessionalResponse): number {
    return this.links().filter((l) => l.professionalId === p.id && !l.current).length;
  }

  // ---- Create / edit ------------------------------------------------------------------------------------------------

  protected openCreate(): void {
    this.editing.set(null);
    this.form.reset({ fullName: '', title: '', specialty: '', licenseNumber: '', displayOrder: 0 });
    this.formError.set(null);
    this.formOpen.set(true);
  }

  protected openEdit(p: ProfessionalResponse): void {
    this.editing.set(p);
    this.form.reset({
      fullName: p.fullName,
      title: p.title ?? '',
      specialty: p.specialty ?? '',
      licenseNumber: p.licenseNumber ?? '',
      displayOrder: p.displayOrder,
    });
    this.formError.set(null);
    this.formOpen.set(true);
  }

  protected closeForm(): void {
    this.formOpen.set(false);
  }

  protected fieldError(name: 'fullName' | 'title' | 'specialty' | 'licenseNumber' | 'displayOrder'): string | null {
    const c = this.form.controls[name];
    if (!c.touched || c.valid) return null;
    if (c.errors?.['required']) return 'Este dato es obligatorio.';
    if (c.errors?.['maxlength']) return `Admite hasta ${c.errors['maxlength'].requiredLength} caracteres.`;
    return 'Revise este dato.';
  }

  protected save(): void {
    this.form.markAllAsTouched();
    if (this.form.invalid || this.saving()) return;
    const v = this.form.getRawValue();
    const body: ProfessionalRequest = {
      fullName: v.fullName.trim(),
      title: v.title.trim() || null,
      specialty: v.specialty.trim() || null,
      licenseNumber: v.licenseNumber.trim() || null,
      displayOrder: v.displayOrder ?? 0,
    };
    const current = this.editing();
    this.saving.set(true);
    this.formError.set(null);
    (current ? this.api.update(current.id, body) : this.api.create(body)).subscribe({
      next: () => {
        this.saving.set(false);
        this.formOpen.set(false);
        this.notice.set(current ? 'Perfil profesional actualizado.' : 'Perfil profesional creado.');
        this.reloadProfessionals();
      },
      error: (e) => {
        this.saving.set(false);
        this.formError.set(errorMessage(e, 'No se pudo guardar el perfil profesional.'));
      },
    });
  }

  private reloadProfessionals(): void {
    this.api.list().subscribe({ next: (list) => this.professionals.set(list) });
  }

  // ---- Activate / deactivate ----------------------------------------------------------------------------------------

  protected askToggle(p: ProfessionalResponse): void {
    this.actionError.set(null);
    if (p.active) {
      this.confirmToggle.set(p);
    } else {
      this.toggle(p);
    }
  }

  protected toggle(p: ProfessionalResponse): void {
    this.confirmToggle.set(null);
    this.api.setActive(p.id, !p.active).subscribe({
      next: () => {
        this.notice.set(p.active ? 'Perfil desactivado.' : 'Perfil activado.');
        this.reloadProfessionals();
      },
      error: (e) => this.actionError.set(errorMessage(e, 'No se pudo cambiar el estado del perfil.')),
    });
  }

  // ---- Link ---------------------------------------------------------------------------------------------------------

  /** Why this account cannot be linked, or null when it can. */
  protected userBlock(u: AccountSummary): string | null {
    if (u.email.toLowerCase() === (this.session.user()?.email ?? '').toLowerCase()) {
      return 'No puede asociar su propio usuario a un perfil profesional.';
    }
    if (!u.enabled) return 'La cuenta está desactivada.';
    if (!u.roles.includes('DENTIST')) return 'Solo se puede asociar a usuarios con el rol de odontólogo.';
    const current = this.linkedUserIds().get(u.id);
    return current ? `El usuario ya está asociado a «${current.professionalName}». Desvincúlelo primero.` : null;
  }

  protected openLink(p: ProfessionalResponse): void {
    this.linkTarget.set(p);
    this.linkStep.set('choose');
    this.selectedUserId.set('');
    this.linkNote.set('');
    this.linkConfirmed.set(false);
    this.linkError.set(null);
  }

  protected closeLink(): void {
    this.linkTarget.set(null);
  }

  protected selectUser(id: string): void {
    this.selectedUserId.set(id);
    this.linkError.set(null);
  }

  protected canReview(): boolean {
    return !!this.selectedUser() && !this.selectedUserBlock() && !this.profileBlock();
  }

  protected review(): void {
    if (this.canReview()) {
      this.linkConfirmed.set(false);
      this.linkStep.set('confirm');
    }
  }

  protected confirmLink(): void {
    const p = this.linkTarget();
    const u = this.selectedUser();
    if (!p || !u || !this.linkConfirmed() || this.linkBusy()) return;
    this.linkBusy.set(true);
    this.linkError.set(null);
    this.api.link(u.id, p.id, this.linkNote().trim() || null).subscribe({
      next: () => {
        this.linkBusy.set(false);
        this.linkTarget.set(null);
        this.notice.set(`Se asoció a ${u.displayName} con ${p.fullName}.`);
        this.loadLinks();
      },
      error: (e) => {
        this.linkBusy.set(false);
        this.linkStep.set('choose');
        this.linkError.set(errorMessage(e, 'No se pudo crear la asociación.'));
        this.loadLinks();
      },
    });
  }

  // ---- Unlink -------------------------------------------------------------------------------------------------------

  protected openUnlink(link: ProfessionalLink): void {
    this.unlinkTarget.set(link);
    this.unlinkReason.set('');
    this.unlinkError.set(null);
  }

  protected reasonValid(): boolean {
    return this.unlinkReason().trim().length >= 3;
  }

  protected confirmUnlink(): void {
    const link = this.unlinkTarget();
    if (!link || !this.reasonValid() || this.unlinkBusy()) return;
    this.unlinkBusy.set(true);
    this.unlinkError.set(null);
    this.api.unlink(link.id, this.unlinkReason().trim()).subscribe({
      next: () => {
        this.unlinkBusy.set(false);
        this.unlinkTarget.set(null);
        this.notice.set(`Se desvinculó a ${link.userDisplayName} de ${link.professionalName}. El historial se conserva.`);
        this.loadLinks();
      },
      error: (e) => {
        this.unlinkBusy.set(false);
        this.unlinkError.set(errorMessage(e, 'No se pudo cerrar la asociación.'));
      },
    });
  }
}
