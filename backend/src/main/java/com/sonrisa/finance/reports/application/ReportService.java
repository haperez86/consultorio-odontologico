package com.sonrisa.finance.reports.application;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.sonrisa.audit.domain.AuditEventType;
import com.sonrisa.finance.reports.domain.ReportViews.Accrued;
import com.sonrisa.finance.reports.domain.ReportViews.Balances;
import com.sonrisa.finance.reports.domain.ReportViews.BucketTotal;
import com.sonrisa.finance.reports.domain.ReportViews.Cash;
import com.sonrisa.finance.reports.domain.ReportViews.CashMovementsView;
import com.sonrisa.finance.reports.domain.ReportViews.CashRow;
import com.sonrisa.finance.reports.domain.ReportViews.CashTotals;
import com.sonrisa.finance.reports.domain.ReportViews.CategoryRow;
import com.sonrisa.finance.reports.domain.ReportViews.Completeness;
import com.sonrisa.finance.reports.domain.ReportViews.CreditRow;
import com.sonrisa.finance.reports.domain.ReportViews.ExpensesByCategoryView;
import com.sonrisa.finance.reports.domain.ReportViews.LaboratoriesView;
import com.sonrisa.finance.reports.domain.ReportViews.LaboratoryRow;
import com.sonrisa.finance.reports.domain.ReportViews.OrderRow;
import com.sonrisa.finance.reports.domain.ReportViews.OrdersView;
import com.sonrisa.finance.reports.domain.ReportViews.Period;
import com.sonrisa.finance.reports.domain.ReportViews.ReceivableRow;
import com.sonrisa.finance.reports.domain.ReportViews.ReceivablesView;
import com.sonrisa.finance.reports.domain.ReportViews.SummaryView;
import com.sonrisa.finance.reports.persistence.ReportRepository;
import com.sonrisa.finance.reports.persistence.ReportRepository.LedgerTotals;
import com.sonrisa.finance.shared.FinanceAudit;
import com.sonrisa.finance.shared.FinanceClock;
import com.sonrisa.finance.shared.FinanceException;
import com.sonrisa.finance.shared.FinanceMoney;
import com.sonrisa.identity.domain.SonrisaUserDetails;

/**
 * Management reports (13.8-13.10, RF-118, RF-122, RF-124, RF-126, RF-127) and their Excel export. READ ONLY: nothing here writes financial
 * data. Every figure is labelled either ACCRUED (agreed value) or CASH (effective money movements of the ledger): they are never mixed
 * (S4). The net profit is never presented (RF-125, pending P-34). Clinical data never appears (CA-57); costs of laboratories need
 * {@code finance:lab:read} (S12). Every export is audited with the report, the filters and the row count, never with patient data.
 */
@Service
public class ReportService {

	public static final String READ = "finance:report:read";
	public static final String RECEIVABLES = "finance:report:receivables";
	public static final String EXPORT = "finance:report:export";
	private static final String EXPENSE_READ = "finance:expense:read";
	private static final String LAB_READ = "finance:lab:read";

	private static final Set<String> STATUSES = Set.of("CREADA", "PENDIENTE_IMPRESION", "IMPRESION_REALIZADA", "EN_LABORATORIO",
			"RECIBIDA_LABORATORIO", "LISTA_PARA_ENTREGA", "ENTREGADA", "CANCELADA");
	private static final String LEGEND = "Reporte de gestión; no es contabilidad ni factura.";
	private static final String PROFIT_NOTE = "Utilidad neta no disponible: no hay períodos marcados como completos (RF-125, pendiente P-34). "
			+ "El resultado de caja es la diferencia de movimientos de dinero, no utilidad. Los saldos corresponden al momento de la consulta.";

	/** Filters shared by every report; each report reads only the ones that apply to it. */
	public record Filters(LocalDate from, LocalDate to, UUID patientId, UUID orderId, UUID methodId, String direction, LocalDate asOf,
			String status, UUID laboratoryId) {
	}

	public record ExportFile(String filename, byte[] content) {
	}

	private final ReportRepository repository;
	private final FinanceMoney money;
	private final FinanceClock clock;
	private final FinanceAudit audit;
	private final int maxRows;

