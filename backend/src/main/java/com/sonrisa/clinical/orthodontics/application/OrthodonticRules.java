package com.sonrisa.clinical.orthodontics.application;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import com.sonrisa.clinical.orthodontics.domain.OrthodonticField;
import com.sonrisa.shared.web.ApiException;

/**
 * Validation matrix of the orthodontic values (proposal DP-04 13.2, V1-V16). The rules reject; they never summarize, generate,
 * correct, trim or transform a text: what the dentist wrote is stored and printed byte for byte.
 */
@Component
public class OrthodonticRules {

	public static final String KIND_VALUE = "VALUE";
	public static final String KIND_NOT_APPLICABLE = "NOT_APPLICABLE";
	public static final String KIND_SCOPE = "SCOPE_GENERALIZED";

	static final int MAX_VALUE_CHARS = 500;
	static final int MAX_JUSTIFICATION_CHARS = 2000;
	static final String PRINTED_DOES_NOT_FIT = "La explicación breve no cabe en el formato; redáctala de nuevo más corta.";

	/** The content of one version, as entered. */
	public record ValueInput(String valueKind, String valueText, List<Integer> teeth, String scopeCode, String justification,
			String printedJustification) {
	}

	private final OrthodonticSettings settings;

	OrthodonticRules(OrthodonticSettings settings) {
		this.settings = settings;
	}

	/** FDI tooth code: permanent 11-48 or primary 51-85 (same rule as the database function {@code is_valid_fdi_tooth}). */
	static boolean validTooth(int code) {
		int quadrant = code / 10;
		int unit = code % 10;
		return (quadrant >= 1 && quadrant <= 4 && unit >= 1 && unit <= 8) || (quadrant >= 5 && quadrant <= 8 && unit >= 1 && unit <= 5);
	}

	/** Control, format, separator, private-use or unassigned characters cannot be printed. */
	static boolean printable(String text) {
		for (int i = 0; i < text.length(); ) {
			int cp = text.codePointAt(i);
			i += Character.charCount(cp);
			if (Character.isISOControl(cp)) {
				return false;
			}
			int type = Character.getType(cp);
			if (type == Character.FORMAT || type == Character.PRIVATE_USE || type == Character.UNASSIGNED
					|| type == Character.SURROGATE || type == Character.LINE_SEPARATOR || type == Character.PARAGRAPH_SEPARATOR) {
				return false;
			}
		}
		return true;
	}

	private static ApiException invalid(String message) {
		return new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, message);
	}

	private static boolean blank(String text) {
		return text == null || text.isBlank();
	}

	private static void checkText(String text, String what, int max) {
		if (!printable(text)) {
			throw invalid(what + " contiene caracteres no imprimibles o de control. Escríbalo de nuevo sin ellos.");
		}
		if (text.length() > max) {
			throw invalid(what + " admite hasta " + max + " caracteres.");
		}
	}

	/** Validates the content for the field; throws 422 with a clear Spanish message. Nothing is changed. */
	public void validate(OrthodonticField field, ValueInput in) {
		if (in.valueKind() == null) {
			throw invalid("Indique el tipo de valor.");
		}
		switch (in.valueKind()) {
			case KIND_NOT_APPLICABLE -> notApplicable(field, in);
			case KIND_SCOPE -> scope(field, in);
			case KIND_VALUE -> value(field, in);
			default -> throw invalid("El tipo de valor no es válido.");
		}
	}

	private void noJustifications(ValueInput in) {
		if (in.justification() != null || in.printedJustification() != null) {
			throw invalid("Las justificaciones solo existen cuando el valor es «No aplica».");
		}
	}

	private void notApplicable(OrthodonticField field, ValueInput in) {
		if (!field.allowsNotApplicable()) { // V4
			throw invalid("«No aplica» no está permitido para «" + field.label() + "».");
		}
		if (in.valueText() != null || in.scopeCode() != null || (in.teeth() != null && !in.teeth().isEmpty())) {
			throw invalid("«No aplica» no lleva un valor: quite el valor o elija otro tipo.");
		}
		if (blank(in.justification()) || blank(in.printedJustification())) { // V5, V16: both texts, independent
			throw invalid("«No aplica» exige dos textos escritos por el odontólogo: la justificación completa y la explicación breve que se imprime.");
		}
		checkText(in.justification(), "La justificación completa", MAX_JUSTIFICATION_CHARS);
		checkText(in.printedJustification(), "La explicación breve", Integer.MAX_VALUE);
		if (in.justification().strip().length() < settings.minJustificationChars()) {
			throw invalid("La justificación completa debe tener al menos " + settings.minJustificationChars() + " caracteres.");
		}
		if (in.printedJustification().strip().length() < settings.minPrintedChars()) {
			throw invalid("La explicación breve debe tener al menos " + settings.minPrintedChars() + " caracteres.");
		}
		if (in.printedJustification().length() > settings.printedMaxChars()) { // V13: rejected, never cut
			throw invalid(PRINTED_DOES_NOT_FIT);
		}
	}

	private void scope(OrthodonticField field, ValueInput in) {
		if (!field.allowsScope()) { // V6
			throw invalid("El alcance generalizado solo existe para los dientes comprometidos.");
		}
		if (settings.scopeOptions().isEmpty()) {
			throw invalid("El consultorio aún no definió los alcances generalizados; indique las piezas.");
		}
		if (blank(in.scopeCode()) || !settings.scopeOptions().contains(in.scopeCode())) {
			throw invalid("El alcance indicado no es uno de los definidos por el consultorio.");
		}
		if (in.valueText() != null || (in.teeth() != null && !in.teeth().isEmpty())) {
			throw invalid("Con alcance generalizado no se indican piezas ni texto.");
		}
		noJustifications(in);
	}

	private void value(OrthodonticField field, ValueInput in) {
		noJustifications(in);
		if (in.scopeCode() != null) {
			throw invalid("El alcance solo se usa cuando el tipo de valor es alcance generalizado.");
		}
		if (field.allowsScope()) {
			List<Integer> teeth = in.teeth();
			if (in.valueText() != null) {
				throw invalid("Los dientes comprometidos se indican como piezas FDI, no como texto.");
			}
			if (teeth == null || teeth.isEmpty()) { // V3
				throw invalid("Indique al menos una pieza comprometida.");
			}
			Set<Integer> seen = new HashSet<>();
			for (Integer tooth : teeth) {
				if (tooth == null || !validTooth(tooth)) { // V6: valid FDI; the patient's dentition is not stored
					throw invalid("La pieza " + tooth + " no es un código FDI válido.");
				}
				if (!seen.add(tooth)) {
					throw invalid("La pieza " + tooth + " está repetida.");
				}
			}
			return;
		}
		if (in.teeth() != null && !in.teeth().isEmpty()) {
			throw invalid("Las piezas solo se indican para los dientes comprometidos.");
		}
		if (blank(in.valueText())) { // V3: not empty, not only spaces
			throw invalid("Falta el valor de «" + field.label() + "».");
		}
		checkText(in.valueText(), "El valor de «" + field.label() + "»", MAX_VALUE_CHARS);
		if (field.isClass() && !settings.classOptions().isEmpty() && !settings.classOptions().contains(in.valueText())) {
			throw invalid("El valor de «" + field.label() + "» debe ser una de las clasificaciones definidas por el consultorio.");
		}
	}
}
