package com.sonrisa.finance.reports;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import javax.xml.parsers.DocumentBuilderFactory;

import org.junit.jupiter.api.Test;

import com.sonrisa.finance.reports.application.ReportTable;
import com.sonrisa.finance.reports.application.XlsxWriter;

/** The minimal XLSX writer: a valid package, exact numbers, escaped text and neutralized formulas. No Spring context. */
class XlsxWriterTest {

	private static Map<String, String> unzip(byte[] bytes) throws Exception {
		Map<String, String> entries = new HashMap<>();
		try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(bytes))) {
			for (ZipEntry e = zip.getNextEntry(); e != null; e = zip.getNextEntry()) {
				entries.put(e.getName(), new String(zip.readAllBytes(), StandardCharsets.UTF_8));
			}
		}
		return entries;
	}

	private static List<Object> row(Object... cells) {
		return new ArrayList<>(Arrays.asList(cells));
	}

	@Test
	void writesAValidPackageWithWellFormedXmlAndExactMoney() throws Exception {
		ReportTable table = new ReportTable("Resumen", List.of("Período: 2026-12-01 a 2026-12-15"), List.of("Concepto", "Valor", "Cantidad"),
				List.of(row("Recibido", new BigDecimal("1250.50"), 3L), row("Total", new BigDecimal("700000"), null)));
		Map<String, String> entries = unzip(XlsxWriter.write(table, "2026-12-15T10:00:00Z", "Reporte de gestión; no es contabilidad ni factura."));

		assertThat(entries).containsKeys("[Content_Types].xml", "_rels/.rels", "xl/workbook.xml", "xl/_rels/workbook.xml.rels", "xl/styles.xml",
				"xl/worksheets/sheet1.xml");
		for (String xml : entries.values()) {
			DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)));
		}
		String sheet = entries.get("xl/worksheets/sheet1.xml");
		assertThat(sheet).contains("<v>1250.50</v>", "<v>700000</v>", "<v>3</v>").contains("Reporte de gestión; no es contabilidad ni factura.")
				.contains("Período: 2026-12-01 a 2026-12-15").contains("Generado: 2026-12-15T10:00:00Z");
		assertThat(entries.get("xl/workbook.xml")).contains("name=\"Resumen\"");
	}

	@Test
	void textThatCouldBeAFormulaIsNeutralizedAndMarkupIsEscaped() throws Exception {
		ReportTable table = new ReportTable("Prueba <x>", List.of(), List.of("Texto"), List.of(row("=1+1"), row("+SUM(A1)"), row("-2"), row("@cmd"),
				row("a & <b> \"c\""), row("normal"), row("bad\u0001char")));
		Map<String, String> entries = unzip(XlsxWriter.write(table, "now", "legend"));
		String sheet = entries.get("xl/worksheets/sheet1.xml");

		assertThat(sheet).contains(">&apos;=1+1<", ">&apos;+SUM(A1)<", ">&apos;-2<", ">&apos;@cmd<").contains("a &amp; &lt;b&gt; &quot;c&quot;").contains(">normal<")
				.contains(">badchar<").doesNotContain("\u0001").doesNotContain("<f>");
		assertThat(entries.get("xl/workbook.xml")).contains("name=\"Prueba &lt;x&gt;\"");
		DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(new ByteArrayInputStream(sheet.getBytes(StandardCharsets.UTF_8)));
	}
}
