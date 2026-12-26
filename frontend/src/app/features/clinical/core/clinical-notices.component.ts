import { ChangeDetectionStrategy, Component, computed, inject } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { NavigationEnd, Router } from '@angular/router';
import { filter, map } from 'rxjs';
import { NoticeComponent, NoticeTone } from '../../../shared/ui/notice.component';
import { AppointmentAttempt, AppointmentCheck, mayResend } from '../../agenda/appointment-check.service';
import { ClinicTimezone } from '../../agenda/clinic-timezone.service';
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
            <span snAction class="actions">
              @if (v.appointment && v.notice.recordId) {
                <button type="button" class="sn-btn sn-btn--ghost sn-btn--sm" (click)="openAppointment(v.notice)">Ver cita</button>
              }
              <button type="button" class="sn-btn sn-btn--text sn-btn--sm" (click)="close(v.notice)">Cerrar aviso</button>
            </span>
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
              @if (!v.appointment) {
                <button type="button" class="sn-btn sn-btn--ghost sn-btn--sm" (click)="writes.reopen(v.notice)">
                  {{ v.here ? 'Volver al registro' : 'Abrir el registro' }}
                </button>
              } @else if (v.notice.state === 'failed') {
                <button type="button" class="sn-btn sn-btn--ghost sn-btn--sm" (click)="writes.reopen(v.notice)">Volver a intentarlo</button>
              } @else if (v.notice.checked === 'cancelled') {
                <button type="button" class="sn-btn sn-btn--ghost sn-btn--sm" (click)="openCancelled(v.notice)">Ver cita</button>
                <button type="button" class="sn-btn sn-btn--text sn-btn--sm" (click)="checks.acknowledgeCancelled(v.notice.write)">Entendido</button>
              } @else {
                <button type="button" class="sn-btn sn-btn--ghost sn-btn--sm" [disabled]="!!checks.activity(v.notice.write)" (click)="checks.check(v.notice.write)">
                  {{ checks.activity(v.notice.write) === 'checking' ? 'Comprobando…' : 'Comprobar si se creó' }}
                </button>
                <button type="button" class="sn-btn sn-btn--ghost sn-btn--sm" (click)="openAgenda()">Revisar agenda</button>
                @if (mayResend(v.notice)) {
                  <button type="button" class="sn-btn sn-btn--ghost sn-btn--sm" [disabled]="!!checks.activity(v.notice.write)" (click)="writes.reopen(v.notice)">Preparar el reenvío</button>
                }
                <button type="button" class="sn-btn sn-btn--text sn-btn--sm" [disabled]="!!checks.activity(v.notice.write)" (click)="checks.discard(v.notice.write)">
                  {{ checks.activity(v.notice.write) === 'discarding' ? 'Descartando…' : 'Descartar este envío' }}
                </button>
              }
              @if (v.here || (v.appointment && v.notice.state === 'failed')) {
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
  protected readonly checks = inject(AppointmentCheck);
  private readonly router = inject(Router);
  protected readonly mayResend = mayResend;
  private readonly clinicTz = inject(ClinicTimezone);
  private readonly url = toSignal(
    this.router.events.pipe(filter((e) => e instanceof NavigationEnd), map((e) => e.urlAfterRedirects)),
    { initialValue: this.router.url },
  );

  protected readonly views = computed(() => {
    const patientId = /^\/pacientes\/([^/?#]+)\/historia(?=[?#]|$)/.exec(this.url())?.[1];
    return this.writes
      .notices()
      .map((notice) => {
        const appointment = notice.write.form === 'appointment';
        const here = !appointment && notice.write.patientId === patientId;
        const text = appointment ? scheduled(notice, this.slot(notice)) : here ? named(notice) : neutral(notice);
        return { notice, here, appointment, tone: TONES[notice.state], text };
      })
      .filter((v) => v.text !== '');
  });
  protected readonly problems = computed(() => this.views().filter((v) => isProblem(v.notice)));
  protected readonly news = computed(() => this.views().filter((v) => !isProblem(v.notice)));

  protected openAppointment(notice: WriteNotice): void {
    // Only once there: the screen being left may keep the user, and the notice is the way to that appointment.
    void this.router.navigate(['/citas', notice.recordId]).then((arrived) => arrived && this.close(notice));
  }

  /** Looking at a cancelled one does not accept the warning. */
  protected openCancelled(notice: WriteNotice): void {
    void this.router.navigate(['/citas', notice.recordId]);
  }

  protected close(notice: WriteNotice): void {
    if (notice.write.form === 'appointment') {
      this.checks.seen(notice.write);
    }
    this.writes.dismiss(notice);
  }

  /** Date and time of an operation brought back from the server, to tell it apart. Never the patient. */
  private slot({ write }: WriteNotice): string {
    const { form, startsAt } = write.context as AppointmentAttempt;
    if (form !== null) {
      return '';
    }
    return new Intl.DateTimeFormat('es-CO', { dateStyle: 'short', timeStyle: 'short', timeZone: this.clinicTz.zone() }).format(new Date(startsAt));
  }

  /** The notice stays: the result is still unknown until the user decides. */
  protected openAgenda(): void {
    void this.router.navigate(['/agenda']);
  }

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

/** A new appointment: never names the patient, because another one may be on screen. */
function scheduled({ state, reason, checked, recordStatus, write }: WriteNotice, slot: string): string {
  const when = slot ? ` (para el ${slot})` : '';
  switch (state) {
    case 'saving':
      return 'Una cita que dejaste guardándose sigue en curso.';
    case 'saved':
      return `Se guardó la cita que dejaste en curso${when}.${since(recordStatus)}`;
    case 'failed':
      return `No se guardó la cita que dejaste en curso. ${reason}`;
    case 'uncertain':
      return checked === 'cancelled'
        ? `La cita que enviaste${when} se creó y después se canceló: no está agendada. Si todavía la necesitas, pulsa «Entendido» y créala de nuevo.`
        : (write.context as AppointmentAttempt).form === null
          ? `Quedó un envío de cita sin terminar${when}.${checkedText(checked, false)}`
          : `No se pudo confirmar si se guardó una cita que enviaste${when}.${checkedText(checked, true)}`;
  }
}

function since(status: string | undefined): string {
  return status === 'REPROGRAMADA' ? ' Después se reprogramó.' : status === 'NO_ASISTIO' ? ' Ahora figura como «No asistió».' : '';
}

function checkedText(checked: WriteNotice['checked'], typed: boolean): string {
  switch (checked) {
    case 'pending':
      return typed
        ? ' El servidor todavía no la ha creado. Puedes reenviarla sin cambios sin duplicarla, o descartar el envío para que no pueda guardarse.'
        : ' El servidor todavía no la ha creado. Descarta el envío para que no pueda guardarse y vuelve a crearla.';
    case 'failed':
      return ' No se pudo consultar el envío: inténtalo de nuevo.';
    default:
      return ' Compruébalo antes de enviar otra para ese paciente.';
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
