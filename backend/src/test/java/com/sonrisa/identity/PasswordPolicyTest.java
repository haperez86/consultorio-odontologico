package com.sonrisa.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

import com.sonrisa.identity.application.PasswordPolicy;
import com.sonrisa.identity.application.TemporaryPasswordGenerator;
import com.sonrisa.shared.web.ApiException;

class PasswordPolicyTest {

	private final PasswordPolicy policy = new PasswordPolicy(12);

	@Test
	void acceptsLongPasswordWithLetterAndDigit() {
		assertThat(policy.violations("Correct-Horse-9-Battery", "a@example.test")).isEmpty();
	}

	@Test
	void rejectsShortPasswords() {
		assertThat(policy.violations("Abc123", "a@example.test")).hasSize(1);
	}

	@Test
	void rejectsPasswordsWithoutDigitOrLetter() {
		assertThat(policy.violations("OnlyLettersHereAbc", "a@example.test")).anyMatch(v -> v.contains("número"));
		assertThat(policy.violations("123456789012345", "a@example.test")).anyMatch(v -> v.contains("letra"));
	}

	@Test
	void rejectsPasswordsLongerThanBcryptLimit() {
		assertThat(policy.violations("a1".repeat(40), "a@example.test")).anyMatch(v -> v.contains("72"));
	}

	@Test
	void rejectsPasswordEqualToUsername() {
		assertThat(policy.violations("someone-long@example.test1", "someone-long@example.test1"))
				.anyMatch(v -> v.contains("usuario"));
	}

	@Test
	void requireValidThrowsSpanishBadRequest() {
		assertThatThrownBy(() -> policy.requireValid("short1", "a@example.test"))
				.isInstanceOf(ApiException.class)
				.hasMessageContaining("La contraseña no cumple la política");
	}

	@Test
	void generatedTemporaryPasswordsSatisfyThePolicyAndDiffer() {
		TemporaryPasswordGenerator generator = new TemporaryPasswordGenerator(12);
		String first = generator.generate();
		String second = generator.generate();
		assertThat(policy.violations(first, "a@example.test")).isEmpty();
		assertThat(first).hasSizeGreaterThanOrEqualTo(16).isNotEqualTo(second);
	}
}
