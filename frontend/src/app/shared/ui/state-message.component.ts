import { ChangeDetectionStrategy, Component, input, output } from '@angular/core';
import { IconComponent } from './icon.component';

/**
 * Estado de carga, vacío o error de una lista/pantalla.
 * Uso: `<sn-state kind="error" message="..." (retry)="reload()" />`.
 * Vacío: `message` dice qué falta, `reason` por qué, y un botón o enlace con `snAction` ofrece el siguiente paso.
 * `loading` usa role=status; `error` usa role=alert y muestra "Reintentar" si hay un handler.
 */
@Component({
  selector: 'sn-state',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [IconComponent],
  template: `
    <div class="state" [class.state--error]="kind() === 'error'" [class.state--empty]="kind() === 'empty'" [attr.role]="kind() === 'error' ? 'alert' : 'status'">
      <p class="state__text">
        @switch (kind()) {
          @case ('loading') { <sn-icon name="clock" /> }
          @case ('error') { <sn-icon name="alert" /> }
          @default { <sn-icon name="empty" /> }
        }
        {{ message() }}
      </p>
      @if (kind() === 'empty') {
        @if (reason(); as text) { <p class="state__reason">{{ text }}</p> }
        <ng-content select="[snAction]" />
      }
      @if (kind() === 'error') {
        <button type="button" class="sn-btn sn-btn--ghost" (click)="retry.emit()">Reintentar</button>
      }
    </div>
  `,
  styles: `
    .state {
      padding: var(--sn-space-8) var(--sn-space-4);
      font-size: var(--sn-fs-base);
      color: var(--sn-text-muted);
      text-align: center;
      background: var(--sn-white);
      border: 1px dashed var(--sn-border);
      border-radius: var(--sn-radius-lg);
    }
    .state--error { border-color: var(--sn-danger); color: var(--sn-danger); background: var(--sn-danger-bg); border-style: solid; }
    .state__text { margin: 0 0 var(--sn-space-2); }
    .state--empty .state__text { font-weight: 600; color: var(--sn-text); }
    .state__reason { max-width: 60ch; margin: 0 auto var(--sn-space-3); font-size: var(--sn-fs-md); }
  `,
})
export class StateMessageComponent {
  readonly kind = input.required<'loading' | 'empty' | 'error'>();
  readonly message = input.required<string>();
  /** Solo `empty`: por qué no hay datos o qué se puede hacer. */
  readonly reason = input<string | null>(null);
  readonly retry = output<void>();
}