	ReportService(ReportRepository repository, FinanceMoney money, FinanceClock clock, FinanceAudit audit,
			@Value("${sonrisa.finance.export-max-rows:50000}") int maxRows) {
		this.repository = repository;
		this.money = money;
		this.clock = clock;
		this.audit = audit;
		this.maxRows = Math.max(1, maxRows);
	}

	// ---- reports ---------------------------------------------------------------------------------------------------

	/** Everything still owed to the clinic, for the operational panel; the caller checks the permission. */
	@Transactional(readOnly = true)
	public String outstandingTotal() {
		return money.format(repository.receivable(null, null));
	}

	@Transactional(readOnly = true)
	public SummaryView summary(SonrisaUserDetails actor, Filters f) {
		require(actor, READ);
		return buildSummary(actor, f);
	}

	@Transactional(readOnly = true)
	public CashMovementsView cashMovements(SonrisaUserDetails actor, Filters f) {
		require(actor, READ);
		return buildCash(actor, f);
	}

	@Transactional(readOnly = true)
	public ReceivablesView receivables(SonrisaUserDetails actor, Filters f) {
		require(actor, RECEIVABLES);
		return buildReceivables(f);
	}

	@Transactional(readOnly = true)
	public ExpensesByCategoryView expensesByCategory(SonrisaUserDetails actor, Filters f) {
		requireAny(actor, READ, EXPENSE_READ);
		return buildExpenses(f);
	}

	@Transactional(readOnly = true)
	public LaboratoriesView laboratories(SonrisaUserDetails actor, Filters f) {
		require(actor, LAB_READ);
		require(actor, READ);
		return buildLaboratories(f);
	}

	@Transactional(readOnly = true)
	public OrdersView orders(SonrisaUserDetails actor, Filters f) {
		require(actor, READ);
		return buildOrders(f);
	}

	// ---- export ----------------------------------------------------------------------------------------------------

	/** One of {@code summary, cash-movements, receivables, expenses-by-category, laboratories, orders}. */
	@Transactional
	public ExportFile export(SonrisaUserDetails actor, String report, Filters f) {
		Map<String, Object> details = details(report, f);
		try {
			if (!actor.permissions().contains(EXPORT)) {
				throw new AccessDeniedException(EXPORT);
			}
			ReportTable table = switch (report) {
				case "summary" -> {
					require(actor, READ);
					yield summaryTable(buildSummary(actor, f), f);
				}
				case "cash-movements" -> {
					require(actor, READ);
					yield cashTable(buildCash(actor, f), f);
				}
				case "receivables" -> {
					require(actor, RECEIVABLES);
					yield receivablesTable(buildReceivables(f));
				}
				case "expenses-by-category" -> {
					requireAny(actor, READ, EXPENSE_READ);
					yield expensesTable(buildExpenses(f));
				}
				case "laboratories" -> {
					require(actor, LAB_READ);
					require(actor, READ);
					yield laboratoriesTable(buildLaboratories(f));
				}
				case "orders" -> {
					require(actor, READ);
					yield ordersTable(buildOrders(f), f);
				}
				default -> throw new FinanceException(HttpStatus.NOT_FOUND, "UNKNOWN_REPORT", "El reporte solicitado no existe.");
			};
			byte[] content = XlsxWriter.write(table, clock.now().toString(), LEGEND);
			details.put("rows", table.rows().size());
			audit.success(AuditEventType.FINANCE_REPORT_EXPORTED, actor, details);
			String filename = "reporte-" + report + "-" + clock.today().format(DateTimeFormatter.BASIC_ISO_DATE) + ".xlsx";
			return new ExportFile(filename, content);
		}
		catch (AccessDeniedException e) {
			details.put("code", "FORBIDDEN");
			audit.failure(AuditEventType.FINANCE_REPORT_EXPORTED, actor, details);
			throw e;
		}
		catch (FinanceException e) {
			if (!"UNKNOWN_REPORT".equals(e.code())) {
				details.put("code", e.code());
				audit.failure(AuditEventType.FINANCE_REPORT_EXPORTED, actor, details);
			}
			throw e;
		}
	}

	/** Identifiers and types only: whether a patient or order filter was used is recorded, never who. */
	private Map<String, Object> details(String report, Filters f) {
		Map<String, Object> d = new LinkedHashMap<>();
		d.put("report", report);
		put(d, "from", f.from());
		put(d, "to", f.to());
		put(d, "asOf", f.asOf());
		put(d, "status", f.status());
		put(d, "direction", f.direction());
		put(d, "methodId", f.methodId());
		put(d, "laboratoryId", f.laboratoryId());
		d.put("byPatient", f.patientId() != null);
		d.put("byOrder", f.orderId() != null);
		return d;
	}

