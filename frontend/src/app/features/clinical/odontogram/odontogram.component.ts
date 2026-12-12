import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  computed,
  inject,
  input,
  output,
  signal,
} from '@angular/core';
import { OdontogramPatternsComponent } from './odontogram-patterns.component';
import {
  ARCHES,
  ConditionVisual,
  Dentition,
  SLOTS,
  Slot,
  Surface,
  SURFACES,
  SURFACE_NAMES,
  ToothCondition,
  ToothSelection,
  ToothState,
  conditionVisual,
  describeTooth,
  patternId,
  slotCenter,
  slotPoints,
  surfaceOfSlot,
} from './odontogram.models';

const CELL = 48;
const TOOTH = 40;
const HEAD = 26;
const ROW_H = HEAD + TOOTH;
const MID_GAP = 12;
const ROWS_GAP = 22;
const HEIGHT = ROW_H * 2 + ROWS_GAP;

export interface SlotView {
  slot: Slot;
  surface: Surface;
  points: string;
  cx: number;
  cy: number;
  fill: string | null;
  tone: string | null;
  label: string | null;
  aria: string;
  selected: boolean;
}

export interface ToothView {
  code: number;
  arch: 'upper' | 'lower';
  tx: number;
  ty: number;
  numberY: number;
  chipY: number;
  aria: string;
  wholeLabel: string | null;
  wholeTone: string | null;
  absent: boolean;
  selected: boolean;
  slots: SlotView[];
}

let nextUid = 0;

/**
 * Odontogram SVG: both arches of a dentition in anatomical order (FDI), five tappable surfaces per tooth.
 * Conditions are drawn with color + pattern + short label. Keyboard: arrows move between teeth, Enter/Space
 * selects the whole tooth, M/D/V/L/O select a surface of the focused tooth.
 */
@Component({
  selector: 'sn-odontogram',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [OdontogramPatternsComponent],
  templateUrl: './odontogram.component.html',
  styleUrl: './odontogram.component.scss',
})
export class OdontogramComponent {
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  protected readonly uid = `odo${nextUid++}`;

  readonly teeth = input<ToothState[]>([]);
  readonly dentition = input<Dentition>('ADULT');
  readonly selected = input<ToothSelection | null>(null);
  /** Catalog used by the legend; omit to hide it. */
  readonly conditions = input<ToothCondition[] | null>(null);
  readonly toothSelect = output<ToothSelection>();

  private readonly active = signal<number | null>(null);

  protected readonly arches = computed(() => ARCHES[this.dentition()]);
  protected readonly cols = computed(() => this.arches().upper.length);
  protected readonly width = computed(() => this.cols() * CELL + MID_GAP);
  protected readonly height = HEIGHT;
  protected readonly midX = computed(() => (this.cols() / 2) * CELL + MID_GAP / 2);
  protected readonly midY = ROW_H + ROWS_GAP / 2 + 3;
  protected readonly rowsGapY = ROW_H;
  protected readonly lowerY = ROW_H + ROWS_GAP;

  protected readonly tabCode = computed(() => {
    const all = [...this.arches().upper, ...this.arches().lower];
    const a = this.active();
    const s = this.selected()?.code ?? null;
    return a !== null && all.includes(a) ? a : s !== null && all.includes(s) ? s : all[0];
  });

  protected readonly rows = computed(() => {
    const states = new Map(this.teeth().map((t) => [t.code, t]));
    const sel = this.selected();
    const build = (codes: number[], arch: 'upper' | 'lower'): ToothView[] =>
      codes.map((code, i) => this.toothView(code, i, codes.length, arch, states.get(code), sel));
    return { upper: build(this.arches().upper, 'upper'), lower: build(this.arches().lower, 'lower') };
  });

  protected readonly legend = computed(() =>
    (this.conditions() ?? []).map((c) => {
      const v = conditionVisual(c.code);
      return { code: c.code, name: c.name, label: v.label, tone: v.tone, fill: this.fillOf(v) };
    }),
  );
  protected readonly unvalidated = computed(() => (this.conditions() ?? []).some((c) => !c.validated));

