package com.sonrisa.documents.issuance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

import com.sonrisa.documents.overlay.FieldMapConfig;
import com.sonrisa.documents.overlay.FieldMapConfig.OptionSpec;
import com.sonrisa.documents.overlay.FieldMapConfig.SelectionSpec;
import com.sonrisa.shared.web.ApiException;

/** Validation of the dentist's clinical selections: nothing is invented, excluded or left half-answered. */
class SelectionRulesTest {

	private static final SelectionSpec ARCH = new SelectionSpec("arcada", "Arcada", "DIENTE", true, false, "ARCH_OF_TOOTH", null,
			List.of(new OptionSpec("SUPERIOR", "Superior", 1, false, false), new OptionSpec("INFERIOR", "Inferior", 1, false, false)));
	private static final SelectionSpec EXTRACTIONS = new SelectionSpec("extracciones", "Extracciones", "EXT", true, true, null, null,
			List.of(new OptionSpec("A", "Terapéuticas", 1, false, false), new OptionSpec("B", "Terceros molares", 1, false, false),
					new OptionSpec("NONE", "No necesarias", 1, true, false)));
	private static final SelectionSpec TREATMENT = new SelectionSpec("tratamiento", "Tratamiento", "TRAT", true, true, null, "selection.tratamiento.other",
			List.of(new OptionSpec("CORRECTIVA", "Correctiva", 1, false, false), new OptionSpec("OTRO", "Otro:", 1, false, true)));
	private static final FieldMapConfig CONFIG = new FieldMapConfig(List.of(), List.of(), List.of(), List.of(), List.of(ARCH, EXTRACTIONS, TREATMENT));

	private static ApiException rejected(SelectionSpec g, List<String> codes, String other) {
		try {
			SelectionRules.validate(g, codes, other);
		}
		catch (ApiException ex) {
			return ex;
		}
		throw new AssertionError("expected a rejection");
	}

	@Test
	void unknownCodesAndSeveralOptionsInASingleChoiceAreRejected() {
		assertThat(rejected(ARCH, List.of("LATERAL"), null).getMessage()).contains("no existe");
		assertThat(rejected(ARCH, List.of("SUPERIOR", "INFERIOR"), null).getMessage()).contains("una sola opción");
		assertThatCode(() -> SelectionRules.validate(ARCH, List.of("SUPERIOR"), null)).doesNotThrowAnyException();
	}

	@Test
	void anExclusiveOptionCannotCoexistWithOthers() {
		assertThat(rejected(EXTRACTIONS, List.of("A", "NONE"), null).getMessage()).contains("no puede combinarse");
		assertThatCode(() -> SelectionRules.validate(EXTRACTIONS, List.of("A", "B"), null)).doesNotThrowAnyException();
		assertThatCode(() -> SelectionRules.validate(EXTRACTIONS, List.of("NONE"), null)).doesNotThrowAnyException();
	}

	@Test
	void otherNeedsItsDescriptionAndTheDescriptionNeedsOther() {
		assertThat(rejected(TREATMENT, List.of("OTRO"), null).getMessage()).contains("Describa");
		assertThat(rejected(TREATMENT, List.of("OTRO"), "   ").getMessage()).contains("Describa");
		assertThat(rejected(TREATMENT, List.of("CORRECTIVA"), "texto suelto").getMessage()).contains("solo se admite");
		assertThat(rejected(TREATMENT, List.of("OTRO"), "x".repeat(81)).getMessage()).contains("hasta 80");
		assertThat(rejected(TREATMENT, List.of("OTRO"), "a\nb").getMessage()).contains("sin saltos");
		assertThatCode(() -> SelectionRules.validate(TREATMENT, List.of("CORRECTIVA", "OTRO"), "Ortodoncia lingual")).doesNotThrowAnyException();
	}

	@Test
	void requiredGroupsAreMissingUntilConfirmedAndNothingIsDerivedFromAnythingElse() {
		assertThat(SelectionRules.missing(CONFIG, Map.of())).containsExactly("Arcada", "Extracciones", "Tratamiento");
		// a value that is not a valid code of the group counts as not confirmed
		assertThat(SelectionRules.missing(CONFIG, Map.of("selection.arcada", "LATERAL"))).contains("Arcada");
		Map<String, String> answered = Map.of("selection.arcada", "SUPERIOR", "selection.extracciones", "NONE", "selection.tratamiento", "OTRO");
		assertThat(SelectionRules.missing(CONFIG, answered)).containsExactly("Tratamiento (descripción de «Otro»)");
		assertThat(SelectionRules.missing(CONFIG, Map.of("selection.arcada", "SUPERIOR", "selection.extracciones", "A, B",
				"selection.tratamiento", "OTRO", "selection.tratamiento.other", "Lingual"))).isEmpty();
	}

	@Test
	void confirmedCodesAreReadBackAsStoredAndUnknownOnesIgnored() {
		Map<String, Set<String>> confirmed = SelectionRules.confirmed(CONFIG, Map.of("selection.extracciones", "A, B, ZZZ"));
		assertThat(confirmed.get("extracciones")).containsExactly("A", "B");
		assertThat(confirmed.get("arcada")).isEmpty();
		assertThatThrownBy(() -> new FieldMapConfig(List.of(), List.of(), List.of(), List.of(), List.of(
				new SelectionSpec("x", "X", null, false, false, null, null, List.of(new OptionSpec("OTRO", "Otro", 1, false, true)))))).hasMessageContaining("otherKey");
	}
}
