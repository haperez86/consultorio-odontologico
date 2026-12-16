import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  afterNextRender,
  input,
  output,
  signal,
  viewChild,
} from '@angular/core';

/**
 * Área de trazo para firmar con dedo, lápiz o ratón. Emite el trazo como PNG en base64 (sin prefijo) o `null`
 * cuando está vacío. El trazo es un componente de la evidencia: no prueba por sí solo la validez de la firma.
 *
 * Uso: `<sn-signature-pad label="Firma del paciente" (strokeChange)="stroke.set($event)" />`.
 */
@Component({
  selector: 'sn-signature-pad',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="pad">
      <p class="pad__label" [id]="labelId">{{ label() }}</p>
      <canvas
        #canvas
        class="pad__canvas"
        role="img"
        [attr.aria-labelledby]="labelId"
        [attr.aria-describedby]="hintId"
        (pointerdown)="start($event)"
        (pointermove)="move($event)"
        (pointerup)="end($event)"
        (pointercancel)="end($event)"
        (pointerleave)="end($event)"
      ></canvas>
      <p class="pad__hint" [id]="hintId">
        @if (hasStroke()) {
          Trazo registrado. Puedes borrarlo y repetirlo.
        } @else {
          Dibuja la firma dentro del recuadro con el dedo, el lápiz o el ratón.
        }
      </p>
      <button type="button" class="sn-btn sn-btn--ghost" [disabled]="!hasStroke() || disabled()" (click)="clear()">
        Borrar y repetir
      </button>
    </div>
  `,
  styles: `
    .pad { display: grid; gap: var(--sn-space-2); }
    .pad__label { margin: 0; font-weight: 600; }
    .pad__canvas {
      width: 100%;
      height: 11rem;
      background: var(--sn-white);
      border: 2px dashed var(--sn-border-strong);
      border-radius: var(--sn-radius);
      touch-action: none; /* el trazo no debe desplazar la página */
      cursor: crosshair;
    }
    .pad__hint { margin: 0; color: var(--sn-text-muted); font-size: var(--sn-fs-md); }
  `,
})
export class SignaturePadComponent {
  private static nextId = 0;

  readonly label = input('Firma');
  readonly disabled = input(false);
  /** PNG en base64 sin prefijo, o null si no hay trazo. */
  readonly strokeChange = output<string | null>();

  protected readonly hasStroke = signal(false);
  protected readonly labelId = `sn-pad-label-${SignaturePadComponent.nextId}`;
  protected readonly hintId = `sn-pad-hint-${SignaturePadComponent.nextId++}`;

  private readonly canvas = viewChild.required<ElementRef<HTMLCanvasElement>>('canvas');
  private drawing = false;

  constructor() {
    afterNextRender(() => this.resize());
  }

  /** Ajusta la resolución interna al tamaño en pantalla (nítido en pantallas de alta densidad). */
  private resize(): void {
    const el = this.canvas().nativeElement;
    const ratio = globalThis.devicePixelRatio || 1;
    const rect = el.getBoundingClientRect();
    el.width = Math.max(1, Math.round(rect.width * ratio));
    el.height = Math.max(1, Math.round(rect.height * ratio));
    const ctx = el.getContext('2d');
    if (ctx) {
      ctx.scale(ratio, ratio);
      ctx.lineWidth = 2.5;
      ctx.lineCap = 'round';
      ctx.lineJoin = 'round';
      ctx.strokeStyle = '#090909';
    }
  }

  protected start(event: PointerEvent): void {
    if (this.disabled()) {
      return;
    }
    const el = this.canvas().nativeElement;
    el.setPointerCapture?.(event.pointerId);
    this.drawing = true;
    const ctx = el.getContext('2d');
    const { x, y } = this.point(event);
    ctx?.beginPath();
    ctx?.moveTo(x, y);
    // Un toque sin movimiento deja un punto.
    ctx?.lineTo(x + 0.01, y + 0.01);
    ctx?.stroke();
    event.preventDefault();
  }

  protected move(event: PointerEvent): void {
    if (!this.drawing) {
      return;
    }
    const ctx = this.canvas().nativeElement.getContext('2d');
    const { x, y } = this.point(event);
    ctx?.lineTo(x, y);
    ctx?.stroke();
    event.preventDefault();
  }

  protected end(event: PointerEvent): void {
    if (!this.drawing) {
      return;
    }
    this.drawing = false;
    this.canvas().nativeElement.releasePointerCapture?.(event.pointerId);
    this.hasStroke.set(true);
    this.strokeChange.emit(this.export());
  }

  protected clear(): void {
    const el = this.canvas().nativeElement;
    const ctx = el.getContext('2d');
    ctx?.save();
    ctx?.setTransform(1, 0, 0, 1, 0, 0);
    ctx?.clearRect(0, 0, el.width, el.height);
    ctx?.restore();
    this.hasStroke.set(false);
    this.strokeChange.emit(null);
  }

  private point(event: PointerEvent): { x: number; y: number } {
    const rect = this.canvas().nativeElement.getBoundingClientRect();
    return { x: event.clientX - rect.left, y: event.clientY - rect.top };
  }

  private export(): string | null {
    const url = this.canvas().nativeElement.toDataURL('image/png');
    const comma = url.indexOf(',');
    return comma >= 0 ? url.slice(comma + 1) : null;
  }
}
