package com.sonrisa.finance.reports.web;

import java.time.LocalDate;
import java.util.UUID;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.sonrisa.finance.reports.application.ReportService;
import com.sonrisa.finance.reports.application.ReportService.ExportFile;
import com.sonrisa.finance.reports.application.ReportService.Filters;
import com.sonrisa.finance.reports.domain.ReportViews.CashMovementsView;
import com.sonrisa.finance.reports.domain.ReportViews.ExpensesByCategoryView;
import com.sonrisa.finance.reports.domain.ReportViews.LaboratoriesView;
import com.sonrisa.finance.reports.domain.ReportViews.OrdersView;
import com.sonrisa.finance.reports.domain.ReportViews.ReceivablesView;
import com.sonrisa.finance.reports.domain.ReportViews.SummaryView;
import com.sonrisa.identity.domain.SonrisaUserDetails;

/** Management reports and their Excel export (read only). Authorization is enforced in {@link ReportService}; every GET is side-effect free. */
@RestController
@RequestMapping("/api/finance/reports")
class ReportController {

	private static final MediaType XLSX = MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");

	private final ReportService reports;

	ReportController(ReportService reports) {
		this.reports = reports;
	}

	@GetMapping("/summary")
	SummaryView summary(@AuthenticationPrincipal SonrisaUserDetails actor, @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
			@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to, @RequestParam(required = false) UUID patientId,
			@RequestParam(required = false) UUID orderId) {
		return reports.summary(actor, new Filters(from, to, patientId, orderId, null, null, null, null, null));
	}

	@GetMapping("/cash-movements")
	CashMovementsView cashMovements(@AuthenticationPrincipal SonrisaUserDetails actor,
			@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
			@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to, @RequestParam(required = false) UUID method,
			@RequestParam(required = false) String direction) {
		return reports.cashMovements(actor, new Filters(from, to, null, null, method, direction, null, null, null));
	}

	@GetMapping("/receivables")
	ReceivablesView receivables(@AuthenticationPrincipal SonrisaUserDetails actor,
			@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate asOf) {
		return reports.receivables(actor, new Filters(null, null, null, null, null, null, asOf, null, null));
	}

	@GetMapping("/expenses-by-category")
	ExpensesByCategoryView expensesByCategory(@AuthenticationPrincipal SonrisaUserDetails actor,
			@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
			@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
		return reports.expensesByCategory(actor, new Filters(from, to, null, null, null, null, null, null, null));
	}

	@GetMapping("/laboratories")
	LaboratoriesView laboratories(@AuthenticationPrincipal SonrisaUserDetails actor,
			@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
			@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
			@RequestParam(required = false) UUID laboratoryId) {
		return reports.laboratories(actor, new Filters(from, to, null, null, null, null, null, null, laboratoryId));
	}

	@GetMapping("/orders")
	OrdersView orders(@AuthenticationPrincipal SonrisaUserDetails actor, @RequestParam(required = false) String status,
			@RequestParam(required = false) UUID patientId, @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
			@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
		return reports.orders(actor, new Filters(from, to, patientId, null, null, null, null, status, null));
	}

	/** Every export accepts the union of the filters of the reports; each report uses the ones that apply to it. */
	@GetMapping("/{report}/export")
	ResponseEntity<byte[]> export(@AuthenticationPrincipal SonrisaUserDetails actor, @PathVariable String report,
			@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
			@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
			@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate asOf,
			@RequestParam(required = false) UUID patientId, @RequestParam(required = false) UUID orderId,
			@RequestParam(required = false) UUID method, @RequestParam(required = false) String direction,
			@RequestParam(required = false) String status, @RequestParam(required = false) UUID laboratoryId) {
		ExportFile file = reports.export(actor, report, new Filters(from, to, patientId, orderId, method, direction, asOf, status, laboratoryId));
		return ResponseEntity.ok().contentType(XLSX).cacheControl(CacheControl.noStore())
				.header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(file.filename()).build().toString())
				.body(file.content());
	}
}
