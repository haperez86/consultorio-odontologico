/** Contrato de API del módulo financiero (F1 + F2). Todo el dinero viaja como cadena decimal (S5). */

export type OrderStatus =
  | 'CREADA'
  | 'PENDIENTE_IMPRESION'
  | 'IMPRESION_REALIZADA'
  | 'EN_LABORATORIO'
  | 'RECIBIDA_LABORATORIO'
  | 'LISTA_PARA_ENTREGA'
  | 'ENTREGADA'
  | 'CANCELADA';

export type PaymentsDisposition = 'CREDIT' | 'REFUND' | 'RETAIN';
export type PayerType = 'PATIENT' | 'OTHER';
export type PaymentStatus = 'ACTIVE' | 'REVERSED';
export type TariffStatus = 'PENDIENTE_VALIDACION' | 'VALIDADA' | 'RECHAZADA';
export type PriceSource = 'CATALOG' | 'CUSTOM';

export interface FinanceBalances {
  agreed: string;
  received: string;
  applied: string;
  outstanding: string;
  credit: string;
  refunded: string;
}

export interface OrderSummary {
  id: string;
  number: string;
  status: OrderStatus;
  description?: string | null;
  agreedAmount: string;
  appliedAmount?: string;
  outstandingAmount: string;
  createdAt?: string;
}

export interface PaymentAllocation {
  id: string;
  orderId: string;
  orderNumber: string;
  amount: string;
  released: boolean;
}

export interface PaymentView {
  id: string;
  number: string;
  amount: string;
  paidAt: string;
  method: { id: string; label: string };
  reference: string | null;
  payer: { type: PayerType; name: string | null; document: string | null; relationship: string | null };
  status: PaymentStatus;
  applied: string;
  refunded: string;
  unapplied: string;
  allocations: PaymentAllocation[];
  receivedByName: string | null;
  patientId?: string;
  note?: string | null;
  createdAt?: string;
  /** Solo si el pago fue revertido: el original se conserva y se muestra con su motivo. */
  reversal?: { reason: string; actorName: string | null; at: string } | null;
}

export interface PatientAccount {
  patientId: string;
  balances: FinanceBalances;
  orders: OrderSummary[];
  payments: PaymentView[];
}

export interface OrderItemView {
  id: string;
  serviceId: string | null;
  serviceName: string | null;
  description: string;
  quantity: number;
  unitAmount: string;
  referenceAmount: string | null;
  priceSource: PriceSource;
  customReason: string | null;
  lineAmount: string;
}

export interface OrderAdjustmentView {
  id?: string;
  kind: 'INCREASE' | 'DECREASE';
  amount: string;
  reason: string;
  actorName?: string | null;
  at: string;
}

export interface OrderEventView {
  kind: string;
  fromStatus: OrderStatus | null;
  toStatus: OrderStatus | null;
  reason: string | null;
  disposition?: string | null;
  actorName: string | null;
  occurredAt?: string | null;
  at: string;
}

export interface OrderDates {
  impressionTakenAt?: string | null;
  sentToLabAt?: string | null;
  receivedFromLabAt?: string | null;
  expectedDeliveryOn?: string | null;
  deliveredAt?: string | null;
  deliveredByName?: string | null;
  receivedByName?: string | null;
}

export interface OrderView {
  id: string;
  number: string;
  patientId: string;
  treatmentPlanId?: string | null;
  treatmentItemId?: string | null;
  /** Descripción de solo lectura del ítem del plan asociado (nula si la orden no tiene vínculo). */
  treatmentItemName?: string | null;
  status: OrderStatus;
  description: string;
  source: string;
  externalRef: string | null;
  items: OrderItemView[];
  adjustments: OrderAdjustmentView[];
  agreedAmount: string;
  appliedAmount: string;
  outstandingAmount: string;
  dates: OrderDates;
  events: OrderEventView[];
  createdBy?: string | null;
  createdAt: string;
}

export interface CreateOrderItem {
  serviceId?: string | null;
  description: string;
  quantity: number;
  unitAmount: string;
  reason?: string | null;
}

export interface CreateOrderRequest {
  patientId: string;
  treatmentItemId?: string | null;
  description: string;
  source?: string;
  externalRef?: string | null;
  expectedDeliveryOn?: string | null;
  items: CreateOrderItem[];
  idempotencyKey: string;
}

export interface TransitionRequest {
  toStatus: OrderStatus;
  reason?: string | null;
  occurredAt?: string | null;
  receivedByName?: string | null;
  deliveredByName?: string | null;
  confirmDeliveryWithBalance?: boolean;
  expectedDeliveryOn?: string | null;
}

export interface AdjustmentRequest {
  kind: 'INCREASE' | 'DECREASE';
  amount: string;
  reason: string;
}

export interface CancelRequest {
  reason: string;
  paymentsDisposition?: PaymentsDisposition;
}

export interface PaymentMethod {
  id: string;
  code: string;
  label: string;
  active: boolean;
  requiresReference: boolean;
}

export interface PaymentMethodRequest {
  code?: string;
  label: string;
  active?: boolean;
  requiresReference?: boolean;
}

export interface ServiceCategory {
  id: string;
  code: string;
  label: string;
  active: boolean;
}

export interface ServiceCategoryRequest {
  code?: string;
  label: string;
  active?: boolean;
}

export interface CreatePaymentRequest {
  patientId: string;
  amount: string;
  paidAt?: string;
  methodId: string;
  reference?: string | null;
  payer: { type: PayerType; name?: string | null; document?: string | null; relationship?: string | null };
  allocations: { orderId: string; amount: string }[];
  note?: string | null;
  idempotencyKey: string;
  confirmPossibleDuplicate?: boolean;
}

export interface RefundRequest {
  paymentId: string;
  amount: string;
  methodId: string;
  reference?: string | null;
  reason: string;
}

export interface Receipt {
  number: string;
  paidAt: string;
  patientName: string;
  patientDocument: string | null;
  amount: string;
  method: string;
  reference: string | null;
  payerName: string | null;
  allocations: { orderNumber: string; amount: string }[];
  receivedByName: string | null;
  status: PaymentStatus;
  /** Leyenda del servidor: comprobante interno, no fiscal. */
  notice?: string | null;
}

/** Diferencia devuelta por `GET /api/finance/verify-balances` (arreglo vacío si todo cuadra). */
export interface BalanceDifference {
  kind: string;
  patientId: string | null;
  orderId: string | null;
  paymentId: string | null;
  expected: string;
  actual: string;
}
