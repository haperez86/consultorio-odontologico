/** Contrato F5 (reportes). Todo dinero es una cadena decimal; nunca un número JSON. */
export type ReportKind = 'summary' | 'cash-movements' | 'receivables' | 'expenses-by-category' | 'laboratories' | 'orders';

export interface ReportFilter {
  from?: string;
  to?: string;
  patientId?: string;
  orderId?: string;
  /** Estado de la orden (solo `orders`). */
  status?: string;
  /** UUID del medio de pago (el backend lo exige como UUID). */
  method?: string;
  direction?: string;
  laboratoryId?: string;
  asOf?: string;
}

export interface ReportPeriod { from: string; to: string }

/** Campos opcionales: el backend los omite (null) según el alcance y los permisos del actor. */
export interface ReportSummary {
  period: ReportPeriod;
  accrued: { agreedValue: string; adjustments: string; ordersCount: number };
  cash: {
    received: string;
    reversals: string;
    refunds: string;
    netReceived: string;
    expenses?: string | null;
    labPayments?: string | null;
    cashResult?: string | null;
  };
  balances: { receivable: string; credit: string; labPayable?: string | null };
  completeness: { missingLabCosts?: number | null; netProfitAvailable: boolean; note?: string | null };
  labSection: boolean;
}

export interface CashMovementRow { date: string; method: string; in: string; out: string; net: string }
export interface CashMovementsReport { period?: ReportPeriod; rows: CashMovementRow[]; totals: { in: string; out: string; net: string } }

export interface ReceivableRow {
  patientId: string;
  patientName: string;
  orderId: string;
  orderNumber: string;
  status: string;
  agreedAmount: string;
  appliedAmount: string;
  outstanding: string;
  ageDays: number;
  bucket: string;
}
export interface CreditBalanceRow { patientId: string; patientName: string; credit: string }
export interface ReceivablesReport {
  asOf?: string;
  rows: ReceivableRow[];
  buckets?: { bucket: string; outstanding: string; orders: number }[];
  totalOutstanding?: string;
  creditBalances: CreditBalanceRow[];
}

export interface ExpenseCategoryRow { categoryId?: string; category: string; total: string; count: number }
export interface ExpensesByCategoryReport { period?: ReportPeriod; rows: ExpenseCategoryRow[]; total: string; voidedCount: number }

export interface LaboratoryReportRow {
  laboratoryId?: string;
  laboratory: string;
  costRegistered: string;
  paid: string;
  outstanding: string;
  unappliedPayments?: string;
  paymentsInPeriod: string;
}
export interface LaboratoriesReport {
  period?: ReportPeriod;
  rows: LaboratoryReportRow[];
  totalCostRegistered?: string;
  totalPaid?: string;
  totalOutstanding?: string;
  totalPaymentsInPeriod?: string;
}

export interface OrderReportRow {
  orderId?: string;
  number: string;
  patientId?: string;
  patientName?: string;
  status: string;
  agreedAmount: string;
  appliedAmount: string;
  outstanding: string;
  createdAt?: string;
}
export interface OrdersReport { period?: ReportPeriod; rows: OrderReportRow[]; totalAgreed?: string; totalApplied?: string; totalOutstanding?: string }
