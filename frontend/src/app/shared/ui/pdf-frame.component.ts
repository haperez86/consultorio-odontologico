import { ChangeDetectionStrategy, Component, OnDestroy, effect, inject, input, signal, untracked } from '@angular/core';
import { DomSanitizer, SafeResourceUrl } from '@angular/platform-browser';

/** Falso solo cuando el navegador declara que no puede mostrar un PDF dentro de la página (p. ej. Chrome en Android). */
export function canShowPdf(): boolean {
  return navigator.pdfViewerEnabled !== false;
}

/**
 * Muestra un PDF clínico dentro de la aplicación. Vive en la página: el bloqueo de sesión lo desmonta con el resto de la
 * interfaz y ahí se revoca su URL temporal. No abrir estos archivos con `window.open` ni `target="_blank"`: esa
 * pestaña no ejecuta la aplicación y seguiría mostrando el documento con la sesión cerrada.
 * El contenido proyectado es la alternativa para navegadores que no muestran PDF dentro de la página.
 */
@Component({
  selector: 'sn-pdf-frame',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @if (!supported) {
      <div class="fallback">
        <p>Este navegador no puede mostrar el PDF dentro de la aplicación.</p>
        <ng-content />
      </div>
    } @else if (src(); as url) {
      <iframe [src]="url" [title]="label()"></iframe>
    }
  `,
  styles: `
    :host { display: flex; flex: 1; min-width: 0; min-height: 0; }
    iframe { display: block; width: 100%; height: 100%; border: 0; }
    .fallback { padding: var(--sn-space-5); }
    .fallback p { margin: 0 0 var(--sn-space-3); }
  `,
})
export class PdfFrameComponent implements OnDestroy {
  private readonly sanitizer = inject(DomSanitizer);

  readonly blob = input.required<Blob>();
  /** Nombre accesible del visor. */
  readonly label = input.required<string>();

  protected readonly supported = canShowPdf();
  protected readonly src = signal<SafeResourceUrl | null>(null);
  private url: string | null = null;

  constructor() {
    effect(() => {
      const blob = this.blob();
      untracked(() => {
        this.release();
        if (this.supported) {
          // Tipo fijo: el navegador solo puede tratarlo como PDF, nunca como una página con acceso a la aplicación.
          this.url = URL.createObjectURL(new Blob([blob], { type: 'application/pdf' }));
          // Solo se confía en esta URL creada aquí; ninguna del servidor evita el saneamiento.
          this.src.set(this.sanitizer.bypassSecurityTrustResourceUrl(this.url));
        }
      });
    });
  }

  ngOnDestroy(): void {
    this.release();
  }

  private release(): void {
    if (this.url) {
      URL.revokeObjectURL(this.url);
      this.url = null;
    }
    this.src.set(null);
  }
}
