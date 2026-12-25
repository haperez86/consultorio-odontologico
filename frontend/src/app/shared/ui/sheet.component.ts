import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  OnDestroy,
  OnInit,
  inject,
  input,
  output,
} from '@angular/core';
import { IconComponent } from './icon.component';

const FOCUSABLE =
  'a[href], button:not([disabled]), input:not([disabled]), select:not([disabled]), textarea:not([disabled]), [tabindex]:not([tabindex="-1"])';
let nextId = 0;

/**
 * Hoja/diálogo responsive: pantalla completa deslizable desde abajo en móvil,
 * diálogo centrado desde tablet. role=dialog + aria-modal, foco atrapado, Escape y fondo cierran.
 * El padre la monta con `@if` y escucha `(closed)`:
 *   @if (open()) { <sn-sheet heading="Título" (closed)="open.set(false)"> ...contenido... </sn-sheet> }
 * Dentro se puede usar `<sn-sticky-actions>` para los botones.
 */
@Component({
  selector: 'sn-sheet',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [IconComponent],
  template: `
    <div class="backdrop" (click)="closed.emit()" aria-hidden="true"></div>
    <div
      class="sheet"
      [class.sheet--compact]="compact()"
      [class.sheet--wide]="wide()"
      role="dialog"
      aria-modal="true"
      [attr.aria-labelledby]="titleId"
      (keydown)="onKeydown($event)"
    >
      <header class="sheet__head">
        <h2 [id]="titleId" class="sheet__title">{{ heading() }}</h2>
        <button type="button" class="sheet__close" (click)="closed.emit()" aria-label="Cerrar">
          <sn-icon name="x" />
        </button>
      </header>
      <div class="sheet__body"><ng-content /></div>
    </div>
  `,
  styles: `
    :host { --sn-sticky-offset: 0px; position: fixed; inset: 0; z-index: 50; display: flex; align-items: flex-end; justify-content: center; }
    .backdrop { position: absolute; inset: 0; background: rgb(20 17 13 / 0.6); }
    .sheet {
      position: relative; display: flex; flex-direction: column; width: 100%;
      max-height: 100dvh; height: 100dvh; background: var(--sn-white); color: var(--sn-text);
      animation: slide-up 0.18s ease-out;
    }
    .sheet--compact { height: auto; border-radius: var(--sn-radius-lg) var(--sn-radius-lg) 0 0; overflow: hidden; }
    .sheet__head {
      display: flex; align-items: center; justify-content: space-between; gap: var(--sn-space-2);
      padding: var(--sn-space-2) var(--sn-space-2) var(--sn-space-2) var(--sn-space-5); background: var(--sn-white); color: var(--sn-text);
      border-top: 3px solid var(--sn-gold); border-bottom: 1px solid var(--sn-border);
    }
    .sheet__title { margin: 0; font-size: var(--sn-fs-lg); font-weight: 600; color: var(--sn-text); }
    .sheet__close {
      min-width: var(--sn-control-h); min-height: var(--sn-control-h); font: inherit; font-size: var(--sn-fs-xl); line-height: 1; color: var(--sn-text);
      background: transparent; border: 1px solid transparent; border-radius: var(--sn-radius); cursor: pointer;
    }
    .sheet__close:hover { background: var(--sn-surface-2); border-color: var(--sn-border); }
    .sheet__body { overflow-y: auto; padding: var(--sn-space-5); padding-bottom: calc(var(--sn-space-5) + env(safe-area-inset-bottom, 0px)); font-size: var(--sn-fs-base); }
    .sheet--wide .sheet__body { display: flex; flex: 1; min-height: 0; padding: 0; }
    @keyframes slide-up { from { transform: translateY(2rem); opacity: 0.6; } to { transform: none; opacity: 1; } }
    @media (prefers-reduced-motion: reduce) { .sheet { animation: none; } }
    @media (min-width: 768px) {
      :host { align-items: center; }
      .sheet { width: min(36rem, calc(100vw - 2rem)); height: auto; max-height: calc(100dvh - 3rem); border-radius: var(--sn-radius-lg); overflow: hidden; box-shadow: var(--sn-shadow-md); }
      .sheet--wide { width: min(72rem, calc(100vw - 2rem)); height: calc(100dvh - 3rem); }
    }
  `,
})
export class SheetComponent implements OnInit, OnDestroy {
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private previouslyFocused: HTMLElement | null = null;

  readonly heading = input.required<string>();
  /** En móvil ocupa solo lo necesario, desde abajo. Para confirmaciones breves. */
  readonly compact = input(false);
  /** Ocupa casi toda la pantalla y sin márgenes interiores. Para visores de documentos. */
  readonly wide = input(false);
  readonly closed = output<void>();
  protected readonly titleId = `sn-sheet-title-${nextId++}`;

  ngOnInit(): void {
    this.previouslyFocused = document.activeElement as HTMLElement | null;
    // Tras el primer render: primer campo del formulario, o el botón de cerrar.
    queueMicrotask(() => {
      const root = this.host.nativeElement;
      const target =
        root.querySelector<HTMLElement>('.sheet__body input, .sheet__body select, .sheet__body textarea') ??
        root.querySelector<HTMLElement>('.sheet__close');
      target?.focus();
    });
  }

  ngOnDestroy(): void {
    this.previouslyFocused?.focus?.();
  }

  protected onKeydown(event: KeyboardEvent): void {
    if (event.key === 'Escape') {
      event.stopPropagation();
      this.closed.emit();
      return;
    }
    if (event.key !== 'Tab') {
      return;
    }
    const items = Array.from(this.host.nativeElement.querySelectorAll<HTMLElement>(FOCUSABLE));
    if (items.length === 0) {
      return;
    }
    const first = items[0];
    const last = items[items.length - 1];
    const active = document.activeElement;
    if (event.shiftKey && active === first) {
      event.preventDefault();
      last.focus();
    } else if (!event.shiftKey && active === last) {
      event.preventDefault();
      first.focus();
    }
  }
}
