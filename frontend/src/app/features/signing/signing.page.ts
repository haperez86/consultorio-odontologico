import { DOCUMENT } from '@angular/common';
import { HttpErrorResponse } from '@angular/common/http';
import { ChangeDetectionStrategy, Component, OnDestroy, OnInit, computed, inject, signal } from '@angular/core';
import { DomSanitizer, SafeResourceUrl, Title } from '@angular/platform-browser';
import { Observable } from 'rxjs';
import { BrandComponent } from '../../shared/ui/brand.component';
import { SignaturePadComponent } from '../../shared/ui/signature-pad.component';
import { StickyActionsComponent } from '../../shared/ui/sticky-actions.component';
import { DocumentsApi } from '../documents/documents-api.service';
import { DecisionInput, PublicLinkInfo, ROLE_LABEL, SignRequest } from '../documents/document.models';
import {
  PAGE_TITLE,
  REJECT_REASON_MAX,
  SIGNING_STATEMENTS,
  UNAVAILABLE_TEXT,
} from './signing.constants';

export type SigningStep = 'loading' | 'paste' | 'verify' | 'sign' | 'signed' | 'rejected' | 'unavailable' | 'network';
/** Vista local: tolera que el modelo compartido aún no declare `decisions`. */
type LinkView = PublicLinkInfo & { decisions?: { key: string; label: string }[] };
type Confirm = null | 'sign' | 'reject';

/** Extrae el token de un valor pegado (acepta el enlace completo o solo el token). */
export function extractToken(value: string): string {
  const raw = value.trim();
  const hash = raw.indexOf('#');
  return (hash >= 0 ? raw.slice(hash + 1) : raw).trim();
}

/**
 * Firma remota pública. El token llega en el fragmento de la URL (no viaja al servidor ni al Referer), se limpia de
 * la barra de direcciones y vive solo en memoria. Ni el token ni el código se guardan, se muestran ni se registran.
 */
@Component({
  selector: 'app-signing-page',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [BrandComponent, SignaturePadComponent, StickyActionsComponent],
  styleUrl: './signing.page.scss',
  templateUrl: './signing.page.html',
})
export class SigningPage implements OnInit, OnDestroy {
  private readonly api = inject(DocumentsApi);
  private readonly doc = inject(DOCUMENT);
  private readonly sanitizer = inject(DomSanitizer);
  private readonly title = inject(Title);

  protected readonly statements = SIGNING_STATEMENTS;
  protected readonly unavailableText = UNAVAILABLE_TEXT;
  protected readonly reasonMax = REJECT_REASON_MAX;

  protected readonly step = signal<SigningStep>('loading');
  protected readonly info = signal<LinkView | null>(null);
  protected readonly answers = signal<Record<string, 'AUTHORIZE' | 'DENY'>>({});
  protected readonly decisionList = computed(() => this.info()?.decisions ?? []);
  protected readonly busy = signal(false);
  protected readonly errorText = signal<string | null>(null);
  protected readonly confirm = signal<Confirm>(null);
  protected readonly pdfUrl = signal<SafeResourceUrl | null>(null);
  protected readonly pdfOpenUrl = signal<string | null>(null);

  protected readonly declRead = signal(false);
  protected readonly declAccept = signal(false);
  protected readonly stroke = signal<string | null>(null);
  protected readonly reason = signal('');
  protected readonly pastedToken = signal('');
  protected readonly otpValue = signal('');

  protected readonly roleLabel = computed(() => ROLE_LABEL[this.info()?.role ?? ''] ?? '');
  protected readonly expiryText = computed(() => {
    const iso = this.info()?.expiresAt;
    return iso ? new Date(iso).toLocaleString('es', { dateStyle: 'long', timeStyle: 'short' }) : '';
  });
  protected readonly otpValid = computed(() => /^\d{6}$/.test(this.otpValue()));
  protected readonly canSign = computed(
    () =>
      this.declRead() &&
      this.declAccept() &&
      !!this.stroke() &&
      this.decisionList().every((d) => !!this.answers()[d.key]) &&
      !this.busy(),
  );

  private token: string | null = null;
  private retryAction: (() => void) | null = null;
  private objectUrl: string | null = null;

  ngOnInit(): void {
    this.title.setTitle(PAGE_TITLE);
    const win = this.doc.defaultView;
    const fromHash = extractToken(win?.location.hash ?? '');
    if (win && win.location.hash) {
      // Quita el fragmento de la barra y del historial para no dejar el token a la vista.
      win.history.replaceState(null, '', win.location.pathname + win.location.search);
    }
    if (fromHash) {
      this.token = fromHash;
      this.open();
    } else {
      this.step.set('paste');
    }
  }

  ngOnDestroy(): void {
    this.releasePdf();
    this.wipe();
  }

  protected usePasted(): void {
    const token = extractToken(this.pastedToken());
    if (!token) {
      this.errorText.set('Pega el enlace o el código de acceso que recibiste.');
      return;
    }
    this.pastedToken.set('');
    this.token = token;
    this.errorText.set(null);
    this.step.set('loading');
    this.open();
  }

  protected onOtp(event: Event): void {
    this.otpValue.set((event.target as HTMLInputElement).value.replace(/\D/g, '').slice(0, 6));
  }

