import { ChangeDetectionStrategy, Component, computed, inject } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { NavigationEnd, Router } from '@angular/router';
import { filter, map } from 'rxjs';
import { NoticeComponent, NoticeTone } from '../../../shared/ui/notice.component';
import { ClinicalWrites, WriteNotice } from './clinical-writes.service';

const TONES: Record<WriteNotice['state'], NoticeTone> = { saving: 'info', saved: 'ok', failed: 'danger', uncertain: 'warn' };

/**
 * Results of clinical writes whose form is no longer on screen. Inside the record of the same patient the notice names the
 * operation; anywhere else it only says that something needs review, and a success is not announced.
 */
@Component({
  selector: 'sn-clinical-notices',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [NoticeComponent],
  template: `
    <div role="status">
      @for (v of news(); track v.notice.write) {
        <sn-notice [tone]="v.tone">
          <p>{{ v.text }}</p>
          @if (v.notice.state === 'saved') {
            <button snAction type="button" class="sn-btn sn-btn--text sn-btn--sm" (click)="writes.dismiss(v.notice)">Cerrar aviso</button>
          }
        </sn-notice>
      }
    </div>
    @if (problems().length > 0) {
      <div role="alert">
        @for (v of problems(); track v.notice.write) {
          <sn-notice [tone]="v.tone">
            <p>{{ v.text }}</p>
            <span snAction class="actions">
              <button type="button" class="sn-btn sn-btn--ghost sn-btn--sm" (click)="writes.reopen(v.notice)">
                {{ v.here ? 'Volver al registro' : 'Abrir el registro' }}
              </button>
              @if (v.here) {
                <button type="button" class="sn-btn sn-btn--text sn-btn--sm" (click)="writes.dismiss(v.notice)">Cerrar aviso</button>
              }
            </span>
          </sn-notice>
        }
      </div>
    }
  `,
  styles: `
    :host { display: block; }
    sn-notice { margin-bottom: var(--sn-space-3); }
    .actions { display: flex; flex-wrap: wrap; gap: var(--sn-space-2); }
  `,
  host: { '[class.sn-feedback]': 'views().length > 0', '(window:beforeunload)': 'onUnload($event)' },
})
export class ClinicalNoticesComponent {
  protected readonly writes = inject(ClinicalWrites);
  private readonly router = inject(Router);
  private readonly url = toSignal(
    this.router.events.pipe(filter((e) => e instanceof NavigationEnd), map((e) => e.urlAfterRedirects)),
    { initialValue: this.router.url },
  );

  protected readonly views = computed(() => {
    const patientId = /^\/pacientes\/([^/?#]+)\/historia(?=[?#]|$)/.exec(this.url())?.[1];
    return this.writes
      .notices()
      .map((notice) => {
        const here = notice.write.patientId === patientId;
        return { notice, here, tone: TONES[notice.state], text: here ? named(notice) : neutral(notice) };
      })
      .filter((v) => v.text !== '');
  });
  protected readonly problems = computed(() => this.views().filter((v) => isProblem(v.notice)));
  protected readonly news = computed(() => this.views().filter((v) => !isProblem(v.notice)));

  /** Closing the page now would leave a result unknown, or lose what is waiting to be reviewed. */
  protected onUnload(event: Event): void {
    if (this.writes.notices().some((n) => n.state !== 'saved')) {
      event.preventDefault();
    }
  }
}

function isProblem({ state }: WriteNotice): boolean {
  return state === 'failed' || state === 'uncertain';
}

function named({ write, state, reason }: WriteNotice): string {
  const kept = write.typed === false ? '' : ' Lo que escribiste se conserva mientras este aviso siga abierto.';
  switch (state) {
    case 'saving':
      return `Guardando: ${write.what}…`;
    case 'saved':
      return `Guardado: ${write.what}.`;
    case 'failed':
      return `No se guardó: ${write.what}. ${reason}${kept}`;
    case 'uncertain':
      return `Sin confirmar: ${write.what}. No hubo respuesta del servidor y puede haberse guardado o no. Comprueba el registro antes de volver a guardar.${kept}`;
  }
}

/** Outside the record: no patient, no tooth, no kind of operation. */
function neutral({ state }: WriteNotice): string {
  switch (state) {
    case 'saving':
      return 'Un guardado anterior sigue en curso.';
    case 'saved':
      return '';
    case 'failed':
      return 'Un guardado anterior no se completó y requiere revisión.';
    case 'uncertain':
      return 'No se pudo confirmar un guardado anterior y requiere revisión.';
  }
}
