import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';
import { RouterLink } from '@angular/router';
import { BrandingService } from '../../core/branding/branding.service';

/**
 * Marca visible del consultorio: el logo oficial, UNA sola vez. El archivo ya contiene el nombre
 * "Salud & Estética Dental", así que no se agrega un título de texto al lado: el nombre accesible
 * viaja en `alt` / `aria-label` y sale de BrandingService. "Sonrisa" es un nombre técnico interno.
 *
 * Uso: `<sn-brand />` (login) o `<sn-brand [link]="true" />` (navegación: enlaza al panel).
 * El ancho se controla desde el contenedor con `--sn-brand-logo` (nunca por encima del ancho
 * nativo del archivo mientras sea raster: 208 px). Mantiene la proporción original 208:178.
 */
@Component({
  selector: 'sn-brand',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [RouterLink],
  template: `
    @if (link()) {
      <a class="brand" routerLink="/" [attr.aria-label]="name() + ', ir al panel'">
        <img class="brand__logo" [src]="src" alt="" width="208" height="178" />
      </a>
    } @else {
      <img class="brand__logo" [src]="src" [alt]="name()" width="208" height="178" />
    }
  `,
  styles: `
    :host {
      display: block;
      width: var(--sn-brand-logo, 10rem);
      max-width: 100%;
    }
    .brand {
      display: block;
      border-radius: 0.5rem;
    }
    .brand__logo {
      display: block;
      width: 100%;
      height: auto;
      aspect-ratio: 208 / 178;
      object-fit: contain;
      object-position: center;
      background: var(--sn-logo-bg);
      /*
       * El recorte provisional trae una leve bruma de fondo en los márgenes. Se difumina SOLO el borde
       * (5 % laterales, 6 % arriba, 3 % abajo; el rótulo queda a >7 %) para fundirlo con el fondo negro.
       * No altera el dibujo del logo. Con el archivo definitivo transparente se puede quitar.
       */
      -webkit-mask-image:
        linear-gradient(to right, transparent, #000 5%, #000 95%, transparent),
        linear-gradient(to bottom, transparent, #000 6%, #000 97%, transparent);
      -webkit-mask-composite: source-in;
      mask-image:
        linear-gradient(to right, transparent, #000 5%, #000 95%, transparent),
        linear-gradient(to bottom, transparent, #000 6%, #000 97%, transparent);
      mask-composite: intersect;
    }
    a.brand:focus-visible {
      outline: 3px solid var(--sn-focus);
      outline-offset: 3px;
    }
  `,
})
export class BrandComponent {
  readonly link = input(false);
  protected readonly src = '/brand/logo-salud-estetica-dental.png';

  private readonly branding = inject(BrandingService);
  protected readonly name = computed(() => this.branding.clinicName());
}
