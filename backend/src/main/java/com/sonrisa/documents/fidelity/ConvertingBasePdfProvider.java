package com.sonrisa.documents.fidelity;

import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.stereotype.Component;

import com.sonrisa.documents.conversion.ConversionException;
import com.sonrisa.documents.conversion.LibreOfficeConverter;
import com.sonrisa.documents.importer.DocxPackageValidator;

/**
 * Converts with LibreOffice and keeps the last few results by DOCX hash: the same original always gives the same base PDF,
 * so a preview followed by issuing converts once. The cache lives in memory only and holds no patient data (the base PDF is
 * the blank format).
 */
@Component
class ConvertingBasePdfProvider implements BasePdfProvider {

	private static final int MAX_ENTRIES = 8;

	private final LibreOfficeConverter converter;
	private final Map<String, byte[]> cache = new LinkedHashMap<>(16, 0.75f, true) {
		@Override
		protected boolean removeEldestEntry(Map.Entry<String, byte[]> eldest) {
			return size() > MAX_ENTRIES;
		}
	};

	ConvertingBasePdfProvider(LibreOfficeConverter converter) {
		this.converter = converter;
	}

	@Override
	public String converterName() {
		return "LibreOffice headless (writer_pdf_Export)";
	}

	@Override
	public byte[] basePdf(byte[] originalDocx) {
		String key = DocxPackageValidator.sha256(originalDocx);
		synchronized (cache) {
			byte[] hit = cache.get(key);
			if (hit != null) {
				return hit;
			}
		}
		byte[] pdf;
		try {
			pdf = converter.convert(originalDocx).pdf();
		}
		catch (ConversionException ex) {
			throw new IllegalStateException("The original format could not be converted to PDF (" + ex.reason() + ").", ex);
		}
		synchronized (cache) {
			cache.put(key, pdf);
		}
		return pdf;
	}
}
