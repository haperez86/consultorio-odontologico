import { ChangeDetectionStrategy, Component } from '@angular/core';
import { RouterLink } from '@angular/router';

@Component({
  selector: 'app-no-access-page',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [RouterLink],
  template: `
    <section class="sn-card" aria-labelledby="noaccess-title">
      <h1 id="noaccess-title">Sin acceso</h1>
      <p>No tienes permiso para ver esta sección. Si crees que es un error, consulta con el administrador del consultorio.</p>
      <a class="sn-btn sn-btn--gold" routerLink="/">Volver al panel</a>
    </section>
  `,
})
export class NoAccessPage {}
