import { NgTemplateOutlet } from '@angular/common';
import { ChangeDetectionStrategy, Component, DestroyRef, TemplateRef, contentChild, inject, input, signal } from '@angular/core';
import { IconComponent } from './icon.component';
import { SheetComponent } from './sheet.component';
import { StickyActionsComponent } from './sticky-actions.component';

/**
 * Barra de filtros. Desde tablet los filtros van en línea; en móvil quedan tras «Filtros (n)», que abre una hoja.
 *   <sn-filter-bar [activeCount]="n()">
 *     <div class="sn-field sn-field--grow"> búsqueda, siempre visible </div>
 *     <ng-template #filters> ...campos... </ng-template>
 *   </sn-filter-bar>
 * La plantilla se crea de nuevo al abrir la hoja: los valores deben vivir en la pantalla (señales o formulario).
 * Con `live` los filtros se aplican al cambiar y la hoja ofrece «Ver resultados»; sin él, la pantalla
 * aporta sus botones y llama a `close()` al aplicar.
 */
@Component({
  selector: 'sn-filter-bar',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [NgTemplateOutlet, IconComponent, SheetComponent, StickyActionsComponent],
  template: `
    <div class="sn-toolbar" [class.sn-toolbar--plain]="plain()" [class.wrap]="wrap()">
      <ng-content />
      @if (compact()) {
        <button type="button" class="sn-btn sn-btn--ghost" aria-haspopup="dialog" [attr.aria-expanded]="open()" (click)="open.set(true)">
          <sn-icon name="filter" /> Filtros{{ activeCount() > 0 ? ' (' + activeCount() + ')' : '' }}
          @if (activeCount() > 0) { <span class="sn-visually-hidden">activos</span> }
        </button>
      } @else {
        <ng-container [ngTemplateOutlet]="filters()" />
      }
    </div>
    @if (compact() && open()) {
      <sn-sheet heading="Filtros" (closed)="close()">
        <ng-container [ngTemplateOutlet]="filters()" />
        @if (live()) {
          <sn-sticky-actions>
            <button type="button" class="sn-btn sn-btn--gold" (click)="close()">Ver resultados</button>
          </sn-sticky-actions>
        }
      </sn-sheet>
    }
  `,
  styles: `
    :host { display: block; }
    .wrap { flex-flow: row wrap; align-items: flex-end; }
  `,
})
export class FilterBarComponent {
  /** Filtros aplicados que difieren de los valores iniciales. */
  readonly activeCount = input(0);
  readonly live = input(false);
  /** Sin recuadro propio, para integrarla en otra barra. */
  readonly plain = input(false);
  /** En móvil, «Filtros» comparte línea con lo último que aporta la pantalla (por ejemplo, el resumen) y no la ocupa entera. */
  readonly wrap = input(false);
  protected readonly filters = contentChild.required<TemplateRef<unknown>>('filters');
  protected readonly compact = signal(false);
  protected readonly open = signal(false);

  constructor() {
    const media = typeof matchMedia === 'function' ? matchMedia('(max-width: 767px)') : null;
    if (media) {
      const update = () => this.compact.set(media.matches);
      update();
      media.addEventListener('change', update);
      inject(DestroyRef).onDestroy(() => media.removeEventListener('change', update));
    }
  }

  close(): void {
    this.open.set(false);
  }
}
