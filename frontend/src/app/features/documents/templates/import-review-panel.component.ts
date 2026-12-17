import { ChangeDetectionStrategy, Component, computed, input, output } from '@angular/core';
import { StatusBadgeComponent, BadgeTone } from '../../../shared/ui/status-badge.component';
import { ImportReviewView, ROLE_LABEL } from '../document.models';

interface Marked { tone: BadgeTone; label: string }

const NOTE_TEXT: Record<string, { label: string; help: string }> = {
  SENTENCE: { label: 'Declaración', help: 'Es una frase del documento, no un dato por completar. Queda impresa tal cual.' },
  SIGNATURE_LABEL: { label: 'Rótulo de firma', help: 'Es el rótulo de un lugar de firma, no un campo.' },
  CONTINUATION: { label: 'Continuación de frase', help: 'Continúa una frase anterior; no es un campo.' },
  TOO_LONG: { label: 'Texto largo', help: 'Es demasiado largo para ser el nombre de un campo.' },
};

const MANUAL_NOTES: Record<string, string> = {
  KEY_CHANGED: 'Un campo cambió de significado respecto a la versión anterior (clave anterior → clave nueva). Confirma que es correcto.',
  AMBIGUOUS_COLUMNS: 'Varios rótulos de firmante seguidos: no se puede saber a qué columna pertenece cada «Nombre» o «Documento».',
  DRAWN_SHAPES: 'Formas dibujadas sin texto (marcos o casillas). No se pueden medir ni relacionar con una etiqueta: revísalas en el documento.',
  SIGNATURE_IDENTIFIERS: 'Varias etiquetas (Nombre, Registro, Firma, Fecha) quedaron juntas en un mismo recuadro de firma.',
};

const SELECTION_KIND: Record<string, string> = {
  AUTHORIZATION: 'Autorización', YES_NO: 'Sí / No', ARCH: 'Arcada', OPTIONS: 'Opciones marcables',
};

/** The explanation is written here, in Spanish; the backend reason is a technical message and is never shown as is. */
const GEOMETRY_TEXT: Record<string, string> = {
  COMPATIBLE: 'Libre y con al menos el mínimo legible.',
  PLAUSIBLE: 'El documento declara un tamaño suficiente; falta validarlo sobre el PDF.',
  INSUFFICIENT: 'Más pequeña que el mínimo legible. No se agranda automáticamente.',
  OCCUPIED: 'Hay texto impreso dentro del espacio: no se declara compatible.',
  MANUAL_REVIEW: 'No se pudo medir con fiabilidad; no se inventa un tamaño. Revísala a mano.',
};

const OCCUPANT: Record<string, string> = { DATE: 'una fecha', IDENTIFIER: 'un nombre, documento o registro', TEXT: 'texto' };

const GEOMETRY: Record<string, Marked> = {
  COMPATIBLE: { tone: 'ok', label: 'Compatible' },
  PLAUSIBLE: { tone: 'warn', label: 'Verosímil: falta validar en el PDF' },
  INSUFFICIENT: { tone: 'danger', label: 'Insuficiente' },
  OCCUPIED: { tone: 'danger', label: 'Ocupada por texto' },
  MANUAL_REVIEW: { tone: 'warn', label: 'Revisión manual' },
};

/**
 * Lo que el importador reconoció y lo que solo sugiere. Es una vista de lectura: cada estado se comunica con icono y texto,
 * nunca solo con color, y lo que necesita una persona se agrupa arriba. Descartar un campo no borra texto del documento.
 */
@Component({
  selector: 'app-import-review-panel',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [StatusBadgeComponent],
  templateUrl: './import-review-panel.component.html',
  styleUrl: './import-review-panel.component.scss',
})
export class ImportReviewPanelComponent {
  readonly view = input.required<ImportReviewView>();
  /** Claves que hoy están en el borrador; las demás ya fueron descartadas. */
  readonly declaredKeys = input<string[]>([]);
  /** Claves que la persona descartó en esta sesión (aún sin guardar). */
  readonly discardedKeys = input<string[]>([]);
  readonly canDiscard = input(false);
  readonly discard = output<string>();

  protected readonly roleLabel = ROLE_LABEL;
  protected readonly manualNotes = MANUAL_NOTES;
  protected readonly selectionKind = SELECTION_KIND;

  protected readonly fields = computed(() =>
    this.view().review.fields.map((f) => ({
      ...f,
      declared: this.declaredKeys().includes(f.key),
      status: this.statusOf(f, this.declaredKeys().includes(f.key)),
    })),
  );
  protected readonly discarded = computed(() =>
    this.view().review.notes.filter((n) => NOTE_TEXT[n.code]).map((n) => ({ ...n, ...NOTE_TEXT[n.code] })),
  );
  protected readonly manual = computed(() => this.view().review.notes.filter((n) => MANUAL_NOTES[n.code]));
  protected readonly boxes = computed(() =>
    this.view().review.signatureBoxes.map((b) => ({ ...b, mark: GEOMETRY[b.status] ?? GEOMETRY['MANUAL_REVIEW'] })),
  );
  protected readonly pdf = computed(() =>
    this.view().pdfSignatures.map((a, i) => ({ ...a, n: i + 1, mark: GEOMETRY[a.status] ?? GEOMETRY['MANUAL_REVIEW'] })),
  );
  protected readonly pending = computed(
    () =>
      this.fields().filter((f) => (f.declared && !f.recognized) || f.status.label === 'No está en el borrador').length +
      this.view().review.signers.filter((s) => !s.confident).length +
      this.manual().length +
      this.boxes().filter((b) => b.status !== 'COMPATIBLE').length +
      this.pdf().filter((a) => a.status !== 'COMPATIBLE').length,
  );

  /**
   * «Descartado» solo si la persona lo quitó aquí. Un campo que el borrador guardado no tiene (porque se importó con otra
   * versión del importador) no se presenta como descartado: se pide compararlo con la lista de campos del borrador.
   */
  private statusOf(f: { key: string; recognized: boolean }, declared: boolean): Marked {
    if (declared) {
      return f.recognized ? { tone: 'ok', label: 'Reconocido' } : { tone: 'warn', label: 'Pendiente de revisión' };
    }
    return this.discardedKeys().includes(f.key)
      ? { tone: 'muted', label: 'Descartado' }
      : { tone: 'warn', label: 'No está en el borrador' };
  }

  protected geometryText(status: string, occupiedBy: string[] = []): string {
    const base = GEOMETRY_TEXT[status] ?? GEOMETRY_TEXT['MANUAL_REVIEW'];
    const what = occupiedBy.map((o) => OCCUPANT[o] ?? o);
    return status === 'OCCUPIED' && what.length > 0 ? `${base} Contiene ${what.join(', ')}.` : base;
  }

  protected size(w: number | null, h: number | null): string {
    return w == null || h == null ? 'medida no confiable' : `${Math.round(w)} × ${Math.round(h)} pt`;
  }
}