	private static void put(Map<String, Object> map, String key, Object value) {
		if (value != null) {
			map.put(key, value.toString());
		}
	}

	// ---- builders --------------------------------------------------------------------------------------------------

	private SummaryView buildSummary(SonrisaUserDetails actor, Filters f) {
		Period period = period(f);
		Instant from = start(period.from());
		Instant to = start(period.to().plusDays(1));
		UUID patient = f.patientId();
		UUID order = f.orderId();
		boolean scoped = patient != null || order != null;
		boolean labSection = !scoped && actor.permissions().contains(LAB_READ);

		var accrued = repository.accrued(from, to, patient, order);
		LedgerTotals ledger = order != null ? repository.ledgerOfOrder(order, from, to)
				: patient != null ? repository.ledgerOfPatient(patient, from, to) : repository.ledger(from, to);
		BigDecimal received = ledger.of("PAYMENT");
		BigDecimal reversals = ledger.of("PAYMENT_REVERSAL");
		BigDecimal refunds = order != null ? null : ledger.of("REFUND");
		BigDecimal net = received.subtract(reversals).subtract(refunds == null ? BigDecimal.ZERO : refunds);
		// expenses and laboratory payments are shown only to who may read them (finance:expense:read / finance:lab:read)
		boolean expensesVisible = !scoped && actor.permissions().contains(EXPENSE_READ);
		BigDecimal expenses = expensesVisible ? ledger.of("EXPENSE").subtract(ledger.of("EXPENSE_VOID")) : null;
		BigDecimal labPayments = labSection ? ledger.of("LAB_PAYMENT").subtract(ledger.of("LAB_PAYMENT_VOID")) : null;
		BigDecimal cashResult = labSection && expensesVisible ? net.subtract(expenses).subtract(labPayments) : null;

		BigDecimal credit = order != null ? null : repository.credit(patient);
		Balances balances = new Balances(money.format(repository.receivable(patient, order)), fmt(credit),
				labSection ? money.format(repository.labPayable()) : null);
		Completeness completeness = new Completeness(labSection ? repository.missingLabCosts() : null, false, PROFIT_NOTE);
		return new SummaryView(period, new Accrued(money.format(accrued.agreed()), money.format(accrued.adjustments()), accrued.orders()),
				new Cash(money.format(received), money.format(reversals), fmt(refunds), money.format(net), fmt(expenses), fmt(labPayments),
						fmt(cashResult)),
				balances, completeness, labSection);
	}

	private CashMovementsView buildCash(SonrisaUserDetails actor, Filters f) {
		Period period = period(f);
		String direction = direction(f.direction());
		var days = repository.cashDays(start(period.from()), start(period.to().plusDays(1)), zone().getId(), f.methodId(), direction,
				actor.permissions().contains(EXPENSE_READ), actor.permissions().contains(LAB_READ), maxRows + 1);
		tooLarge(days.size());
		BigDecimal in = BigDecimal.ZERO;
		BigDecimal out = BigDecimal.ZERO;
		List<CashRow> rows = new ArrayList<>();
		for (var d : days) {
			in = in.add(d.in());
			out = out.add(d.out());
			rows.add(new CashRow(d.day(), d.method(), money.format(d.in()), money.format(d.out()), money.format(d.in().subtract(d.out()))));
		}
		return new CashMovementsView(period, rows, new CashTotals(money.format(in), money.format(out), money.format(in.subtract(out))));
	}

