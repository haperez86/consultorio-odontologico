/**
 * Contrato de API de gastos (F3) y laboratorios (F4). Dinero como cadena decimal (S5); fechas de calendario `YYYY-MM-DD`;
 * instantes ISO-8601 UTC. Las vistas reflejan los `record` reales del backend (`finance/<modulo>/domain/*Views.java`; L16).
 */
// ---------- Gastos (RF-108…111) ----------
export interface ExpenseCategory {
  id: string;
  code: string;
  label: string;
  active: boolean;
}

export interface ExpenseCategoryRequest {
  code?: string;
  label: string;
  active?: boolean;
}

export type ExpenseStatus = 'ACTIVE' | 'VOIDED';

export interface Ref {
  id: string;
  label: string;
}

export interface ExpenseView {
  id: string;
  number: string | null;
  expenseDate: string;
  concept: string;
  category: Ref;
  amount: string;
  method: Ref;
  responsibleName: string;
  supplierName: string | null;
  note: string | null;
  status: ExpenseStatus;
  /** Solo si fue anulado: el gasto original se conserva. */
  voided: { reason: string; actorName: string | null; at: string } | null;
  /** Soporte adjunto (`POST|GET /expenses/{id}/attachment`); nulo si no tiene. */
  attachment: { originalName: string; contentType: string; sizeBytes: number; at: string } | null;
  createdByName: string | null;
  createdAt: string;
}

export interface CreateExpenseRequest {
  expenseDate: string;
  concept: string;
  categoryId: string;
  amount: string;
  methodId: string;
  responsibleName: string;
  supplierName?: string | null;
  note?: string | null;
  idempotencyKey: string;
}

export interface ExpenseFilter {
  from?: string;
  to?: string;
  categoryId?: string;
  includeVoided?: boolean;
}

export function isExpenseVoided(e: ExpenseView): boolean {
  return e.status !== 'ACTIVE' || !!e.voided;
}

// ---------- Laboratorios (RF-112…116) ----------
export interface Laboratory {
  id: string;
  name: string;
  contact: string | null;
  active: boolean;
  createdAt?: string;
}

/** El listado real NO trae saldos: la pantalla los completa con `GET /laboratories/{id}/balance` (solo presentación). */
export interface LaboratoryWithBalance extends Laboratory {
  costRegistered?: string;
  paid?: string;
  outstanding?: string;
  unappliedPayments?: string;
}

export interface LaboratoryRequest {
  name: string;
  contact?: string | null;
  active?: boolean;
}

export type LabCostKind = 'AGREED' | 'ADJUSTED';

/** Versión de costo de un trabajo: la 1 es `AGREED`, las siguientes `ADJUSTED`. */
export interface LabCostEntry {
  version: number;
  amount: string;
  kind: LabCostKind;
  reason: string | null;
  actorName: string | null;
  at: string;
}

/** Evento de fecha: `kind` = `REQUESTED|RECEIVED|DELIVERED`; `previousOn` es la fecha anterior (nula la primera vez). */
export interface LabDateEvent {
  kind: string;
  occurredOn: string;
  previousOn: string | null;
  reason: string | null;
  actorName: string | null;
  at: string;
}

/** Las tres fechas explícitas y SEPARADAS de un trabajo; ninguna se deriva de otra. */
export interface LabDates {
  requestedOn: string | null;
  receivedOn: string | null;
  deliveredOn: string | null;
}

/** Un trabajo de laboratorio. `cost` = costo vigente (nulo si no hay); costo vigente ≠ pagado (S4). */
export interface LabOrderView {
  id: string;
  workOrderId: string;
  workOrderNumber: string | null;
  workOrderItemId: string | null;
  laboratory: Ref;
  note: string | null;
  dates: LabDates;
  cost: string | null;
  paid: string;
  outstanding: string;
  costs: LabCostEntry[];
  dateEvents: LabDateEvent[];
  createdByName: string | null;
  createdAt: string;
}

export interface CreateLabOrderRequest {
  workOrderId: string;
  workOrderItemId?: string | null;
  laboratoryId: string;
  requestedOn?: string | null;
  agreedCost?: string | null;
  note?: string | null;
}

export interface LabDatesRequest {
  requestedOn?: string | null;
  receivedOn?: string | null;
  deliveredOn?: string | null;
  /** Obligatorio al cambiar una fecha ya fijada. */
  reason?: string | null;
}

export interface LabCostRequest {
  amount: string;
  kind: LabCostKind;
  reason?: string | null;
}

export interface LabOrderFilter {
  laboratoryId?: string;
  workOrderId?: string;
  from?: string;
  to?: string;
}

export interface LabPaymentView {
  id: string;
  number: string;
  laboratoryId: string;
  amount: string;
  paidAt: string;
  method: Ref;
  reference: string | null;
  note: string | null;
  status: 'ACTIVE' | 'VOIDED';
  applied: string;
  unapplied: string;
  /** El backend entrega solo `labOrderId` y `amount`: el número del trabajo se resuelve con la lista de trabajos. */
  allocations: { labOrderId: string; amount: string }[];
  voided: { reason: string; actorName: string | null; at: string } | null;
  createdByName: string | null;
  createdAt: string;
}

export function isLabPaymentVoided(p: LabPaymentView): boolean {
  return p.status !== 'ACTIVE' || !!p.voided;
}

export interface LabBalance {
  laboratoryId?: string;
  costRegistered: string;
  paid: string;
  outstanding: string;
  unappliedPayments: string;
  orders: LabOrderView[];
}

export interface CreateLabPaymentRequest {
  laboratoryId: string;
  amount: string;
  paidAt?: string;
  methodId: string;
  reference?: string | null;
  note?: string | null;
  allocations: { labOrderId: string; amount: string }[];
  idempotencyKey: string;
}
