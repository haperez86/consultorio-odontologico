package com.sonrisa.documents.templates;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;

import com.sonrisa.documents.core.DocumentContent;
import com.sonrisa.documents.core.DocumentContent.SignerRole;
import com.sonrisa.documents.overlay.FieldMapConfig;

/**
 * Decides whether a format has a signature area for each participant. A signature is never drawn in another
 * participant's area, so a signer without an area of their own must be reported, not hidden:
 * <ul>
 * <li>the patient's area also serves the legal representative of a minor (the child never signs);</li>
 * <li>the professional's area serves the dentist and the orthodontist alike;</li>
 * <li>the witness only has the witness area.</li>
 * </ul>
 * Formats with a field map (the clinic's own DOCX files) take their areas from the map; any other format takes them from
 * the signature places printed in its content.
 */
public final class SignatureAreaPolicy {

	private SignatureAreaPolicy() {
	}

	/** The signature places printed in the content of a format, as they are (no equivalences applied). */
	public static Set<SignerRole> printedPlaces(DocumentContent content) {
		Set<SignerRole> out = java.util.EnumSet.noneOf(SignerRole.class);
		TemplateService.suggestedSigners(content).forEach(s -> out.add(SignerRole.valueOf(s.role())));
		return out;
	}

	/** Roles that have a signature area in this format. */
	public static Set<String> rolesWithArea(DocumentContent content, Optional<FieldMapConfig> map) {
		Set<String> out = new TreeSet<>();
		if (map.isPresent()) {
			for (FieldMapConfig.SignatureSpec s : map.get().signatures()) {
				switch (s.participant()) {
					case PATIENT, LEGAL_REPRESENTATIVE -> {
						out.add(SignerRole.PATIENT.name());
						out.add(SignerRole.LEGAL_REPRESENTATIVE.name());
					}
					case PROFESSIONAL -> {
						out.add(SignerRole.DENTIST.name());
						out.add(SignerRole.ORTHODONTIST.name());
					}
					case WITNESS -> out.add(SignerRole.WITNESS.name());
				}
			}
			return out;
		}
		Set<String> places = new TreeSet<>();
		TemplateService.suggestedSigners(content).forEach(s -> places.add(s.role()));
		for (String place : places) {
			out.add(place);
			if (SignerRole.PATIENT.name().equals(place) && !places.contains(SignerRole.LEGAL_REPRESENTATIVE.name())) {
				out.add(SignerRole.LEGAL_REPRESENTATIVE.name());
			}
			if (SignerRole.DENTIST.name().equals(place)) {
				out.add(SignerRole.ORTHODONTIST.name());
			}
			if (SignerRole.ORTHODONTIST.name().equals(place)) {
				out.add(SignerRole.DENTIST.name());
			}
		}
		return out;
	}

	/** The place role a signer's signature is drawn in, for a format whose printed places are {@code places}. */
	public static Optional<SignerRole> placeFor(SignerRole signer, Set<SignerRole> places) {
		List<SignerRole> candidates = switch (signer) {
			case LEGAL_REPRESENTATIVE -> List.of(SignerRole.LEGAL_REPRESENTATIVE, SignerRole.PATIENT);
			case DENTIST -> List.of(SignerRole.DENTIST, SignerRole.ORTHODONTIST);
			case ORTHODONTIST -> List.of(SignerRole.ORTHODONTIST, SignerRole.DENTIST);
			default -> List.of(signer);
		};
		return candidates.stream().filter(places::contains).findFirst();
	}

	/** Roles among {@code roles} that have no signature area, in the order given and without repeats. */
	public static List<String> withoutArea(List<String> roles, Set<String> rolesWithArea) {
		List<String> out = new ArrayList<>();
		for (String r : roles) {
			if (!rolesWithArea.contains(r) && !out.contains(r)) {
				out.add(r);
			}
		}
		return out;
	}

	public static String label(String role) {
		return switch (role) {
			case "PATIENT" -> "paciente";
			case "LEGAL_REPRESENTATIVE" -> "representante legal";
			case "DENTIST" -> "odontólogo tratante";
			case "ORTHODONTIST" -> "ortodoncista tratante";
			case "WITNESS" -> "testigo";
			default -> role;
		};
	}

	/** Message for the administrator: which participant needs an area and what to ask the clinic. */
	public static String message(List<String> missing) {
		return "El formato no tiene un área de firma para: " + String.join(", ", missing.stream().map(SignatureAreaPolicy::label).toList())
				+ ". Pida al consultorio agregar ese espacio al formato antes de usarlo; la firma no se coloca en el espacio de otro participante.";
	}
}
