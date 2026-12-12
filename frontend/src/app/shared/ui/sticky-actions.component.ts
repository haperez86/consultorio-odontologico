import { ChangeDetectionStrategy, Component } from '@angular/core';

/**
 * Barra de acciones del formulario: pegajosa al pie en móvil (zona del pulgar),
 * alineada a la derecha en escritorio. Uso: `<sn-sticky-actions>` + botones dentro;
 * el botón principal va al final.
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
      gap: 0.5rem;
      padding: 0.75rem 0 calc(0.75rem + env(safe-area-inset-bottom, 0px));
      background: var(--sn-white);
      border-top: 1px solid var(--sn-border);
      margin-top: 1rem;
    }
    :host ::ng-deep .sn-btn { width: 100%; }
    @media (min-width: 768px) {
      :host {
        position: static;
        flex-direction: row;
        justify-content: flex-end;
        border-top: 0;
        padding-bottom: 0;
      }
      :host ::ng-deep .sn-btn { width: auto; }
    }
  `,
})
export class StickyActionsComponent {}
