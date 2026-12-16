import { ChangeDetectionStrategy, Component, input, output } from '@angular/core';

/**
 * Estado de carga, vacío o error de una lista/pantalla.
 * Uso: `<sn-state kind="error" message="..." (retry)="reload()" />`.
 * `loading` usa role=status; `error` usa role=alert y muestra "Reintentar" si hay un handler.
 */
@Component({
  selector: 'sn-state',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="state" [class.state--error]="kind() === 'error'" [attr.role]="kind() === 'error' ? 'alert' : 'status'">
      <p class="state__text">
        @switch (kind()) {
          @case ('loading') { <span aria-hidden="true">⏳</span> }
          @case ('error') { <span aria-hidden="true">⚠</span> }
          @default { <span aria-hidden="true">∅</span> }
        }
        {{ message() }}
      </p>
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
  `,
})
export class StateMessageComponent {
  readonly kind = input.required<'loading' | 'empty' | 'error'>();
  readonly message = input.required<string>();
  readonly retry = output<void>();
}
