import { ChangeDetectionStrategy, Component, input, output } from '@angular/core';

/** Paginación anterior/siguiente (página base 0). Uso: `<sn-pager [page]="p" [totalPages]="n" (pageChange)="go($event)" />`. */
@Component({
  selector: 'sn-pager',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <nav class="sn-pager" aria-label="Paginación">
      <button type="button" class="sn-btn sn-btn--ghost" [disabled]="page() <= 0" (click)="pageChange.emit(page() - 1)">Anterior</button>
      <span aria-live="polite">Página {{ page() + 1 }} de {{ totalPages() }}</span>
      <button type="button" class="sn-btn sn-btn--ghost" [disabled]="page() + 1 >= totalPages()" (click)="pageChange.emit(page() + 1)">Siguiente</button>
    </nav>
  `,
})
export class PagerComponent {
  readonly page = input.required<number>();
  readonly totalPages = input.required<number>();
  readonly pageChange = output<number>();
}
