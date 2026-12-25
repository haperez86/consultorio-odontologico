import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';

/** Trazos (viewBox 24x24) de los iconos disponibles. Decorativos: el texto siempre acompaña. */
const PATHS: Record<string, string> = {
  home: 'M3 11l9-8 9 8M5 10v10h14V10M10 20v-6h4v6',
  calendar: 'M4 6h16v14H4zM4 10h16M8 3v4M16 3v4',
  users: 'M9 11a3 3 0 100-6 3 3 0 000 6zM3 20c0-3.3 2.7-6 6-6s6 2.7 6 6M17 11a2.5 2.5 0 100-5M18 14c2 .5 3 2.5 3 5',
  tag: 'M3 12V4h8l9 9-8 8-9-9zM8 8h.01',
  file: 'M6 3h8l4 4v14H6zM14 3v4h4M9 12h6M9 16h6',
  more: 'M5 11a1 1 0 100 2 1 1 0 000-2zM12 11a1 1 0 100 2 1 1 0 000-2zM19 11a1 1 0 100 2 1 1 0 000-2z',
  check: 'M5 12l4 4 10-10',
  alert: 'M12 4l9 16H3zM12 10v4M12 17h.01',
  x: 'M6 6l12 12M18 6L6 18',
  wallet: 'M3 7h16a2 2 0 012 2v9a2 2 0 01-2 2H5a2 2 0 01-2-2V7zM3 7l2-3h12M16 14h.01',
  flask: 'M9 3h6M10 3v6l-5 9a2 2 0 002 3h10a2 2 0 002-3l-5-9V3M8 15h8',
  chart: 'M4 20V10M10 20V4M16 20v-8M22 20H2',
  clipboard: 'M9 4h6v3H9zM7 5H5v16h14V5h-2M9 12h6M9 16h4',
  sliders: 'M4 7h10M18 7h2M4 17h2M10 17h10M14 5v4M8 15v4',
  dot: 'M12 9a3 3 0 100 6 3 3 0 000-6z',
  plus: 'M12 5v14M5 12h14',
  search: 'M11 4a7 7 0 100 14 7 7 0 000-14zM21 21l-5-5',
  lock: 'M6 11h12v9H6zM8 11V8a4 4 0 118 0v3',
  logout: 'M10 4H5v16h5M15 8l4 4-4 4M19 12H9',
  clock: 'M12 3a9 9 0 100 18 9 9 0 000-18zM12 7v5l3 2',
  user: 'M12 12a4 4 0 100-8 4 4 0 000 8zM4 21c0-4 3.6-7 8-7s8 3 8 7',
  'user-x': 'M9 12a4 4 0 100-8 4 4 0 000 8zM2 21c0-4 3.1-7 7-7s7 3 7 7M17 8l5 5M22 8l-5 5',
  activity: 'M3 12h4l3-8 4 16 3-8h4',
  'check-double': 'M2 12l4 4 9-10M11 15l1 1 10-10',
  repeat: 'M4 9h14l-4-4M20 15H6l4 4',
  info: 'M12 3a9 9 0 100 18 9 9 0 000-18zM12 11v5M12 8h.01',
  filter: 'M4 6h16M7 12h10M10 18h4',
  'id-card': 'M3 5h18v14H3zM9 12a2 2 0 100-4 2 2 0 000 4zM6 16c.4-1.6 1.6-2.4 3-2.4s2.6.8 3 2.4M15 10h3M15 14h3',
  message: 'M4 5h16v11H11l-5 4v-4H4zM8 9h8M8 12h5',
  empty: 'M4 13l3-8h10l3 8v6H4zM4 13h5l1 2h4l1-2h5',
  'arrow-left': 'M19 12H5M11 6l-6 6 6 6',
  'arrow-right': 'M5 12h14M13 6l6 6-6 6',
  'chevron-left': 'M15 5l-7 7 7 7',
  'chevron-right': 'M9 5l7 7-7 7',
  'chevron-up': 'M5 15l7-7 7 7',
};

/** Icono SVG decorativo: `<sn-icon name="home" />`. Hereda el color del texto. */
@Component({
  selector: 'sn-icon',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <svg
      viewBox="0 0 24 24"
      width="1.25em"
      height="1.25em"
      fill="none"
      stroke="currentColor"
      stroke-width="2"
      stroke-linecap="round"
      stroke-linejoin="round"
      aria-hidden="true"
      focusable="false"
    >
      <path [attr.d]="path()" />
    </svg>
  `,
  styles: `
    :host {
      display: inline-flex;
      flex-shrink: 0;
      vertical-align: -0.25em; /* centrado cuando va dentro de una línea de texto */
    }
  `,
})
export class IconComponent {
  readonly name = input.required<string>();
  protected readonly path = computed(() => PATHS[this.name()] ?? PATHS['dot']);
}
