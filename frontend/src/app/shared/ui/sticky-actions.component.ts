import { ChangeDetectionStrategy, Component, input } from '@angular/core';

/**
 * Barra de acciones del formulario: pegajosa al pie en móvil (zona del pulgar),
 * alineada a la derecha en escritorio. Uso: `<sn-sticky-actions>` + botones dentro;
 * el botón principal va al final. Con `inline`, en móvil los botones comparten la línea.
 */
@Component({
  selector: 'sn-sticky-actions',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `<ng-content />`,
  styles: `
    :host {
      position: sticky;
      bottom: var(--sn-sticky-offset, 0px);
      z-index: 5;
      display: flex;
      flex-direction: column-reverse;
      gap: var(--sn-space-2);
      padding: var(--sn-space-3) 0 calc(var(--sn-space-3) + env(safe-area-inset-bottom, 0px));
      background: var(--sn-white);
      border-top: 1px solid var(--sn-border);
      margin-top: var(--sn-space-4);
    }
    :host ::ng-deep .sn-btn { width: 100%; }
    :host(.inline) { flex-direction: row; }
    :host(.inline) ::ng-deep .sn-btn { flex: 1 1 auto; width: auto; }
    @media (min-width: 768px) {
      :host {
        position: static;
        flex-direction: row;
        justify-content: flex-end;
        border-top: 0;
        background: transparent;
        padding-bottom: 0;
      }
      :host ::ng-deep .sn-btn, :host(.inline) ::ng-deep .sn-btn { flex: none; width: auto; }
    }
  `,
  host: { '[class.inline]': 'inline()' },
})
export class StickyActionsComponent {
  readonly inline = input(false);
}
