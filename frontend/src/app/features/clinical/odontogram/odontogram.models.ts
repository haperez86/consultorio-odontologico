/** Contract of the odontogram API (T2 "Visual y planes") plus the pure geometry/visual rules of the SVG. */
export type Dentition = 'ADULT' | 'TEMPORARY';
export type Surface = 'M' | 'D' | 'V' | 'L' | 'O';
export type AppliesTo = 'TOOTH' | 'SURFACE' | 'BOTH';

export interface ClinicalAuthor {
  id: string;
  displayName: string;
}

export interface ToothCondition {
  code: string;
  name: string;
  appliesTo: AppliesTo;
  category: 'STATE' | 'FINDING' | 'PROCEDURE';
  validated: boolean;
}

export interface ToothFindingEntry {
  id: string;
  toothCode: number;
  surface: Surface | null;
  conditionCode: string;
  conditionName: string;
  notes: string | null;
  encounterId: string;
  supersedesId?: string | null;
  createdAt: string;
  author: ClinicalAuthor;
}

export interface ToothState {
  code: number;
  whole: ToothFindingEntry | null;
  surfaces: Partial<Record<Surface, ToothFindingEntry>>;
}

export interface OdontogramResponse {
  dentition: Dentition;
  teeth: ToothState[];
}

export interface ToothSelection {
  code: number;
  surface: Surface | null;
}

export interface FindingRequest {
  encounterId: string;
  toothCode: number;
  surface?: Surface;
  conditionCode: string;
  notes?: string;
}

export const SURFACES: readonly Surface[] = ['M', 'D', 'V', 'L', 'O'];

export const SURFACE_NAMES: Record<Surface, string> = {
  M: 'Mesial',
  D: 'Distal',
  V: 'Vestibular',
  L: 'Lingual / palatina',
  O: 'Oclusal / incisal',
};

export const DENTITION_LABELS: Record<Dentition, string> = { ADULT: 'Adulta', TEMPORARY: 'Temporal' };

const range = (from: number, to: number): number[] => {
  const out: number[] = [];
  const step = from <= to ? 1 : -1;
  for (let n = from; n !== to + step; n += step) {
    out.push(n);
  }
  return out;
};

/** FDI teeth in anatomical (screen) order: patient's right on the left of the screen. */
export const ARCHES: Record<Dentition, { upper: number[]; lower: number[] }> = {
  ADULT: {
    upper: [...range(18, 11), ...range(21, 28)],
    lower: [...range(48, 41), ...range(31, 38)],
  },
  TEMPORARY: {
    upper: [...range(55, 51), ...range(61, 65)],
    lower: [...range(85, 81), ...range(71, 75)],
  },
};

export type Slot = 'top' | 'bottom' | 'left' | 'right' | 'center';

const quadrant = (code: number): number => Math.floor(code / 10);
const isUpper = (code: number): boolean => [1, 2, 5, 6].includes(quadrant(code));
/** Quadrants drawn on the right half of the screen (patient's left): mesial is on the left of the tooth. */
const isScreenRight = (code: number): boolean => [2, 3, 6, 7].includes(quadrant(code));

/** Which surface is drawn in each slot of the tooth square for a given FDI code. */
export function surfaceOfSlot(code: number, slot: Slot): Surface {
  switch (slot) {
    case 'top':
      return isUpper(code) ? 'V' : 'L';
    case 'bottom':
      return isUpper(code) ? 'L' : 'V';
    case 'left':
      return isScreenRight(code) ? 'M' : 'D';
    case 'right':
      return isScreenRight(code) ? 'D' : 'M';
    default:
      return 'O';
  }
}

export const SLOTS: readonly Slot[] = ['top', 'left', 'center', 'right', 'bottom'];

/** Polygon points of a slot inside a square of side `s` (inner square = 30% inset). */
export function slotPoints(slot: Slot, s: number): string {
  const a = s * 0.3;
  const b = s * 0.7;
  const pts: Record<Slot, number[][]> = {
    top: [[0, 0], [s, 0], [b, a], [a, a]],
    bottom: [[0, s], [s, s], [b, b], [a, b]],
    left: [[0, 0], [a, a], [a, b], [0, s]],
    right: [[s, 0], [s, s], [b, b], [b, a]],
    center: [[a, a], [b, a], [b, b], [a, b]],
  };
  return pts[slot].map(([x, y]) => `${x},${y}`).join(' ');
}

export function slotCenter(slot: Slot, s: number): [number, number] {
  const c: Record<Slot, [number, number]> = {
    top: [0.5, 0.15],
    bottom: [0.5, 0.85],
    left: [0.15, 0.5],
    right: [0.85, 0.5],
    center: [0.5, 0.5],
  };
  return [c[slot][0] * s, c[slot][1] * s];
}

