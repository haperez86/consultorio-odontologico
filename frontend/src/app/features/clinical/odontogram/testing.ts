import {
  ARCHES,
  Dentition,
  OdontogramResponse,
  Surface,
  ToothCondition,
  ToothFindingEntry,
  ToothState,
} from './odontogram.models';

/** Synthetic finding for tests. */
export function fakeFinding(overrides: Partial<ToothFindingEntry> = {}): ToothFindingEntry {
  return {
    id: 'f1',
    toothCode: 16,
    surface: 'O',
    conditionCode: 'CARIES',
    conditionName: 'Caries',
    notes: null,
    encounterId: 'e1',
    supersedesId: null,
    createdAt: '2026-12-11T15:00:00Z',
    author: { id: 'u1', displayName: 'Profesional de Prueba' },
    ...overrides,
  };
}

export function fakeConditions(validated = false): ToothCondition[] {
  return [
    { code: 'SANO', name: 'Sin hallazgos', appliesTo: 'BOTH', category: 'STATE', validated },
    { code: 'CARIES', name: 'Caries', appliesTo: 'SURFACE', category: 'FINDING', validated },
    { code: 'AUSENTE', name: 'Ausente', appliesTo: 'TOOTH', category: 'STATE', validated },
  ];
}

/** Every tooth of a dentition, with optional per-tooth overrides. */
export function fakeOdontogram(dentition: Dentition = 'ADULT', overrides: Record<number, Partial<ToothState>> = {}): OdontogramResponse {
  const codes = [...ARCHES[dentition].upper, ...ARCHES[dentition].lower];
  return {
    dentition,
    teeth: codes.map((code) => ({ code, whole: null, surfaces: {} as Partial<Record<Surface, ToothFindingEntry>>, ...overrides[code] })),
  };
}
