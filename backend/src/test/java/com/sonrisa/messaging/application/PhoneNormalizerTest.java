package com.sonrisa.messaging.application;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class PhoneNormalizerTest {

	@Test
	void localMobileNumbersGetTheDefaultCountryCode() {
		assertThat(PhoneNormalizer.toE164("300 000 0000", "57")).contains("+573000000000");
		assertThat(PhoneNormalizer.toE164("(300) 111-2222", "57")).contains("+573001112222");
	}

	@Test
	void internationalNumbersAreKept() {
		assertThat(PhoneNormalizer.toE164("+57 310 000 0000", "57")).contains("+573100000000");
		assertThat(PhoneNormalizer.toE164("+1 415 555 0100", "57")).contains("+14155550100");
	}

	@Test
	void invalidOrMissingNumbersAreRejected() {
		assertThat(PhoneNormalizer.toE164("1234567", "57")).isEmpty();
		assertThat(PhoneNormalizer.toE164("", "57")).isEmpty();
		assertThat(PhoneNormalizer.toE164(null, "57")).isEmpty();
	}

	@Test
	void maskingKeepsOnlyTheLastFourDigits() {
		assertThat(PhoneNormalizer.mask("+573006126122")).isEqualTo("+57 *** *** 6122");
	}
}