export type Tone = 'ok' | 'danger' | 'warn' | 'info' | 'gold' | 'neutral' | 'dark';
export type PatternKind = 'none' | 'hatch' | 'backhatch' | 'dots' | 'cross' | 'horiz' | 'vert';

/** Color + pattern + short label: a condition is never conveyed by color alone. */
export interface ConditionVisual {
  tone: Tone;
  pattern: PatternKind;
  label: string;
}

const VISUALS: Record<string, ConditionVisual> = {
  SANO: { tone: 'ok', pattern: 'none', label: 'OK' },
  CARIES: { tone: 'danger', pattern: 'hatch', label: 'CA' },
  FRACTURA: { tone: 'warn', pattern: 'cross', label: 'FR' },
  RESTO_RADICULAR: { tone: 'dark', pattern: 'vert', label: 'RR' },
  AUSENTE: { tone: 'neutral', pattern: 'cross', label: 'AU' },
  EXTRACCION_INDICADA: { tone: 'danger', pattern: 'vert', label: 'EX' },
  OBTURACION: { tone: 'info', pattern: 'dots', label: 'OB' },
  SELLANTE: { tone: 'ok', pattern: 'dots', label: 'SE' },
  ENDODONCIA: { tone: 'gold', pattern: 'backhatch', label: 'EN' },
  CORONA: { tone: 'gold', pattern: 'horiz', label: 'CO' },
  IMPLANTE: { tone: 'info', pattern: 'horiz', label: 'IM' },
};

export function conditionVisual(code: string | null | undefined): ConditionVisual {
  const known = code ? VISUALS[code] : undefined;
  if (known) {
    return known;
  }
  return { tone: 'neutral', pattern: 'dots', label: (code ?? '?').slice(0, 2).toUpperCase() };
}

/** Every tone/pattern pair that can be painted (patterns are defined once per SVG). */
export const PATTERN_COMBOS: readonly { tone: Tone; pattern: PatternKind }[] = (() => {
  const seen = new Map<string, { tone: Tone; pattern: PatternKind }>();
  for (const v of [...Object.values(VISUALS), conditionVisual('?')]) {
    seen.set(`${v.tone}-${v.pattern}`, { tone: v.tone, pattern: v.pattern });
  }
  return [...seen.values()];
})();

export function patternId(uid: string, v: ConditionVisual): string {
  return `${uid}-${v.tone}-${v.pattern}`;
}

export function surfaceLabel(surface: Surface | null): string {
  return surface ? `${SURFACE_NAMES[surface]} (${surface})` : 'Pieza completa';
}

/** Accessible description of a tooth's current state. */
export function describeTooth(tooth: ToothState | undefined, code: number): string {
  const parts: string[] = [];
  if (tooth?.whole) {
    parts.push(`pieza completa: ${tooth.whole.conditionName}`);
  }
  for (const s of SURFACES) {
    const f = tooth?.surfaces[s];
    if (f) {
      parts.push(`${SURFACE_NAMES[s].toLowerCase()}: ${f.conditionName}`);
    }
  }
  return `Pieza ${code}${parts.length ? ', ' + parts.join(', ') : ', sin hallazgos'}`;
}

/**
 * The server always returns every tooth of the dentition, with or without findings. A missing tooth therefore means an
 * incomplete answer, never "no findings".
 */
export function isCompleteOdontogram(res: OdontogramResponse | null, dentition: Dentition): boolean {
  if (res?.dentition !== dentition || !Array.isArray(res.teeth)) {
    return false;
  }
  const received = new Set(res.teeth.map((t) => t.code));
  return [...ARCHES[dentition].upper, ...ARCHES[dentition].lower].every((code) => received.has(code));
}

export function toothDentition(code: number): Dentition {
  return quadrant(code) >= 5 ? 'TEMPORARY' : 'ADULT';
}

/** Conditions that can be recorded for the current selection (whole tooth vs surface). */
export function applicableConditions(all: ToothCondition[], surface: Surface | null): ToothCondition[] {
  return all.filter((c) => c.appliesTo === 'BOTH' || c.appliesTo === (surface ? 'SURFACE' : 'TOOTH'));
}

/** Every FDI code (adult and temporary) in ascending order, for pickers. */
export const ALL_TEETH: readonly number[] = [...ARCHES.ADULT.upper, ...ARCHES.ADULT.lower, ...ARCHES.TEMPORARY.upper, ...ARCHES.TEMPORARY.lower].sort(
  (a, b) => a - b,
);
