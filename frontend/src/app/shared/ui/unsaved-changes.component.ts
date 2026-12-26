import { ChangeDetectionStrategy, Component, OnDestroy, OnInit, booleanAttribute, computed, effect, inject, input, output, untracked } from '@angular/core';
import { UnsavedChanges } from '../../core/navigation/unsaved-changes.service';
import { SheetComponent } from './sheet.component';
import { StickyActionsComponent } from './sticky-actions.component';

/**
 * Protege el formulario que lo contiene mientras `changed` devuelva verdadero. Requiere `unsavedChangesGuard` en la ruta.
 * Al cerrar o recargar la página el navegador muestra su propio aviso, cuyo texto no se puede cambiar.
 * Con `saving` el aviso no ofrece descartar lo que ya se envió; si el guardado termina bien mientras se pregunta, la
 * salida continúa sola.
 *   <sn-unsaved-changes [changed]="hasChanges" message="Perderás los datos que escribiste." />
 */
@Component({
  selector: 'sn-unsaved-changes',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [SheetComponent, StickyActionsComponent],
  template: `
    @if (asking()) {
      <sn-sheet [heading]="preparing() ? '¿Salir antes de enviar?' : saving() ? 'Guardado en curso' : '¿Salir sin guardar?'" [compact]="true" (closed)="unsaved.reply(false)">
        <p class="text">
          @if (preparing()) {
            {{ preparing() }}
          } @else if (saving() && reported()) {
            Los datos ya se enviaron y el guardado no se puede cancelar. Si sales ahora seguirá en curso y un aviso te dirá si
            se completó. Lo que no se haya enviado se perderá.
          } @else if (saving()) {
            Los datos ya se enviaron y el guardado no se puede cancelar: si sales ahora puede completarse igualmente, pero no
            verás el resultado. Lo que no se haya enviado se perderá.
          } @else {
            {{ message() }}
          }
        </p>
        <sn-sticky-actions>
          <button type="button" class="sn-btn sn-btn--ghost sn-btn--danger" (click)="leave()">{{ preparing() ? 'Salir sin enviar' : saving() ? 'Salir sin esperar' : 'Salir y descartar' }}</button>
          <button type="button" class="sn-btn sn-btn--gold" (click)="unsaved.reply(false)">{{ preparing() ? 'Quedarme aquí' : saving() ? 'Esperar aquí' : 'Continuar editando' }}</button>
        </sn-sticky-actions>
      </sn-sheet>
    }
  `,
  styles: `.text { margin: 0; }`,
  host: { '(window:beforeunload)': 'onUnload($event)' },
})
export class UnsavedChangesComponent implements OnInit, OnDestroy {
  protected readonly unsaved = inject(UnsavedChanges);
  readonly changed = input.required<() => boolean>();
  readonly message = input.required<string>();
  /** Hay una escritura enviada y sin respuesta. */
  readonly saving = input(false);
  /** Texto mientras se prepara un envío que todavía no salió; salir lo cancela (`left`). */
  readonly preparing = input('');
  /** El usuario decidió salir. */
  readonly left = output<void>();
  /** El resultado del guardado se avisa aunque se salga (`ClinicalWrites`). */
  readonly reported = input(false, { transform: booleanAttribute });
  private readonly watching = () => this.changed()();
  protected readonly asking = computed(() => this.unsaved.askingFor(this.watching));
  private stop?: () => void;
  private askedWhileSaving = false;

  constructor() {
    effect(() => {
      const asking = this.asking();
      const saving = this.saving();
      untracked(() => {
        if (asking && this.askedWhileSaving && !saving && !this.changed()()) {
          this.unsaved.reply(true);
        }
        this.askedWhileSaving = asking && saving;
      });
    });
  }

  ngOnInit(): void {
    this.stop = this.unsaved.watch(this.watching);
  }

  ngOnDestroy(): void {
    this.stop?.();
  }

  protected leave(): void {
    this.left.emit();
    this.unsaved.reply(true);
  }

  protected onUnload(event: Event): void {
    if (this.unsaved.pending()) {
      event.preventDefault();
    }
  }
}