	private ReceivablesView buildReceivables(Filters f) {
		LocalDate asOf = f.asOf() == null ? clock.today() : f.asOf();
		var found = repository.receivables(start(asOf.plusDays(1)), maxRows + 1);
		tooLarge(found.size());
		String[] names = { "0-30", "31-60", "61-90", "90+" };
		BigDecimal[] sums = { BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO };
		long[] counts = new long[4];
		BigDecimal total = BigDecimal.ZERO;
		List<ReceivableRow> rows = new ArrayList<>();
		for (var r : found) {
			long age = Math.max(0, ChronoUnit.DAYS.between(r.createdAt().atZone(zone()).toLocalDate(), asOf));
			int bucket = age <= 30 ? 0 : age <= 60 ? 1 : age <= 90 ? 2 : 3;
			sums[bucket] = sums[bucket].add(r.outstanding());
			counts[bucket]++;
			total = total.add(r.outstanding());
			rows.add(new ReceivableRow(r.patientId(), r.patientName(), r.orderId(), r.number(), r.status(), money.format(r.agreed()),
					money.format(r.applied()), money.format(r.outstanding()), age, names[bucket]));
		}
		List<BucketTotal> buckets = new ArrayList<>();
		for (int i = 0; i < 4; i++) {
			buckets.add(new BucketTotal(names[i], money.format(sums[i]), counts[i]));
		}
		var credits = repository.credits(maxRows + 1);
		tooLarge(credits.size());
		return new ReceivablesView(asOf, rows, buckets, money.format(total),
				credits.stream().map(c -> new CreditRow(c.patientId(), c.patientName(), money.format(c.credit()))).toList());
	}

	private ExpensesByCategoryView buildExpenses(Filters f) {
		Period period = period(f);
		var found = repository.expensesByCategory(period.from(), period.to());
		BigDecimal total = BigDecimal.ZERO;
		long voided = 0;
		List<CategoryRow> rows = new ArrayList<>();
		for (var c : found) {
			total = total.add(c.total());
			voided += c.voided();
			rows.add(new CategoryRow(c.id(), c.label(), money.format(c.total()), c.count()));
		}
		return new ExpensesByCategoryView(period, rows, money.format(total), voided);
	}

	private LaboratoriesView buildLaboratories(Filters f) {
		Period period = period(f);
		var found = repository.laboratories(start(period.from()), start(period.to().plusDays(1)), f.laboratoryId());
		BigDecimal cost = BigDecimal.ZERO;
		BigDecimal paid = BigDecimal.ZERO;
		BigDecimal outstanding = BigDecimal.ZERO;
		BigDecimal inPeriod = BigDecimal.ZERO;
		List<LaboratoryRow> rows = new ArrayList<>();
		for (var l : found) {
			cost = cost.add(l.cost());
			paid = paid.add(l.paid());
			outstanding = outstanding.add(l.outstanding());
			inPeriod = inPeriod.add(l.paymentsInPeriod());
			rows.add(new LaboratoryRow(l.id(), l.name(), money.format(l.cost()), money.format(l.paid()), money.format(l.outstanding()),
					money.format(l.unapplied()), money.format(l.paymentsInPeriod())));
		}
		return new LaboratoriesView(period, rows, money.format(cost), money.format(paid), money.format(outstanding), money.format(inPeriod));
	}

	private OrdersView buildOrders(Filters f) {
		Period period = period(f);
		String status = f.status() == null || f.status().isBlank() ? null : f.status().strip().toUpperCase();
		if (status != null && !STATUSES.contains(status)) {
			throw FinanceException.invalid("El estado de la orden no es válido.");
		}
		var found = repository.orders(start(period.from()), start(period.to().plusDays(1)), status, f.patientId(), maxRows + 1);
		tooLarge(found.size());
		BigDecimal agreed = BigDecimal.ZERO;
		BigDecimal applied = BigDecimal.ZERO;
		BigDecimal outstanding = BigDecimal.ZERO;
		List<OrderRow> rows = new ArrayList<>();
		for (var o : found) {
			// a cancelled order owes nothing: its balance is not receivable
			BigDecimal owed = "CANCELADA".equals(o.status()) ? BigDecimal.ZERO : o.outstanding();
			agreed = agreed.add(o.agreed());
			applied = applied.add(o.applied());
			outstanding = outstanding.add(owed);
			rows.add(new OrderRow(o.orderId(), o.number(), o.patientId(), o.patientName(), o.status(), money.format(o.agreed()),
					money.format(o.applied()), money.format(owed), o.createdAt()));
		}
		return new OrdersView(period, rows, money.format(agreed), money.format(applied), money.format(outstanding));
	}

	// ---- tables of the export --------------------------------------------------------------------------------------

