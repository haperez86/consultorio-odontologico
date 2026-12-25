import { ChangeDetectionStrategy, Component } from '@angular/core';
import { RouterLink } from '@angular/router';

@Component({
  selector: 'app-not-found-page',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [RouterLink],
  template: `
    <main class="wrap">
      <section class="sn-card" aria-labelledby="notfound-title">
        <h1 id="notfound-title">Página no encontrada</h1>
        <p>La dirección que buscas no existe o fue movida.</p>
        <a class="sn-btn sn-btn--gold" routerLink="/">Ir al inicio</a>
      </section>
    </main>
  `,
  styles: `
    .wrap {
      max-width: 32rem;
      margin: 0 auto;
      padding: 2rem 1rem;
    }
  `,
})
export class NotFoundPage {}