  protected viewDocument(): void {
    if (!this.token || !this.otpValid() || this.busy()) {
      return;
    }
    this.errorText.set(null);
    this.run(
      this.api.publicDocument(this.token, this.otpValue()),
      (blob) => {
        this.releasePdf();
        this.objectUrl = URL.createObjectURL(blob);
        this.pdfOpenUrl.set(this.objectUrl);
        this.pdfUrl.set(this.sanitizer.bypassSecurityTrustResourceUrl(this.objectUrl));
        this.step.set('sign');
      },
      () => this.viewDocument(),
      true,
    );
  }

  protected askSign(): void {
    if (this.canSign()) {
      this.confirm.set('sign');
    }
  }

  protected askReject(): void {
    this.confirm.set('reject');
  }

  protected cancelConfirm(): void {
    this.confirm.set(null);
  }

  protected onReason(event: Event): void {
    this.reason.set((event.target as HTMLTextAreaElement).value.slice(0, REJECT_REASON_MAX));
  }

  protected doSign(): void {
    if (!this.token || !this.canSign()) {
      return;
    }
    const body: SignRequest = {
      readComplete: true,
      acceptedStatements: [SIGNING_STATEMENTS.readComplete.code, SIGNING_STATEMENTS.expressAcceptance.code],
      strokePng: this.stroke(),
      decisions: this.decisionList().map((d): DecisionInput => ({ key: d.key, decision: this.answers()[d.key] })),
    };
    this.confirm.set(null);
    this.errorText.set(null);
    this.run(this.api.publicSign(this.token, this.otpValue(), body), () => this.finish('signed'), () => this.doSign(), false);
  }

  protected doReject(): void {
    if (!this.token) {
      return;
    }
    const text = this.reason().trim();
    this.confirm.set(null);
    this.errorText.set(null);
    this.run(
      this.api.publicReject(this.token, this.otpValue(), text.length > 0 ? text : null),
      () => this.finish('rejected'),
      () => this.doReject(),
      false,
    );
  }

  protected retry(): void {
    const action = this.retryAction;
    this.retryAction = null;
    if (action) {
      this.step.set(this.info() ? (this.pdfUrl() ? 'sign' : 'verify') : 'loading');
      action();
    }
  }

  private open(): void {
    const token = this.token;
    if (!token) {
      return;
    }
    this.run(
      this.api.publicOpen(token),
      (info) => {
        this.info.set(info);
        this.step.set('verify');
      },
      () => {
        this.step.set('loading');
        this.open();
      },
      false,
    );
  }

  /** Ejecuta una llamada y traduce sus errores a estados (sin registrar nunca token ni código). */
  private run<T>(call: Observable<T>, ok: (value: T) => void, retry: () => void, wrongCodeStays: boolean): void {
    this.busy.set(true);
    call.subscribe({
      next: (value) => {
        this.busy.set(false);
        ok(value);
      },
      error: (error: unknown) => {
        this.busy.set(false);
        void this.handleError(error, retry, wrongCodeStays);
      },
    });
  }

  private async handleError(error: unknown, retry: () => void, wrongCodeStays: boolean): Promise<void> {
    const status = error instanceof HttpErrorResponse ? error.status : 0;
    if (status === 404 || status === 410) {
      this.finish('unavailable');
      return;
    }
    if (status === 0 || status >= 500) {
      this.retryAction = retry;
      this.step.set('network');
      return;
    }
    const detail = await this.detailOf(error);
    if (status === 403 && wrongCodeStays) {
      this.otpValue.set('');
    }
    this.errorText.set(detail ?? 'No se pudo completar la acción. Revisa los datos e inténtalo de nuevo.');
  }

  private async detailOf(error: unknown): Promise<string | null> {
    let body: unknown = (error as HttpErrorResponse).error;
    if (typeof Blob !== 'undefined' && body instanceof Blob) {
      try {
        body = JSON.parse(await body.text());
      } catch {
        return null;
      }
    }
    const detail = (body as { detail?: unknown } | null)?.detail;
    return typeof detail === 'string' && detail.trim() ? detail : null;
  }

  private finish(step: 'signed' | 'rejected' | 'unavailable'): void {
    this.confirm.set(null);
    this.errorText.set(null);
    this.releasePdf();
    this.wipe();
    this.step.set(step);
  }

  private wipe(): void {
    this.token = null;
    this.retryAction = null;
    this.otpValue.set('');
    this.pastedToken.set('');
    this.stroke.set(null);
    this.answers.set({});
  }

  private releasePdf(): void {
    if (this.objectUrl) {
      URL.revokeObjectURL(this.objectUrl);
      this.objectUrl = null;
    }
    this.pdfUrl.set(null);
    this.pdfOpenUrl.set(null);
  }

  protected toggle(target: 'decl' | 'accept', event: Event): void {
    const checked = (event.target as HTMLInputElement).checked;
    if (target === 'decl') {
      this.declRead.set(checked);
    } else {
      this.declAccept.set(checked);
    }
  }

  protected answer(key: string, decision: 'AUTHORIZE' | 'DENY'): void {
    this.answers.update((a) => ({ ...a, [key]: decision }));
  }

  protected onStroke(value: string | null): void {
    this.stroke.set(value);
  }
}
