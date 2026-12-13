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

	@Bean
	@Primary
	FieldMapProvider syntheticFieldMaps() {
		return code -> code != null && code.startsWith(PREFIX)
				? Optional.of(alteredMap ? SyntheticFormPdf.alteredIssuanceConfig() : SyntheticFormPdf.issuanceConfig()) : Optional.empty();
	}

	@Bean
	@Primary
	BasePdfProvider syntheticBasePdf() {
		return docx -> SyntheticFormPdf.build();
	}
}
