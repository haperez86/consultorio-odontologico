package com.sonrisa.finance.reports.application;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Minimal XLSX writer (one sheet) built with {@link ZipOutputStream} and plain XML, because the project has no spreadsheet library and the
 * environment is offline. Numbers are written with {@code BigDecimal.toPlainString()} (never a float); text is XML escaped and a text that
 * starts with {@code = + - @} (or a tab or carriage return) is prefixed with an apostrophe so a spreadsheet never evaluates it as a formula.
 */
public final class XlsxWriter {

	private static final String NS = "http://schemas.openxmlformats.org/spreadsheetml/2006/main";
	private static final int MAX_SHEET_NAME = 31;
	/** Style indexes of styles.xml: 0 default, 1 bold, 2 money (#,##0.00). */
	private static final int BOLD = 1;
	private static final int MONEY = 2;

	private XlsxWriter() {
	}

	/** Title, generation line, filters, legend, blank row, header and rows. */
	public static byte[] write(ReportTable table, String generatedAt, String legend) {
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		try (ZipOutputStream zip = new ZipOutputStream(out, StandardCharsets.UTF_8)) {
			entry(zip, "[Content_Types].xml", """
					<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
					<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/><Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/><Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/><Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/></Types>""");
			entry(zip, "_rels/.rels", """
					<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
					<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/></Relationships>""");
			entry(zip, "xl/workbook.xml", "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n<workbook xmlns=\"" + NS
					+ "\" xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\"><sheets><sheet name=\""
					+ escape(sheetName(table.title())) + "\" sheetId=\"1\" r:id=\"rId1\"/></sheets></workbook>");
			entry(zip, "xl/_rels/workbook.xml.rels", """
					<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
					<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/><Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/></Relationships>""");
			entry(zip, "xl/styles.xml", "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n<styleSheet xmlns=\"" + NS
					+ "\"><fonts count=\"2\"><font><sz val=\"11\"/><name val=\"Calibri\"/></font><font><b/><sz val=\"11\"/><name val=\"Calibri\"/></font></fonts>"
					+ "<fills count=\"2\"><fill><patternFill patternType=\"none\"/></fill><fill><patternFill patternType=\"gray125\"/></fill></fills>"
					+ "<borders count=\"1\"><border><left/><right/><top/><bottom/><diagonal/></border></borders>"
					+ "<cellStyleXfs count=\"1\"><xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\"/></cellStyleXfs>"
					+ "<cellXfs count=\"3\"><xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\"/>"
					+ "<xf numFmtId=\"0\" fontId=\"1\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyFont=\"1\"/>"
					+ "<xf numFmtId=\"4\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyNumberFormat=\"1\"/></cellXfs></styleSheet>");
			entry(zip, "xl/worksheets/sheet1.xml", sheet(table, generatedAt, legend));
		}
		catch (IOException e) {
			throw new UncheckedIOException(e);
		}
		return out.toByteArray();
	}

	private static String sheet(ReportTable table, String generatedAt, String legend) {
		StringBuilder xml = new StringBuilder(4096);
		xml.append("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n<worksheet xmlns=\"").append(NS).append("\"><sheetData>");
		int row = 1;
		row = textRow(xml, row, table.title(), BOLD);
		row = textRow(xml, row, "Generado: " + generatedAt, 0);
		for (String filter : table.filters()) {
			row = textRow(xml, row, filter, 0);
		}
		row = textRow(xml, row, legend, 0);
		row++; // blank row
		xml.append("<row r=\"").append(row).append("\">");
		for (int c = 0; c < table.header().size(); c++) {
			text(xml, c, row, table.header().get(c), BOLD);
		}
		xml.append("</row>");
		row++;
		for (List<Object> cells : table.rows()) {
			xml.append("<row r=\"").append(row).append("\">");
			for (int c = 0; c < cells.size(); c++) {
				Object cell = cells.get(c);
				if (cell instanceof BigDecimal money) {
					number(xml, c, row, money.toPlainString(), MONEY);
				}
				else if (cell instanceof Long || cell instanceof Integer) {
					number(xml, c, row, cell.toString(), 0);
				}
				else if (cell != null) {
					text(xml, c, row, cell.toString(), 0);
				}
			}
			xml.append("</row>");
			row++;
		}
		return xml.append("</sheetData></worksheet>").toString();
	}

	private static int textRow(StringBuilder xml, int row, String value, int style) {
		xml.append("<row r=\"").append(row).append("\">");
		text(xml, 0, row, value, style);
		xml.append("</row>");
		return row + 1;
	}

	private static void number(StringBuilder xml, int col, int row, String plain, int style) {
		xml.append("<c r=\"").append(ref(col, row)).append('"');
		if (style != 0) {
			xml.append(" s=\"").append(style).append('"');
		}
		xml.append("><v>").append(plain).append("</v></c>");
	}

	private static void text(StringBuilder xml, int col, int row, String value, int style) {
		xml.append("<c r=\"").append(ref(col, row)).append("\" t=\"inlineStr\"");
		if (style != 0) {
			xml.append(" s=\"").append(style).append('"');
		}
		xml.append("><is><t xml:space=\"preserve\">").append(escape(neutralize(value))).append("</t></is></c>");
	}

	/** A text that a spreadsheet could read as a formula gets a leading apostrophe. */
	static String neutralize(String value) {
		if (value == null || value.isEmpty()) {
			return "";
		}
		char first = value.charAt(0);
		return first == '=' || first == '+' || first == '-' || first == '@' || first == '\t' || first == '\r' ? "'" + value : value;
	}

	static String escape(String value) {
		StringBuilder out = new StringBuilder(value.length() + 8);
		for (int i = 0; i < value.length(); i++) {
			char ch = value.charAt(i);
			switch (ch) {
				case '&' -> out.append("&amp;");
				case '<' -> out.append("&lt;");
				case '>' -> out.append("&gt;");
				case '"' -> out.append("&quot;");
				case '\'' -> out.append("&apos;");
				default -> {
					// characters that are not valid in XML 1.0 are dropped
					boolean valid = ch == '\t' || ch == '\n' || ch == '\r' || (ch >= 0x20 && ch <= 0xD7FF) || (ch >= 0xE000 && ch <= 0xFFFD)
							|| Character.isSurrogate(ch);
					if (valid) {
						out.append(ch);
					}
				}
			}
		}
		return out.toString();
	}

	private static String sheetName(String title) {
		String clean = title == null ? "Reporte" : title.replaceAll("[\\\\/?*\\[\\]:]", " ").strip();
		if (clean.isEmpty()) {
			clean = "Reporte";
		}
		return clean.length() > MAX_SHEET_NAME ? clean.substring(0, MAX_SHEET_NAME) : clean;
	}

	private static String ref(int col, int row) {
		StringBuilder name = new StringBuilder();
		int n = col;
		do {
			name.insert(0, (char) ('A' + n % 26));
			n = n / 26 - 1;
		}
		while (n >= 0);
		return name.append(row).toString();
	}

	private static void entry(ZipOutputStream zip, String name, String content) throws IOException {
		zip.putNextEntry(new ZipEntry(name));
		zip.write(content.getBytes(StandardCharsets.UTF_8));
		zip.closeEntry();
	}
}
