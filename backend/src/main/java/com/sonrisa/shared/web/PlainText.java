package com.sonrisa.shared.web;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import jakarta.validation.Constraint;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import jakarta.validation.Payload;

/**
 * Rejects control characters (NUL included, which PostgreSQL cannot store) in free text. Line breaks are only
 * accepted when {@link #allowLineBreaks()} is set. Null values are valid; combine with {@code @NotBlank}.
 */
@Documented
@Target({ ElementType.FIELD, ElementType.PARAMETER, ElementType.RECORD_COMPONENT })
@Retention(RetentionPolicy.RUNTIME)
@Constraint(validatedBy = PlainText.Validator.class)
public @interface PlainText {

	String message() default "El texto contiene caracteres no permitidos.";

	boolean allowLineBreaks() default false;

	Class<?>[] groups() default {};

	Class<? extends Payload>[] payload() default {};

	final class Validator implements ConstraintValidator<PlainText, CharSequence> {

		private boolean allowLineBreaks;

		@Override
		public void initialize(PlainText annotation) {
			this.allowLineBreaks = annotation.allowLineBreaks();
		}

		@Override
		public boolean isValid(CharSequence value, ConstraintValidatorContext context) {
			if (value == null) {
				return true;
			}
			for (int i = 0; i < value.length(); i++) {
				char c = value.charAt(i);
				if (Character.isISOControl(c) && !(allowLineBreaks && (c == '\n' || c == '\r'))) {
					return false;
				}
			}
			return true;
		}
	}
}
