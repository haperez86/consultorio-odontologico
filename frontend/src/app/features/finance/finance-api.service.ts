import { HttpClient, HttpErrorResponse, HttpParams } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import {
  AdjustmentRequest,
  BalanceDifference,
  CancelRequest,
  CreateOrderRequest,
  CreatePaymentRequest,
  OrderStatus,
  OrderView,
  PatientAccount,
  PaymentMethod,
  PaymentMethodRequest,
  PaymentView,
  Receipt,
  RefundRequest,
  ServiceCategory,
  ServiceCategoryRequest,
  TransitionRequest,
} from './finance.models';
import {
  CreateExpenseRequest,
  CreateLabOrderRequest,
  CreateLabPaymentRequest,
  ExpenseCategory,
  ExpenseCategoryRequest,
  ExpenseFilter,
  ExpenseView,
  LabBalance,
  LabCostRequest,
  LabDatesRequest,
  LabOrderFilter,
  LabOrderView,
  LabPaymentView,
  Laboratory,
  LaboratoryRequest,
} from './finance-costs.models';

/** Código de negocio de un ProblemDetail (`POSSIBLE_DUPLICATE`, `OVERPAYMENT`, `BALANCE_PENDING`, `STALE_VERSION`…). */
export function errorCode(error: unknown): string | null {
  if (!(error instanceof HttpErrorResponse)) {
    return null;
  }
  const code = (error.error as { code?: unknown } | null)?.code;
  return typeof code === 'string' ? code : null;
}

@Injectable({ providedIn: 'root' })
export class FinanceApi {
  private readonly http = inject(HttpClient);
  private readonly base = '/api/finance';

  account(patientId: string): Observable<PatientAccount> {
    return this.http.get<PatientAccount>(`${this.base}/patients/${patientId}/account`);
  }

  // Órdenes
  listOrders(filter: { patientId?: string; status?: OrderStatus } = {}): Observable<OrderView[]> {
    let params = new HttpParams();
    if (filter.patientId) {
      params = params.set('patientId', filter.patientId);
    }
    if (filter.status) {
      params = params.set('status', filter.status);
    }
    return this.http.get<OrderView[]>(`${this.base}/orders`, { params });
  }

  order(id: string): Observable<OrderView> {
    return this.http.get<OrderView>(`${this.base}/orders/${id}`);
  }

  createOrder(body: CreateOrderRequest): Observable<OrderView> {
    return this.http.post<OrderView>(`${this.base}/orders`, body);
  }

  transition(id: string, body: TransitionRequest): Observable<OrderView> {
    return this.http.post<OrderView>(`${this.base}/orders/${id}/transition`, body);
  }

  adjust(id: string, body: AdjustmentRequest): Observable<OrderView> {
    return this.http.post<OrderView>(`${this.base}/orders/${id}/adjustments`, body);
  }

  cancel(id: string, body: CancelRequest): Observable<OrderView> {
    return this.http.post<OrderView>(`${this.base}/orders/${id}/cancel`, body);
  }

  // Pagos
  createPayment(body: CreatePaymentRequest): Observable<PaymentView> {
    return this.http.post<PaymentView>(`${this.base}/payments`, body);
  }

  payment(id: string): Observable<PaymentView> {
    return this.http.get<PaymentView>(`${this.base}/payments/${id}`);
  }

  applyCredit(paymentId: string, allocations: { orderId: string; amount: string }[]): Observable<PaymentView> {
    return this.http.post<PaymentView>(`${this.base}/payments/${paymentId}/allocations`, { allocations });
  }

  reversePayment(paymentId: string, reason: string): Observable<PaymentView> {
    return this.http.post<PaymentView>(`${this.base}/payments/${paymentId}/reverse`, { reason });
  }

  releaseAllocation(paymentId: string, allocationId: string, reason: string): Observable<PaymentView> {
    return this.http.post<PaymentView>(`${this.base}/payments/${paymentId}/allocations/${allocationId}/release`, {
      reason,
    });
  }

  refund(body: RefundRequest): Observable<PaymentView> {
    return this.http.post<PaymentView>(`${this.base}/refunds`, body);
  }

  /** RF-130: recalcula saldos desde los movimientos; arreglo vacío = todo cuadra. */
  verifyBalances(patientId?: string): Observable<BalanceDifference[]> {
    let params = new HttpParams();
    if (patientId) {
      params = params.set('patientId', patientId);
    }
    return this.http.get<BalanceDifference[]>(`${this.base}/verify-balances`, { params });
  }

  receipt(paymentId: string): Observable<Receipt> {
    return this.http.get<Receipt>(`${this.base}/payments/${paymentId}/receipt`);
  }

  // Configuración
  paymentMethods(): Observable<PaymentMethod[]> {
    return this.http.get<PaymentMethod[]>(`${this.base}/payment-methods`);
  }

  createPaymentMethod(body: PaymentMethodRequest): Observable<PaymentMethod> {
    return this.http.post<PaymentMethod>(`${this.base}/payment-methods`, body);
  }

