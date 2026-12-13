package com.sonrisa.documents.conversion;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * DOCX to PDF conversion with LibreOffice. One external process per document (never a long-lived instance): the Fase 0
 * experiment showed a reused instance stalling after 15 documents on Windows.
 *
 * @param sofficePath explicit path to {@code soffice}; empty means auto-discovery (Windows/Linux standard locations, PATH)
 */
@ConfigurationProperties("sonrisa.documents.conversion")
public record ConversionProperties(
		@DefaultValue("") String sofficePath,
		@DefaultValue("90s") Duration timeout,
		@DefaultValue("2") int maxConcurrent,
		@DefaultValue("30s") Duration queueWait,
		@DefaultValue("") String workDir) {

	public ConversionProperties {
		if (timeout == null || timeout.isNegative() || timeout.isZero()) {
			throw new IllegalArgumentException("conversion timeout must be positive");
		}
		if (maxConcurrent < 1 || maxConcurrent > 8) {
			throw new IllegalArgumentException("maxConcurrent must be between 1 and 8");
		}
	}

	public static ConversionProperties defaults() {
		return new ConversionProperties("", Duration.ofSeconds(90), 2, Duration.ofSeconds(30), "");
	}
}
