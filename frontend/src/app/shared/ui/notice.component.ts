import { ChangeDetectionStrategy, Component, input } from '@angular/core';

export type NoticeTone = 'info' | 'ok' | 'warn' | 'danger';

/**
 * Aviso común: icono según el tono, texto y, si hay algo que hacer, una acción a la derecha.
 * El aspecto (`.sn-notice--*`) está en styles.scss y lo comparten los avisos de solo texto.
 *   <sn-notice tone="warn"><p>Falta un dato.</p><a snAction class="sn-btn sn-btn--ghost" ...>Completar</a></sn-notice>
 * Quien lo usa decide el `role` (status, alert o region) según cómo aparece el aviso.
 */
@Component({
  selector: 'sn-notice',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="text"><ng-content /></div>
    <ng-content select="[snAction]" />
  `,
  styles: `
    :host { display: flex; flex-wrap: wrap; align-items: center; gap: var(--sn-space-2) var(--sn-space-4); }
    .text { flex: 1 1 14rem; min-width: 0; }
  `,
  host: { '[class]': '"sn-notice sn-notice--" + tone()' },
})
export class NoticeComponent {
  readonly tone = input<NoticeTone>('info');
}
