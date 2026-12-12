package com.sonrisa.patient;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;

import org.junit.jupiter.api.Test;

import com.sonrisa.patient.domain.Patient;
import com.sonrisa.patient.domain.TextNormalizer;

class TextNormalizerTest {

	@Test
	void plainRemovesAccentsCaseAndExtraSpaces() {
		assertThat(TextNormalizer.plain("  José   ÁNGEL  Núñez ")).isEqualTo("jose angel nunez");
		assertThat(TextNormalizer.plain(null)).isEmpty();
	}

	@Test
	void documentNumberDropsSpacesDotsAndHyphensAndUppercases() {
		assertThat(TextNormalizer.documentNumber("98.765-432 ab")).isEqualTo("98765432AB");
		assertThat(TextNormalizer.documentNumber("..-- ")).isEmpty();
	}

	@Test
	void nameKeyAndSearchTextAreAccentFree() {
		assertThat(TextNormalizer.nameKey("María José", "Pérez")).isEqualTo("maria jose|perez");
		assertThat(TextNormalizer.searchText("María", "Pérez", "AB12")).isEqualTo("maria perez ab12");
	}

	@Test
	void ageAndMinorBoundaries() {
		LocalDate today = LocalDate.of(2026, 12, 11);
		assertThat(Patient.ageOf(LocalDate.of(2008, 12, 11), today)).isEqualTo(18);
		assertThat(Patient.isMinor(LocalDate.of(2008, 12, 11), today)).isFalse();
		assertThat(Patient.isMinor(LocalDate.of(2008, 12, 12), today)).isTrue();
		assertThat(Patient.ageOf(LocalDate.of(2008, 12, 12), today)).isEqualTo(17);
	}
}