	private ReportTable summaryTable(SummaryView v, Filters f) {
		List<List<Object>> rows = new ArrayList<>();
		rows.add(row("Acumulado (valor acordado, NO es dinero recibido)", "Valor acordado de las órdenes creadas", dec(v.accrued().agreedValue())));
		rows.add(row("Acumulado (valor acordado, NO es dinero recibido)", "Ajustes incluidos en el valor acordado", dec(v.accrued().adjustments())));
		rows.add(row("Acumulado (valor acordado, NO es dinero recibido)", "Órdenes creadas", v.accrued().ordersCount()));
		Cash c = v.cash();
		rows.add(row("Caja (movimientos efectivos de dinero)", "Recibido", dec(c.received())));
		rows.add(row("Caja (movimientos efectivos de dinero)", "Reversiones de pagos", dec(c.reversals())));
		rows.add(row("Caja (movimientos efectivos de dinero)", "Devoluciones", dec(c.refunds())));
		rows.add(row("Caja (movimientos efectivos de dinero)", "Recibido neto", dec(c.netReceived())));
		rows.add(row("Caja (movimientos efectivos de dinero)", "Gastos", dec(c.expenses())));
		rows.add(row("Caja (movimientos efectivos de dinero)", "Pagos a laboratorios", dec(c.labPayments())));
		rows.add(row("Caja (movimientos efectivos de dinero)", "Resultado de caja (no es utilidad)", dec(c.cashResult())));
		rows.add(row("Saldos (al momento de la consulta)", "Por cobrar", dec(v.balances().receivable())));
		rows.add(row("Saldos (al momento de la consulta)", "Saldo a favor de pacientes", dec(v.balances().credit())));
		rows.add(row("Saldos (al momento de la consulta)", "Por pagar a laboratorios", dec(v.balances().labPayable())));
		rows.add(row("Integridad", "Trabajos de laboratorio sin costo registrado", v.completeness().missingLabCosts()));
		rows.add(row("Integridad", "Utilidad neta", "No disponible"));
		return new ReportTable("Resumen financiero", filterLines(f, true), List.of("Sección", "Concepto", "Valor"), rows);
	}

	private ReportTable cashTable(CashMovementsView v, Filters f) {
		List<List<Object>> rows = new ArrayList<>();
		for (CashRow r : v.rows()) {
			rows.add(row(r.date().toString(), r.method(), dec(r.in()), dec(r.out()), dec(r.net())));
		}
		rows.add(row("Total", null, dec(v.totals().in()), dec(v.totals().out()), dec(v.totals().net())));
		return new ReportTable("Libro de caja", filterLines(f, true), List.of("Fecha", "Medio", "Entradas", "Salidas", "Neto"), rows);
	}

	private ReportTable receivablesTable(ReceivablesView v) {
		List<List<Object>> rows = new ArrayList<>();
		for (ReceivableRow r : v.rows()) {
			rows.add(row(r.patientName(), r.orderNumber(), r.status(), dec(r.agreedAmount()), dec(r.appliedAmount()), dec(r.outstanding()),
					r.ageDays(), r.bucket()));
		}
		rows.add(row("Total por cobrar", null, null, null, null, dec(v.totalOutstanding()), null, null));
		for (BucketTotal b : v.buckets()) {
			rows.add(row("Rango " + b.bucket() + " días", null, null, null, null, dec(b.outstanding()), b.orders(), b.bucket()));
		}
		for (CreditRow c : v.creditBalances()) {
			rows.add(row("Saldo a favor: " + c.patientName(), null, null, null, null, dec(c.credit()), null, null));
		}
		return new ReportTable("Cartera", List.of("Corte: " + v.asOf()),
				List.of("Paciente", "Orden", "Estado", "Valor acordado", "Aplicado", "Saldo", "Antigüedad (días)", "Rango"), rows);
	}

	private ReportTable expensesTable(ExpensesByCategoryView v) {
		List<List<Object>> rows = new ArrayList<>();
		for (CategoryRow r : v.rows()) {
			rows.add(row(r.category(), dec(r.total()), r.count()));
		}
		rows.add(row("Total (anulados excluidos)", dec(v.total()), null));
		rows.add(row("Gastos anulados", null, v.voidedCount()));
		return new ReportTable("Gastos por categoría", List.of("Período: " + v.period().from() + " a " + v.period().to()),
				List.of("Categoría", "Total", "Gastos"), rows);
	}

