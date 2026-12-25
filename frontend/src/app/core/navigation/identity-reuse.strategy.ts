import { Injectable } from '@angular/core';
import { ActivatedRouteSnapshot, BaseRouteReuseStrategy } from '@angular/router';

/**
 * Marca (`data: BY_IDENTITY`) las rutas cuya pantalla pertenece al `:id` de la dirección: un paciente, una orden o un
 * laboratorio.
 */
export const BY_IDENTITY = { byIdentity: true } as const;

/**
 * El enrutador conserva la pantalla cuando solo cambia un parámetro. En una ruta marcada eso dejaría a la vista los datos,
 * los formularios y los diálogos del `:id` anterior, así que la pantalla se cierra y se crea otra.
 * Con el mismo `:id` (parámetros de consulta, otra sección) y en las rutas sin marcar no cambia nada.
 */
@Injectable({ providedIn: 'root' })
export class IdentityReuseStrategy extends BaseRouteReuseStrategy {
  override shouldReuseRoute(future: ActivatedRouteSnapshot, current: ActivatedRouteSnapshot): boolean {
    return (
      super.shouldReuseRoute(future, current) &&
      (!future.data['byIdentity'] || future.paramMap.get('id') === current.paramMap.get('id'))
    );
  }
}