  private fillOf(v: ConditionVisual): string {
    return `url(#${patternId(this.uid, v)})`;
  }

  private toothView(
    code: number,
    index: number,
    count: number,
    arch: 'upper' | 'lower',
    state: ToothState | undefined,
    sel: ToothSelection | null,
  ): ToothView {
    const tx = index * CELL + (index >= count / 2 ? MID_GAP : 0) + (CELL - TOOTH) / 2;
    const rowY = arch === 'upper' ? 0 : this.lowerY;
    const ty = arch === 'upper' ? rowY + HEAD : rowY;
    const whole = state?.whole ?? null;
    const wholeVisual = whole ? conditionVisual(whole.conditionCode) : null;
    const isSel = sel?.code === code;
    const slots: SlotView[] = SLOTS.map((slot) => {
      const surface = surfaceOfSlot(code, slot);
      const finding = state?.surfaces[surface];
      const v = finding ? conditionVisual(finding.conditionCode) : null;
      const [cx, cy] = slotCenter(slot, TOOTH);
      return {
        slot,
        surface,
        points: slotPoints(slot, TOOTH),
        cx,
        cy,
        fill: v ? this.fillOf(v) : null,
        tone: v ? `tone-${v.tone}` : null,
        label: v ? v.label : null,
        aria: `Pieza ${code}, superficie ${SURFACE_NAMES[surface].toLowerCase()} (${surface}): ${
          finding ? finding.conditionName : 'sin hallazgos'
        }`,
        selected: isSel && sel?.surface === surface,
      };
    });
    return {
      code,
      arch,
      tx,
      ty,
      numberY: arch === 'upper' ? rowY + 11 : ty + TOOTH + 22,
      chipY: arch === 'upper' ? rowY + 14 : ty + TOOTH + 4,
      aria: describeTooth(state, code),
      wholeLabel: wholeVisual?.label ?? null,
      wholeTone: wholeVisual ? `tone-${wholeVisual.tone}` : null,
      absent: whole?.conditionCode === 'AUSENTE',
      selected: isSel && sel?.surface === null,
      slots,
    };
  }

  protected isToothSelected(t: ToothView): boolean {
    return this.selected()?.code === t.code;
  }

  protected pick(code: number, surface: Surface | null): void {
    this.active.set(code);
    this.toothSelect.emit({ code, surface });
  }

  protected pickSurface(event: Event, code: number, surface: Surface): void {
    event.stopPropagation();
    event.preventDefault();
    this.pick(code, surface);
  }

  protected onToothKey(event: KeyboardEvent, t: ToothView): void {
    if (event.ctrlKey || event.metaKey || event.altKey) {
      return;
    }
    const { upper, lower } = this.arches();
    const row = t.arch === 'upper' ? upper : lower;
    const other = t.arch === 'upper' ? lower : upper;
    const i = row.indexOf(t.code);
    let target: number | undefined;
    switch (event.key) {
      case 'ArrowRight':
        target = row[Math.min(i + 1, row.length - 1)];
        break;
      case 'ArrowLeft':
        target = row[Math.max(i - 1, 0)];
        break;
      case 'ArrowUp':
      case 'ArrowDown':
        target = other[i];
        break;
      case 'Home':
        target = row[0];
        break;
      case 'End':
        target = row[row.length - 1];
        break;
      case 'Enter':
      case ' ':
        event.preventDefault();
        this.pick(t.code, null);
        return;
      default: {
        const letter = event.key.length === 1 ? (event.key.toUpperCase() as Surface) : null;
        if (letter && SURFACES.includes(letter)) {
          event.preventDefault();
          this.pick(t.code, letter);
        }
        return;
      }
    }
    event.preventDefault();
    if (target !== undefined) {
      this.active.set(target);
      (this.host.nativeElement.querySelector(`[data-tooth="${target}"]`) as SVGElement | null)?.focus();
    }
  }
}
