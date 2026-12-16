package com.sonrisa.finance.reports.application;

import java.util.List;

/**
 * A report laid out as one flat sheet: title, applied filters, header and rows. Cells are {@link String} (text), {@link java.math.BigDecimal}
 * (money, written with {@code toPlainString()}, never a float) or {@link Long} (counts); {@code null} is an empty cell.
 */
public record ReportTable(String title, List<String> filters, List<String> header, List<List<Object>> rows) {
}
