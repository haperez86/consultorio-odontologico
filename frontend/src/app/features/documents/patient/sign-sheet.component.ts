import { ChangeDetectionStrategy, Component, computed, input, output, signal } from '@angular/core';
import { SheetComponent } from '../../../shared/ui/sheet.component';
import { SignaturePadComponent } from '../../../shared/ui/signature-pad.component';
import { StickyActionsComponent } from '../../../shared/ui/sticky-actions.component';
import { DecisionInput, ParticipantView, ROLE_LABEL, SignRequest } from '../document.models';
import { SIGNING_STATEMENTS } from './signing-statements';

export interface DecisionQuestion {
  key: string;
  label: string;
}

/**
 * Firma en persona de un participante. El personal confirma la identidad (salvo el profesional, que firma con su sesión),
 * quien firma declara y acepta expresamente, responde cada autorización sin opción por defecto y dibuja su firma.
 */
@Component({
  selector: 'app-sign-sheet',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [SheetComponent, SignaturePadComponent, StickyActionsComponent],
  template: `
    <sn-sheet [heading]="'Firmar: ' + roleLabel()" (closed)="closed.emit()">
      <p>
        <strong>{{ participant().fullName }}</strong>
        @if (participant().documentNumber) {
          <span class="sn-hint"> · {{ participant().documentType }} {{ participant().documentNumber }}</span>
        }
      </p>

      @if (error(); as text) {
        <div class="sn-alert" role="alert">{{ text }}</div>
      }

      @if (!isProfessional()) {
        <label class="stmt">
          <input type="checkbox" [checked]="identityChecked()" (change)="identityChecked.set(!identityChecked())" />
          Verifiqué la identidad de quien firma con su documento.
        </label>
      } @else {
        <p class="sn-hint">Firmas con tu sesión iniciada: no hace falta verificar identidad.</p>
      }

      <label class="stmt">
        <input type="checkbox" [checked]="readComplete()" (change)="readComplete.set(!readComplete())" />
        {{ statements.readComplete }}
      </label>
      <label class="stmt">
        <input type="checkbox" [checked]="accepted()" (change)="accepted.set(!accepted())" />
        {{ statements.expressAcceptance }}
      </label>

      @if (questions().length > 0) {
        <fieldset class="dec">
          <legend>Autorizaciones</legend>
          <p class="sn-hint">Responde cada una de forma explícita; no hay respuesta preseleccionada.</p>
          @for (q of questions(); track q.key) {
            <div class="dec__q" role="radiogroup" [attr.aria-label]="q.label">
              <span>{{ q.label }}</span>
              <label>
                <input type="radio" [name]="'d-' + q.key" [checked]="answers()[q.key] === 'AUTHORIZE'" (change)="answer(q.key, 'AUTHORIZE')" />
                Autorizo
              </label>
              <label>
                <input type="radio" [name]="'d-' + q.key" [checked]="answers()[q.key] === 'DENY'" (change)="answer(q.key, 'DENY')" />
                No autorizo
              </label>
            </div>
          }
        </fieldset>
      }

      @if (isProfessional()) {
        <p class="sn-hint" id="pro-sign-hint">
          Firmas con tu sesión iniciada: el documento mostrará «Firma electrónica autenticada» con la fecha y la hora, y la
          evidencia queda registrada con tu identidad profesional verificada. Si lo deseas, puedes añadir además tu trazo
          manuscrito.
        </p>
      }
      <sn-signature-pad
        [label]="isProfessional() ? 'Trazo manuscrito de ' + participant().fullName + ' (opcional)' : 'Firma de ' + participant().fullName"
        (strokeChange)="stroke.set($event)"
      />

      <sn-sticky-actions>
        <button type="button" class="sn-btn sn-btn--ghost" (click)="closed.emit()">Cancelar</button>
        <button type="button" class="sn-btn sn-btn--gold" [disabled]="!ready() || busy()" (click)="send()">
          {{ busy() ? 'Registrando…' : 'Registrar firma' }}
        </button>
      </sn-sticky-actions>
    </sn-sheet>
  `,
  styles: `
    .dec { border: 1px solid var(--sn-border); border-radius: var(--sn-radius); padding: var(--sn-space-3); margin: var(--sn-space-3) 0; display: grid; gap: var(--sn-space-3); }
    .dec__q { display: grid; gap: var(--sn-space-1); }
    .dec__q label { display: flex; gap: var(--sn-space-2); align-items: center; min-block-size: 2.75rem; }
    .dec__q input { inline-size: 1.25rem; block-size: 1.25rem; }
    .stmt { display: flex; gap: var(--sn-space-2); align-items: flex-start; min-block-size: 2.75rem; margin-block: var(--sn-space-2); }
    .stmt input { flex: none; inline-size: 1.5rem; block-size: 1.5rem; margin-block-start: 0.1rem; }
  `,
})
export class SignSheetComponent {
  readonly participant = input.required<ParticipantView>();
  /** Autorizaciones que este firmante debe responder (vacío si no le corresponden). */
  readonly questions = input<DecisionQuestion[]>([]);
  readonly busy = input(false);
  readonly error = input<string | null>(null);

  readonly submitted = output<SignRequest>();
  readonly closed = output<void>();

  protected readonly statements = SIGNING_STATEMENTS;
  protected readonly identityChecked = signal(false);
  protected readonly readComplete = signal(false);
  protected readonly accepted = signal(false);
  protected readonly answers = signal<Record<string, 'AUTHORIZE' | 'DENY'>>({});
  protected readonly stroke = signal<string | null>(null);

  protected readonly isProfessional = computed(() => ['DENTIST', 'ORTHODONTIST'].includes(this.participant().role));
  protected readonly roleLabel = computed(() => ROLE_LABEL[this.participant().role] ?? this.participant().role);
  protected readonly ready = computed(
    () =>
      (this.isProfessional() || this.identityChecked()) &&
      this.readComplete() &&
      this.accepted() &&
      this.questions().every((q) => this.answers()[q.key] !== undefined) &&
      // The professional signs with the authenticated session (backend method AUTHENTICATED_USER): the stroke is optional.
      (this.isProfessional() || this.stroke() !== null),
  );

  protected answer(key: string, value: 'AUTHORIZE' | 'DENY'): void {
    this.answers.update((a) => ({ ...a, [key]: value }));
  }

  protected send(): void {
    if (!this.ready()) {
      return;
    }
    const decisions: DecisionInput[] = this.questions().map((q) => ({ key: q.key, decision: this.answers()[q.key] }));
    this.submitted.emit({
      identityChecked: this.isProfessional() ? undefined : this.identityChecked(),
      readComplete: true,
      acceptedStatements: ['READ_COMPLETE', 'EXPRESS_ACCEPTANCE'],
      strokePng: this.stroke(),
      decisions,
    });
  }
}
