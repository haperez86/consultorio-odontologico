import { DestroyRef } from '@angular/core';
import { MonoTypeOperatorFunction, Observable } from 'rxjs';

/**
 * Para escrituras. La petición sigue su curso con el paciente con el que empezó aunque la pantalla se cierre, pero su
 * respuesta se ignora: no navega, no avisa a otros componentes ni pide datos en nombre de quien ya no está a la vista.
 * Las lecturas usan `takeUntilDestroyed`, que además cancela la petición; cancelar una escritura no garantiza que el
 * servidor no la haya aplicado.
 */
export function whileOpen<T>(destroyRef: DestroyRef): MonoTypeOperatorFunction<T> {
  return (source) =>
    new Observable<T>((out) => {
      source.subscribe({
        next: (value) => destroyRef.destroyed || out.next(value),
        error: (error: unknown) => destroyRef.destroyed || out.error(error),
        complete: () => out.complete(),
      });
    });
}
