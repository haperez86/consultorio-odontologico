import { ClinicalAuthor, Surface } from '../odontogram/odontogram.models';

export type PlanStatus = 'PROPUESTO' | 'EN_CURSO' | 'COMPLETADO' | 'CANCELADO';
export type ItemStatus = 'PENDIENTE' | 'EN_CURSO' | 'REALIZADO' | 'CANCELADO';
export type BadgeTone = 'ok' | 'warn' | 'danger' | 'muted';

export interface ItemCounts {
  total: number;
  pending: number;
  inProgress: number;
  done: number;
  cancelled: number;
}

export interface PlanSummary {
  id: string;
  title: string;
  status: PlanStatus;
  createdAt: string;
  author: ClinicalAuthor;
  itemCounts: ItemCounts;
}

export interface PlanItem {
  id: string;
  seq: number;
  description: string;
  serviceId: string | null;
  serviceName: string | null;
  toothCode: number | null;
  surface: Surface | null;
  plannedSessions: number;
  doneSessions: number;
  status: ItemStatus;
  version: number;
  anatomicalArea?: string | null;
}

export interface PlanEvent {
  eventType: string;
  itemId: string | null;
  fromStatus: string | null;
  toStatus: string | null;
  encounterId: string | null;
  occurredAt: string;
  actor: ClinicalAuthor;
  reason?: string | null;
}

export interface PlanDetail extends PlanSummary {
  objective: string | null;
  alternatives: string | null;
  risks: string | null;
  version: number;
  items: PlanItem[];
  events: PlanEvent[];
  justification?: string | null;
  acceptedAt?: string | null;
  acceptedBy?: ClinicalAuthor | null;
}

export interface PlanItemBody {
  description: string;
  serviceId?: string;
  toothCode?: number;
  surface?: Surface;
  plannedSessions?: number;
  anatomicalArea?: string;
}

export interface PlanCreateRequest {
  title: string;
  objective?: string;
  alternatives?: string;
  risks?: string;
  justification?: string;
  items?: PlanItemBody[];
}

export interface PlanUpdateRequest {
  title: string;
  objective?: string;
  alternatives?: string;
  risks?: string;
  justification?: string;
  version: number;
}

export interface PlanItemUpdateRequest extends PlanItemBody {
  version: number;
}

export const PLAN_STATUS_LABELS: Record<PlanStatus, string> = {
  PROPUESTO: 'Propuesto',
  EN_CURSO: 'En curso',
  COMPLETADO: 'Completado',
  CANCELADO: 'Cancelado',
};
export const ITEM_STATUS_LABELS: Record<ItemStatus, string> = {
  PENDIENTE: 'Pendiente',
  EN_CURSO: 'En curso',
  REALIZADO: 'Realizado',
  CANCELADO: 'Cancelado',
};
export const STATUS_TONES: Record<PlanStatus | ItemStatus, BadgeTone> = {
  PROPUESTO: 'muted',
  PENDIENTE: 'muted',
  EN_CURSO: 'warn',
  COMPLETADO: 'ok',
  REALIZADO: 'ok',
  CANCELADO: 'danger',
};

const EVENT_LABELS: Record<string, string> = {
  PLAN_CREATED: 'Plan creado',
  PLAN_UPDATED: 'Plan actualizado',
  PLAN_STATUS: 'Cambio de estado del plan',
  ITEM_ADDED: 'Ítem agregado',
  ITEM_UPDATED: 'Ítem actualizado',
  ITEM_STATUS: 'Cambio de estado del ítem',
  PLAN_ACCEPTED: 'El paciente aceptó el plan',
  PLAN_REJECTED: 'El paciente rechazó el plan',
};

export function eventLabel(type: string): string {
  return EVENT_LABELS[type] ?? type.replace(/_/g, ' ').toLowerCase();
}

export function statusText(value: string | null): string {
  if (!value) {
    return '';
  }
  return (
    (PLAN_STATUS_LABELS as Record<string, string>)[value] ??
    (ITEM_STATUS_LABELS as Record<string, string>)[value] ??
    value
  );
}

/** A plan accepts edits until it is completed or cancelled. */
export function isClosed(status: PlanStatus): boolean {
  return status === 'COMPLETADO' || status === 'CANCELADO';
}
