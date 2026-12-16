import { BadgeTone } from '../../shared/ui/status-badge.component';
import { OrderStatus, PaymentsDisposition, TariffStatus } from './finance.models';

export const ORDER_STATUS_LABELS: Record<OrderStatus, string> = {
  CREADA: 'Creada',
  PENDIENTE_IMPRESION: 'Pendiente de impresión',
  IMPRESION_REALIZADA: 'Impresión realizada',
  EN_LABORATORIO: 'En laboratorio',
  RECIBIDA_LABORATORIO: 'Recibida del laboratorio',
  LISTA_PARA_ENTREGA: 'Lista para entrega',
  ENTREGADA: 'Entregada',
  CANCELADA: 'Cancelada',
};

export function orderStatusLabel(status: string): string {
  return ORDER_STATUS_LABELS[status as OrderStatus] ?? status;
}

export function orderStatusTone(status: OrderStatus): BadgeTone {
  if (status === 'ENTREGADA') {
    return 'ok';
  }
  if (status === 'CANCELADA') {
    return 'danger';
  }
  return status === 'LISTA_PARA_ENTREGA' ? 'warn' : 'muted';
}

/**
 * Transiciones permitidas, tabla 13.3.1 (propuesta pendiente de validar con el consultorio, P-29).
 * Solo guía la interfaz: el backend rechaza (422) toda transición no listada. «CANCELADA» va por su propia acción.
 */
export const ORDER_TRANSITIONS: Record<OrderStatus, OrderStatus[]> = {
  CREADA: ['PENDIENTE_IMPRESION', 'LISTA_PARA_ENTREGA'],
  PENDIENTE_IMPRESION: ['IMPRESION_REALIZADA'],
  IMPRESION_REALIZADA: ['EN_LABORATORIO', 'LISTA_PARA_ENTREGA'],
  EN_LABORATORIO: ['RECIBIDA_LABORATORIO'],
  RECIBIDA_LABORATORIO: ['LISTA_PARA_ENTREGA', 'EN_LABORATORIO'],
  LISTA_PARA_ENTREGA: ['ENTREGADA'],
  ENTREGADA: [],
  CANCELADA: [],
};

export function canCancelOrder(status: OrderStatus): boolean {
  return status !== 'ENTREGADA' && status !== 'CANCELADA';
}

export const DISPOSITION_LABELS: Record<PaymentsDisposition, string> = {
  CREDIT: 'Dejar el dinero como saldo a favor del paciente',
  REFUND: 'Devolver el dinero al paciente',
  RETAIN: 'Conservar el pago aplicado (con el motivo indicado)',
};

export const TARIFF_STATUS_LABELS: Record<TariffStatus, string> = {
  PENDIENTE_VALIDACION: 'Pendiente de validación',
  VALIDADA: 'Validada',
  RECHAZADA: 'Rechazada',
};

export function tariffTone(status: TariffStatus): BadgeTone {
  return status === 'VALIDADA' ? 'ok' : status === 'RECHAZADA' ? 'danger' : 'warn';
}
