import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';
import { IconComponent } from './icon.component';

export type BadgeTone = 'ok' | 'warn' | 'danger' | 'muted';

const ICONS: Record<BadgeTone, string> = { ok: 'check', warn: 'alert', danger: 'x', muted: 'dot' };

/**
 * Insignia de estado con icono + texto (nunca solo color).
 * Uso: `<sn-status-badge tone="ok" label="Activo" />`. T4 la reutiliza para estados de cita.
 */
@Component({
  selector: 'sn-status-badge',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [IconComponent],
  template: `<sn-icon [name]="icon()" /><span>{{ label() }}</span>`,
  styles: `
    :host {
      display: inline-flex;
      align-items: center;
      gap: var(--sn-space-1);
      padding: 0.125rem var(--sn-space-2);
      max-width: 100%; /* en columnas angostas el texto baja de línea en vez de desbordar */
      border-radius: 999px;
      border: 1px solid color-mix(in srgb, currentColor 30%, transparent);
      font-size: var(--sn-fs-sm);
      font-weight: 600;
      line-height: 1.25;
      overflow-wrap: normal; /* solo baja de línea en espacios, nunca a mitad de palabra */
    }
    :host(.tone-ok) { color: var(--sn-ok); background: var(--sn-ok-bg); }
    :host(.tone-warn) { color: var(--sn-warn); background: var(--sn-warn-bg); }
    :host(.tone-danger) { color: var(--sn-danger); background: var(--sn-danger-bg); }
    :host(.tone-muted) { color: var(--sn-text-muted); background: var(--sn-surface-2); }
  `,
  host: { '[class]': '"tone-" + tone()' },
})
export class StatusBadgeComponent {
  readonly label = input.required<string>();
  readonly tone = input<BadgeTone>('muted');
  protected readonly icon = computed(() => ICONS[this.tone()]);
}
