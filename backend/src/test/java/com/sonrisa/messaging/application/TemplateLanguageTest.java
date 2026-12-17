package com.sonrisa.messaging.application;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.sonrisa.messaging.domain.TemplateLanguage;

class TemplateLanguageTest {

	@Test
	void bothSpellingsOfARegionalLanguageTryTheRegionalFormThenTheBase() {
		assertThat(TemplateLanguage.candidates("es-CO")).isEqualTo(List.of("es_CO", "es"));
		assertThat(TemplateLanguage.candidates("es_co")).isEqualTo(List.of("es_CO", "es"));
		assertThat(TemplateLanguage.candidates("ES")).isEqualTo(List.of("es"));
		assertThat(TemplateLanguage.candidates(" en-US ")).isEqualTo(List.of("en_US", "en"));
	}

	@Test
	void anEmptyLanguageHasNoCandidates() {
		assertThat(TemplateLanguage.candidates(null)).isEmpty();
		assertThat(TemplateLanguage.candidates("  ")).isEmpty();
	}
}
