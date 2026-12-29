import { TestRequest } from '@angular/common/http/testing';
import { vi } from 'vitest';
import { FullApp } from '../../../core/navigation/testing';
import { ClinicalSection } from './clinical-record.page';
import { fakeConditions, fakeOdontogram } from '../odontogram/testing';
import { AUTHOR, OPEN_ENCOUNTER, PATIENT, encounterDetail, summary } from './clinical-fixtures';

export const DENTIST = ['patient:read', 'clinical:read', 'clinical:write', 'clinical:close', 'service:read'];
export const record = (patient = 'p1') => `/api/patients/${patient}/clinical-record`;

const plan = (key: string) => ({
  id: `pl${key}`, title: `Plan ficticio ${key}`, status: 'PROPUESTO', createdAt: '2026-12-11T15:00:00Z', author: AUTHOR,
  itemCounts: { total: 1, pending: 1, inProgress: 0, done: 0, cancelled: 0 },
});
const planDetail = (key: string) => ({
  ...plan(key), objective: null, alternatives: null, risks: null, version: 2, events: [],
  items: [{
    id: `it${key}`, seq: 1, description: `Ítem ficticio ${key}`, serviceId: null, serviceName: null, toothCode: null, surface: null,
    plannedSessions: 1, doneSessions: 0, status: 'PENDIENTE', version: 7,
  }],
});
const ANAMNESIS = {
  id: 'an2', version: 2, createdAt: '2026-12-01T10:00:00Z', author: AUTHOR, chiefComplaint: 'Motivo ficticio', currentIllness: null,
  medicalHistory: null, surgicalHistory: null, familyHistory: null, dentalHistory: null, habits: null, occupation: null,
  conditions: ['Condición ficticia'], pregnancyWeeks: null,
};
const DIAGNOSIS = {
  id: 'dx1', toothCode: 16, description: 'Diagnóstico ficticio', status: 'ACTIVE', encounterId: 'e1', supersedesId: null,
  createdAt: '2026-12-11T15:00:00Z', author: AUTHOR,
};
const pageOf = (items: unknown[]) => ({ items, page: 0, size: 10, totalElements: items.length, totalPages: 1 });

function replies(id: string, openEncounter: boolean): Record<string, unknown> {
  const base = record(id);
  return {
    [`/api/patients/${id}`]: { ...PATIENT, id, firstName: id === 'p1' ? 'PAT-001' : 'PAT-002' },
    [base]: summary({ openEncounter: openEncounter ? OPEN_ENCOUNTER : null }),
    [`${base}/anamnesis`]: { current: ANAMNESIS, history: [ANAMNESIS] },
    [`${base}/allergies`]: [{ id: 'al1', substance: 'Sustancia ficticia', reaction: null, notes: null, createdAt: '2026-12-01T10:00:00Z', author: AUTHOR, endedAt: null, endReason: null }],
    [`${base}/medications`]: [],
    [`${base}/encounters`]: pageOf(openEncounter ? [OPEN_ENCOUNTER] : []),
    [`${base}/encounters/appointment-options`]: [],
    [`${base}/encounters/e1`]: encounterDetail(),
    [`${base}/odontogram`]: (r: TestRequest) => r.flush(fakeOdontogram(r.request.params.get('dentition') === 'TEMPORARY' ? 'TEMPORARY' : 'ADULT')),
    [`${base}/odontogram/teeth/16/history`]: [],
    [`${base}/odontogram/teeth/26/history`]: [],
    [`${base}/diagnoses`]: [DIAGNOSIS],
    [`${base}/treatment-plans`]: [plan('A'), plan('B')],
    [`${base}/treatment-plans/plA`]: planDetail('A'),
    [`${base}/treatment-plans/plB`]: planDetail('B'),
    [`${base}/timeline`]: pageOf([]),
  };
}

/** Historia clínica completa (menú, rutas, historial y sesión reales) con datos ficticios. Solo para pruebas. */
export class ClinicalApp extends FullApp {
  constructor(openEncounter = true) {
    super({
      ...replies('p1', openEncounter),
      ...replies('p2', openEncounter),
      '/api/clinical/tooth-conditions': fakeConditions(),
      '/api/services': [],
    });
  }

  async section(id: ClinicalSection): Promise<void> {
    this.el.querySelector<HTMLButtonElement>(`#tab-${id}`)!.click();
    await this.settle();
  }

  at(id: ClinicalSection): boolean {
    return !!this.el.querySelector(`#panel-${id}`);
  }

  async choose(selector: string, value: string): Promise<void> {
    const s = this.field<HTMLSelectElement>(selector);
    s.value = value;
    s.dispatchEvent(new Event('change'));
    await this.settle();
  }

  async tapTooth(code: number): Promise<void> {
    this.el.querySelector(`[data-tooth="${code}"] .tooth__hit`)!.dispatchEvent(new MouseEvent('click', { bubbles: true }));
    await this.settle();
  }

  async tapSurface(code: number, surface: string): Promise<void> {
    const all = [...this.el.querySelectorAll(`[data-tooth="${code}"] .surf`)];
    all.find((s) => s.getAttribute('aria-label')!.includes(`(${surface})`))!.dispatchEvent(new MouseEvent('click', { bubbles: true }));
    await this.settle();
  }

  /** La única escritura enviada y sin responder. */
  write(patient = 'p1'): TestRequest {
    return this.http.expectOne((r) => r.method !== 'GET' && r.url.startsWith(record(patient)));
  }

  noWrites(): void {
    this.http.expectNone((r) => r.method !== 'GET' && r.url.startsWith('/api/patients'));
  }

  text(selector: string): string {
    return (this.el.querySelector(selector)?.textContent ?? '').replace(/\s+/g, ' ').trim();
  }
}

/** Escritorio (panel del odontograma a la derecha) o móvil (hoja). */
export function screen(wide: boolean): void {
  vi.stubGlobal('matchMedia', () => ({ matches: wide, addEventListener: () => undefined, removeEventListener: () => undefined }));
}