  updatePaymentMethod(id: string, body: PaymentMethodRequest): Observable<PaymentMethod> {
    return this.http.put<PaymentMethod>(`${this.base}/payment-methods/${id}`, body);
  }

  serviceCategories(): Observable<ServiceCategory[]> {
    return this.http.get<ServiceCategory[]>(`${this.base}/service-categories`);
  }

  createServiceCategory(body: ServiceCategoryRequest): Observable<ServiceCategory> {
    return this.http.post<ServiceCategory>(`${this.base}/service-categories`, body);
  }

  updateServiceCategory(id: string, body: ServiceCategoryRequest): Observable<ServiceCategory> {
    return this.http.put<ServiceCategory>(`${this.base}/service-categories/${id}`, body);
  }

  // Gastos (F3)
  expenseCategories(): Observable<ExpenseCategory[]> {
    return this.http.get<ExpenseCategory[]>(`${this.base}/expense-categories`);
  }

  createExpenseCategory(body: ExpenseCategoryRequest): Observable<ExpenseCategory> {
    return this.http.post<ExpenseCategory>(`${this.base}/expense-categories`, body);
  }

  updateExpenseCategory(id: string, body: ExpenseCategoryRequest): Observable<ExpenseCategory> {
    return this.http.put<ExpenseCategory>(`${this.base}/expense-categories/${id}`, body);
  }

  expenses(filter: ExpenseFilter = {}): Observable<ExpenseView[]> {
    let params = new HttpParams();
    if (filter.from) {
      params = params.set('from', filter.from);
    }
    if (filter.to) {
      params = params.set('to', filter.to);
    }
    if (filter.categoryId) {
      params = params.set('categoryId', filter.categoryId);
    }
    if (filter.includeVoided !== undefined) {
      params = params.set('includeVoided', String(filter.includeVoided));
    }
    return this.http.get<ExpenseView[]>(`${this.base}/expenses`, { params });
  }

  createExpense(body: CreateExpenseRequest): Observable<ExpenseView> {
    return this.http.post<ExpenseView>(`${this.base}/expenses`, body);
  }

  voidExpense(id: string, reason: string): Observable<ExpenseView> {
    return this.http.post<ExpenseView>(`${this.base}/expenses/${id}/void`, { reason });
  }

  uploadExpenseAttachment(id: string, file: File): Observable<ExpenseView> {
    const form = new FormData();
    form.append('file', file);
    return this.http.post<ExpenseView>(`${this.base}/expenses/${id}/attachment`, form);
  }

  expenseAttachment(id: string): Observable<Blob> {
    return this.http.get(`${this.base}/expenses/${id}/attachment`, { responseType: 'blob' });
  }

  // Laboratorios (F4)
  laboratories(): Observable<Laboratory[]> {
    return this.http.get<Laboratory[]>(`${this.base}/laboratories`);
  }

  createLaboratory(body: LaboratoryRequest): Observable<Laboratory> {
    return this.http.post<Laboratory>(`${this.base}/laboratories`, body);
  }

  updateLaboratory(id: string, body: LaboratoryRequest): Observable<Laboratory> {
    return this.http.put<Laboratory>(`${this.base}/laboratories/${id}`, body);
  }

  laboratoryBalance(id: string): Observable<LabBalance> {
    return this.http.get<LabBalance>(`${this.base}/laboratories/${id}/balance`);
  }

  labOrders(filter: LabOrderFilter = {}): Observable<LabOrderView[]> {
    let params = new HttpParams();
    for (const [key, value] of Object.entries(filter)) {
      if (value) {
        params = params.set(key, value);
      }
    }
    return this.http.get<LabOrderView[]>(`${this.base}/lab-orders`, { params });
  }

  labOrder(id: string): Observable<LabOrderView> {
    return this.http.get<LabOrderView>(`${this.base}/lab-orders/${id}`);
  }

  createLabOrder(body: CreateLabOrderRequest): Observable<LabOrderView> {
    return this.http.post<LabOrderView>(`${this.base}/lab-orders`, body);
  }

  setLabOrderDates(id: string, body: LabDatesRequest): Observable<LabOrderView> {
    return this.http.put<LabOrderView>(`${this.base}/lab-orders/${id}/dates`, body);
  }

  addLabCost(id: string, body: LabCostRequest): Observable<LabOrderView> {
    return this.http.post<LabOrderView>(`${this.base}/lab-orders/${id}/costs`, body);
  }

  /** Pagos al laboratorio, con los anulados incluidos (nunca se ocultan). Contrato: L14 / suposición L15. */
  labPayments(laboratoryId: string): Observable<LabPaymentView[]> {
    const params = new HttpParams().set('laboratoryId', laboratoryId).set('includeVoided', 'true');
    return this.http.get<LabPaymentView[]>(`${this.base}/lab-payments`, { params });
  }

  createLabPayment(body: CreateLabPaymentRequest): Observable<LabPaymentView> {
    return this.http.post<LabPaymentView>(`${this.base}/lab-payments`, body);
  }

  voidLabPayment(id: string, reason: string): Observable<LabPaymentView> {
    return this.http.post<LabPaymentView>(`${this.base}/lab-payments/${id}/void`, { reason });
  }
}
