import { HttpClient, HttpParams, HttpResponse } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import {
  CashMovementsReport,
  ExpensesByCategoryReport,
  LaboratoriesReport,
  OrdersReport,
  ReceivablesReport,
  ReportFilter,
  ReportKind,
  ReportSummary,
} from './finance-reports.models';

const KEYS: (keyof ReportFilter)[] = ['from', 'to', 'asOf', 'patientId', 'orderId', 'status', 'method', 'direction', 'laboratoryId'];

/** Parámetros solo con los filtros que tienen valor. */
export function reportParams(filter: ReportFilter): HttpParams {
  let params = new HttpParams();
  for (const key of KEYS) {
    const value = filter[key];
    if (value !== undefined && value !== null && String(value).trim() !== '') {
      params = params.set(key, String(value).trim());
    }
  }
  return params;
}

/** Nombre de archivo descriptivo con las fechas del período, p. ej. `reporte-resumen_2026-12-01_2026-12-15.xlsx`. */
export function exportFileName(kind: ReportKind, filter: ReportFilter): string {
  const names: Record<ReportKind, string> = {
    summary: 'resumen',
    'cash-movements': 'libro-de-caja',
    receivables: 'cartera',
    'expenses-by-category': 'gastos-por-categoria',
    laboratories: 'laboratorios',
    orders: 'ordenes',
  };
  const dates = kind === 'receivables' ? [filter.asOf] : [filter.from, filter.to];
  const suffix = dates.filter((d): d is string => !!d).join('_');
  return `reporte-${names[kind]}${suffix ? '_' + suffix : ''}.xlsx`;
}

@Injectable({ providedIn: 'root' })
export class FinanceReportsApi {
  private readonly http = inject(HttpClient);
  private readonly base = '/api/finance/reports';

  summary(filter: ReportFilter): Observable<ReportSummary> {
    return this.http.get<ReportSummary>(`${this.base}/summary`, { params: reportParams(filter) });
  }
  cashMovements(filter: ReportFilter): Observable<CashMovementsReport> {
    return this.http.get<CashMovementsReport>(`${this.base}/cash-movements`, { params: reportParams(filter) });
  }
  receivables(filter: ReportFilter): Observable<ReceivablesReport> {
    return this.http.get<ReceivablesReport>(`${this.base}/receivables`, { params: reportParams(filter) });
  }
  expensesByCategory(filter: ReportFilter): Observable<ExpensesByCategoryReport> {
    return this.http.get<ExpensesByCategoryReport>(`${this.base}/expenses-by-category`, { params: reportParams(filter) });
  }
  laboratories(filter: ReportFilter): Observable<LaboratoriesReport> {
    return this.http.get<LaboratoriesReport>(`${this.base}/laboratories`, { params: reportParams(filter) });
  }
  orders(filter: ReportFilter): Observable<OrdersReport> {
    return this.http.get<OrdersReport>(`${this.base}/orders`, { params: reportParams(filter) });
  }
  /** `.xlsx` del reporte con los mismos filtros. */
  export(kind: ReportKind, filter: ReportFilter): Observable<HttpResponse<Blob>> {
    return this.http.get(`${this.base}/${kind}/export`, { params: reportParams(filter), responseType: 'blob', observe: 'response' });
  }
}
