import { ChangeDetectionStrategy, Component, ElementRef, booleanAttribute, inject, input, output } from '@angular/core';

export interface TabItem {
  id: string;
  label: string;
}

/**
 * Pestañas con subrayado: cambian de sección dentro de la pantalla (los botones ejecutan acciones).
 * Flechas, Inicio y Fin mueven la selección; con `manual` solo mueven el foco, para secciones que consultan datos al abrirse.
 * Si no caben se desplazan; con `wrap` pasan a otra fila y todas quedan a la vista. El contenido va en un elemento con
 * `role="tabpanel"`, `id="panel-<id>"` y `aria-labelledby="tab-<id>"`.
 */
@Component({
  selector: 'sn-tabs',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="tabs" [class.tabs--wrap]="wrap()" role="tablist" [attr.aria-label]="label()">
      @for (t of tabs(); track t.id; let i = $index) {
        <button
          type="button"
          role="tab"
          class="tab"
          [id]="'tab-' + t.id"
          [attr.aria-selected]="t.id === active()"
          [attr.aria-controls]="t.id === active() ? 'panel-' + t.id : null"
          [attr.tabindex]="t.id === active() ? 0 : -1"
          (click)="activeChange.emit(t.id)"
          (keydown)="onKey($event, i)"
        >{{ t.label }}</button>
      }
    </div>
  `,
  styles: `
    :host { display: block; min-width: 0; margin-bottom: var(--sn-space-4); }
    .tabs { display: flex; overflow-x: auto; border-bottom: 1px solid var(--sn-border-strong); }
    .tabs--wrap { flex-wrap: wrap; }
    .tabs--wrap .tab { padding-inline: var(--sn-space-3); }
    .tab {
      flex: none; min-width: 44px; min-height: 44px; padding: var(--sn-space-2) var(--sn-space-4);
      font: inherit; font-weight: 500; color: var(--sn-text-muted); white-space: nowrap;
      background: transparent; border: 0; border-bottom: 3px solid transparent; cursor: pointer;
    }
    .tab:hover { color: var(--sn-text); background: var(--sn-gold-soft); }
    .tab[aria-selected='true'] { color: var(--sn-text); font-weight: 700; border-bottom-color: var(--sn-gold-dark); }
    .tab:focus-visible { outline-offset: -3px; }
  `,
})
export class TabsComponent {
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);

  readonly tabs = input.required<readonly TabItem[]>();
  readonly active = input.required<string>();
  /** Nombre accesible del conjunto de pestañas. */
  readonly label = input.required<string>();
  readonly wrap = input(false, { transform: booleanAttribute });
  readonly manual = input(false, { transform: booleanAttribute });
  readonly activeChange = output<string>();

  protected onKey(event: KeyboardEvent, index: number): void {
    const last = this.tabs().length - 1;
    const target = {
      ArrowRight: index === last ? 0 : index + 1,
      ArrowLeft: index === 0 ? last : index - 1,
      Home: 0,
      End: last,
    }[event.key];
    if (target === undefined) {
      return;
    }
    event.preventDefault();
    if (!this.manual()) {
      this.activeChange.emit(this.tabs()[target].id);
    }
    this.host.nativeElement.querySelectorAll<HTMLElement>('[role="tab"]')[target]?.focus();
  }
}
