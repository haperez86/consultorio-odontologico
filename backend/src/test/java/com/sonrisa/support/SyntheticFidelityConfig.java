package com.sonrisa.support;

import java.util.Optional;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

import com.sonrisa.documents.fidelity.BasePdfProvider;
import com.sonrisa.documents.fidelity.FieldMapProvider;
import com.sonrisa.documents.overlay.SyntheticFormPdf;

/**
 * Lets templates whose code starts with {@code FID_} use the fidelity path against an invented one-page form, so the
 * integration tests do not depend on LibreOffice. Other templates keep using the structured renderer.
 */
@TestConfiguration
public class SyntheticFidelityConfig {

	public static final String PREFIX = "FID_";

	/** Lets a test simulate that the reviewed map of the format changed after a document was issued. */
	public static volatile boolean alteredMap = false;

	/** How many times a DOCX was converted: from V18 issuing must read the persisted base PDF and never convert again. */
	public static final java.util.concurrent.atomic.AtomicInteger conversions = new java.util.concurrent.atomic.AtomicInteger();

	@Bean
	@Primary
	FieldMapProvider syntheticFieldMaps() {
		return code -> code == null || !code.startsWith(PREFIX) ? Optional.empty()
				: code.startsWith(PREFIX + "RECREQ") ? Optional.of(SyntheticFormPdf.withRecordNumber(true))
				: code.startsWith(PREFIX + "ARCH") ? Optional.of(SyntheticFormPdf.withArchSelection())
				: code.startsWith(PREFIX + "RECOPT") ? Optional.of(SyntheticFormPdf.withRecordNumber(false))
				: Optional.of(alteredMap ? SyntheticFormPdf.alteredIssuanceConfig() : SyntheticFormPdf.issuanceConfig());
	}

	@Bean
	@Primary
	BasePdfProvider syntheticBasePdf() {
		return docx -> {
			conversions.incrementAndGet();
			return SyntheticFormPdf.build();
		};
	}
}
