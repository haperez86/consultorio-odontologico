import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';
import { IconComponent } from './icon.component';

/** Tonos generales y, desde `pending`, los propios del estado de una cita. Colores: `.tone-*` en styles.scss. */
export type BadgeTone =
  | 'info'
  | 'ok'
  | 'warn'
  | 'danger'
  | 'muted'
  | 'pending'
  | 'scheduled'
  | 'reception'
  | 'attending'
  | 'done'
  | 'moved'
  | 'absent';

/** Icono de cada tono: el estado nunca depende solo del color. */
export const TONE_ICONS: Record<BadgeTone, string> = {
  info: 'info',
  ok: 'check',
  warn: 'alert',
  danger: 'x',
  muted: 'dot',
  pending: 'clock',
  scheduled: 'calendar',
  reception: 'user',
  attending: 'activity',
  done: 'check-double',
  moved: 'repeat',
  absent: 'user-x',
};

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
      color: var(--tone-fg);
      background: var(--tone-bg);
      border: 1px var(--tone-border, solid) color-mix(in srgb, var(--tone-line) 45%, transparent);
      font-size: var(--sn-fs-sm);
      font-weight: 600;
      line-height: 1.25;
      overflow-wrap: normal; /* solo baja de línea en espacios, nunca a mitad de palabra */
    }
  `,
  host: { '[class]': '"tone-" + tone()' },
})
export class StatusBadgeComponent {
  readonly label = input.required<string>();
  readonly tone = input<BadgeTone>('muted');
  protected readonly icon = computed(() => TONE_ICONS[this.tone()]);
}
