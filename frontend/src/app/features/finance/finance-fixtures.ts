import { ExpenseView, LabBalance, LabOrderView, LabPaymentView } from './finance-costs.models';
import { OrderView, PatientAccount, PaymentMethod, PaymentView } from './finance.models';

/** Datos sintéticos para pruebas. */
export const METHOD: PaymentMethod = { id: 'm1', code: 'EFECTIVO_PRUEBA', label: 'Medio de prueba', active: true, requiresReference: false };

export function payment(o: Partial<PaymentView> = {}): PaymentView {
  return {
    id: 'pay1',
    number: 'RC-000001',
    amount: '100000',
    paidAt: '2026-03-01T15:00:00Z',
    method: { id: 'm1', label: 'Medio de prueba' },
    reference: null,
    payer: { type: 'PATIENT', name: null, document: null, relationship: null },
    status: 'ACTIVE',
    applied: '100000',
    refunded: '0',
    unapplied: '0',
    allocations: [{ id: 'al1', orderId: 'o1', orderNumber: 'OT-000001', amount: '100000', released: false }],
    receivedByName: 'Auxiliar de Prueba',
    ...o,
  };
}

export function account(o: Partial<PatientAccount> = {}): PatientAccount {
  return {
    patientId: 'p1',
    balances: { agreed: '300000', received: '175000', applied: '175000', outstanding: '125000', credit: '0', refunded: '0' },
    orders: [
      { id: 'o1', number: 'OT-000001', status: 'EN_LABORATORIO', description: 'Prótesis de prueba', agreedAmount: '300000', appliedAmount: '175000', outstandingAmount: '125000' },
    ],
    payments: [payment()],
    ...o,
  };
}

export function order(o: Partial<OrderView> = {}): OrderView {
  return {
    id: 'o1',
    number: 'OT-000001',
    patientId: 'p1',
    status: 'CREADA',
    description: 'Prótesis de prueba',
    source: 'MANUAL',
    externalRef: null,
    items: [
      { id: 'i1', serviceId: 's1', serviceName: 'Servicio de prueba', description: 'Servicio de prueba', quantity: 1, unitAmount: '300000', referenceAmount: '300000', priceSource: 'CATALOG', customReason: null, lineAmount: '300000' },
    ],
    adjustments: [],
    agreedAmount: '300000',
    appliedAmount: '0',
    outstandingAmount: '300000',
    dates: {},
    events: [{ kind: 'CREATED', fromStatus: null, toStatus: 'CREADA', reason: null, actorName: 'Usuario de Prueba', at: '2026-03-01T15:00:00Z' }],
    createdAt: '2026-03-01T15:00:00Z',
    ...o,
  };
}

export const EXPENSE_CATEGORY = { id: 'ec1', code: 'CAT_GASTO_PRUEBA', label: 'Categoría de gasto de prueba', active: true };

export function expense(o: Partial<ExpenseView> = {}): ExpenseView {
  return {
    id: 'e1',
    number: 'GS-000001',
    expenseDate: '2026-03-10',
    concept: 'Insumo de prueba',
    category: { id: 'ec1', label: 'Categoría de gasto de prueba' },
    amount: '50000',
    method: { id: 'm1', label: 'Medio de prueba' },
    responsibleName: 'Responsable de Prueba',
    supplierName: null,
    note: null,
    status: 'ACTIVE',
    voided: null,
    attachment: null,
    createdByName: 'Usuario de Prueba',
    createdAt: '2026-03-10T15:00:00Z',
    ...o,
  };
}

export function labOrder(o: Partial<LabOrderView> = {}): LabOrderView {
  return {
    id: 'lo1',
    workOrderId: 'o1',
    workOrderNumber: 'OT-000001',
    workOrderItemId: null,
    laboratory: { id: 'l1', label: 'Laboratorio de Prueba' },
    note: null,
    dates: { requestedOn: '2026-03-02', receivedOn: null, deliveredOn: null },
    cost: '200000',
    paid: '50000',
    outstanding: '150000',
    costs: [],
    dateEvents: [],
    createdByName: 'Usuario de Prueba',
    createdAt: '2026-03-02T15:00:00Z',
    ...o,
  };
}

export function labPayment(o: Partial<LabPaymentView> = {}): LabPaymentView {
  return {
    id: 'lp1',
    number: 'LP-000001',
    laboratoryId: 'l1',
    amount: '50000',
    paidAt: '2026-03-12T15:00:00Z',
    method: { id: 'm1', label: 'Medio de prueba' },
    reference: null,
    note: null,
    status: 'ACTIVE',
    applied: '50000',
    unapplied: '0',
    allocations: [{ labOrderId: 'lo1', amount: '50000' }],
    voided: null,
    createdByName: 'Usuario de Prueba',
    createdAt: '2026-03-12T15:00:00Z',
    ...o,
  };
}

export function labBalance(o: Partial<LabBalance> = {}): LabBalance {
  return {
    costRegistered: '200000',
    paid: '50000',
    outstanding: '150000',
    unappliedPayments: '0',
    orders: [labOrder()],
    ...o,
  };
}