	private ReportTable laboratoriesTable(LaboratoriesView v) {
		List<List<Object>> rows = new ArrayList<>();
		for (LaboratoryRow r : v.rows()) {
			rows.add(row(r.laboratory(), dec(r.costRegistered()), dec(r.paid()), dec(r.outstanding()), dec(r.unappliedPayments()),
					dec(r.paymentsInPeriod())));
		}
		rows.add(row("Total", dec(v.totalCostRegistered()), dec(v.totalPaid()), dec(v.totalOutstanding()), null, dec(v.totalPaymentsInPeriod())));
		return new ReportTable("Laboratorios", List.of("Período de pagos: " + v.period().from() + " a " + v.period().to()),
				List.of("Laboratorio", "Costo registrado", "Pagado", "Pendiente (obligación)", "Pagos sin asignar", "Pagos del período"), rows);
	}

	private ReportTable ordersTable(OrdersView v, Filters f) {
		List<List<Object>> rows = new ArrayList<>();
		for (OrderRow r : v.rows()) {
			rows.add(row(r.number(), r.patientName(), r.status(), r.createdAt().atZone(zone()).toLocalDate().toString(), dec(r.agreedAmount()),
					dec(r.appliedAmount()), dec(r.outstanding())));
		}
		rows.add(row("Total", null, null, null, dec(v.totalAgreed()), dec(v.totalApplied()), dec(v.totalOutstanding())));
		return new ReportTable("Órdenes de trabajo", filterLines(f, true),
				List.of("Orden", "Paciente", "Estado", "Creada", "Valor acordado", "Aplicado", "Saldo"), rows);
	}

	private List<String> filterLines(Filters f, boolean withPeriod) {
		List<String> lines = new ArrayList<>();
		if (withPeriod) {
			Period p = period(f);
			lines.add("Período: " + p.from() + " a " + p.to());
		}
		if (f.patientId() != null) {
			lines.add("Filtro: un paciente");
		}
		if (f.orderId() != null) {
			lines.add("Filtro: una orden");
		}
		if (f.methodId() != null) {
			lines.add("Filtro: un medio de pago");
		}
		if (f.direction() != null && !f.direction().isBlank()) {
			lines.add("Filtro: dirección " + f.direction().strip().toUpperCase());
		}
		if (f.status() != null && !f.status().isBlank()) {
			lines.add("Filtro: estado " + f.status().strip().toUpperCase());
		}
		return lines;
	}

	// ---- helpers ---------------------------------------------------------------------------------------------------

	private static List<Object> row(Object... cells) {
		return new ArrayList<>(java.util.Arrays.asList(cells));
	}

	private static BigDecimal dec(String value) {
		return value == null ? null : new BigDecimal(value);
	}

	private String fmt(BigDecimal value) {
		return value == null ? null : money.format(value);
	}

	/** The period defaults to the current month up to today; both limits are inclusive dates of the clinic zone. */
	private Period period(Filters f) {
		LocalDate today = clock.today();
		LocalDate to = f.to() == null ? today : f.to();
		LocalDate from = f.from() == null ? to.withDayOfMonth(1) : f.from();
		if (from.isAfter(to)) {
			throw FinanceException.invalid("La fecha inicial no puede ser posterior a la final.");
		}
		return new Period(from, to);
	}

	private static String direction(String raw) {
		if (raw == null || raw.isBlank()) {
			return null;
		}
		String value = raw.strip().toUpperCase();
		if (!value.equals("IN") && !value.equals("OUT")) {
			throw FinanceException.invalid("La dirección debe ser IN u OUT.");
		}
		return value;
	}

	private ZoneId zone() {
		return clock.zone();
	}

	private Instant start(LocalDate day) {
		return day.atStartOfDay(zone()).toInstant();
	}

	private void tooLarge(int size) {
		if (size > maxRows) {
			throw new FinanceException(HttpStatus.UNPROCESSABLE_ENTITY, "REPORT_TOO_LARGE",
					"El reporte supera " + maxRows + " filas. Reduzca el período o aplique más filtros.");
		}
	}

	private static void require(SonrisaUserDetails actor, String permission) {
		if (!actor.permissions().contains(permission)) {
			throw new AccessDeniedException(permission);
		}
	}

	private static void requireAny(SonrisaUserDetails actor, String... permissions) {
		for (String permission : permissions) {
			if (actor.permissions().contains(permission)) {
				return;
			}
		}
		throw new AccessDeniedException(permissions[0]);
	}
}
