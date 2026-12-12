package com.sonrisa.patient.web;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.sonrisa.identity.domain.SonrisaUserDetails;
import com.sonrisa.patient.application.PrivacyService;
import com.sonrisa.patient.application.PrivacyService.ConsentCommand;
import com.sonrisa.patient.domain.CommunicationPreference;
import com.sonrisa.patient.domain.PrivacyConsent;
import com.sonrisa.shared.web.PlainText;

/** Data-protection consents (RF-009) and communication preferences (RF-010); both append-only. */
@RestController
@RequestMapping("/api/patients/{patientId}")
class PrivacyController {

	private static final String RECORD_CHANNEL = "^(IN_PERSON|PHONE|EMAIL|WHATSAPP|OTHER)$";

	private final PrivacyService service;

	PrivacyController(PrivacyService service) {
		this.service = service;
	}

	record ConsentRequest(
			@NotBlank(message = "La decisión es obligatoria.")
			@Pattern(regexp = "^(ACCEPTED|REJECTED|REVOKED)$",
					message = "La decisión debe ser ACCEPTED, REJECTED o REVOKED.") String decision,
			@NotBlank(message = "La versión de la política es obligatoria.") @PlainText
			@Size(max = 50, message = "La versión de la política admite hasta 50 caracteres.") String policyVersion,
			@NotBlank(message = "El canal es obligatorio.")
			@Pattern(regexp = RECORD_CHANNEL, message = "El canal no es válido.") String channel,
			@NotBlank(message = "Indique quién otorga el consentimiento.")
			@Pattern(regexp = "^(PATIENT|REPRESENTATIVE)$",
					message = "Quien otorga debe ser PATIENT o REPRESENTATIVE.") String givenBy,
			UUID representativeId, Instant grantedAt,
			@PlainText @Size(max = 300, message = "La evidencia admite hasta 300 caracteres.") String evidenceNote) {
	}

	record PreferenceRequest(
			@NotBlank(message = "El canal es obligatorio.")
			@Pattern(regexp = "^(WHATSAPP|PHONE|EMAIL)$", message = "El canal debe ser WHATSAPP, PHONE o EMAIL.")
			String channel,
			@NotNull(message = "El estado es obligatorio.")
			@Pattern(regexp = "^(OPT_IN|OPT_OUT)$", message = "El estado debe ser OPT_IN u OPT_OUT.") String status,
			@NotBlank(message = "El origen es obligatorio.")
			@Pattern(regexp = RECORD_CHANNEL, message = "El origen no es válido.") String source,
			@PlainText @Size(max = 300, message = "La nota admite hasta 300 caracteres.") String note) {
	}

	record ConsentResponse(UUID id, String decision, String policyVersion, String channel, String givenBy,
			UUID representativeId, Instant grantedAt, String evidenceNote, Instant recordedAt,
			String recordedByName) {

		static ConsentResponse of(PrivacyConsent c) {
			return c == null ? null : new ConsentResponse(c.id(), c.decision(), c.policyVersion(), c.channel(),
					c.givenBy(), c.representativeId(), c.grantedAt(), c.evidenceNote(), c.recordedAt(),
					c.recordedByName());
		}
	}

	record ConsentHistoryResponse(ConsentResponse current, List<ConsentResponse> history) {
	}

	record PreferenceResponse(UUID id, String channel, String status, String source, String note,
			Instant recordedAt, String recordedByName) {

		static PreferenceResponse of(CommunicationPreference p) {
			return p == null ? null : new PreferenceResponse(p.id(), p.channel(), p.status(), p.source(), p.note(),
					p.recordedAt(), p.recordedByName());
		}
	}

	record PreferenceHistoryResponse(Map<String, PreferenceResponse> current, List<PreferenceResponse> history) {
	}

	@GetMapping("/privacy-consents")
	@PreAuthorize("hasAuthority('privacy:read')")
	ConsentHistoryResponse consents(@PathVariable UUID patientId) {
		var result = service.consents(patientId);
		return new ConsentHistoryResponse(ConsentResponse.of(result.current().orElse(null)),
				result.history().stream().map(ConsentResponse::of).toList());
	}

	@PostMapping("/privacy-consents")
	@ResponseStatus(HttpStatus.CREATED)
	@PreAuthorize("hasAuthority('privacy:write')")
	ConsentResponse recordConsent(@AuthenticationPrincipal SonrisaUserDetails actor, @PathVariable UUID patientId,
			@Valid @RequestBody ConsentRequest body) {
		return ConsentResponse.of(service.recordConsent(actor, patientId,
				new ConsentCommand(body.decision(), body.policyVersion().strip(), body.channel(), body.givenBy(),
						body.representativeId(), body.grantedAt(), Fields.blankToNull(body.evidenceNote()))));
	}

	@GetMapping("/communication-preferences")
	@PreAuthorize("hasAuthority('privacy:read')")
	PreferenceHistoryResponse preferences(@PathVariable UUID patientId) {
		var result = service.preferences(patientId);
		Map<String, PreferenceResponse> current = new LinkedHashMap<>();
		result.current().forEach((channel, pref) -> current.put(channel, PreferenceResponse.of(pref.orElse(null))));
		return new PreferenceHistoryResponse(current, result.history().stream().map(PreferenceResponse::of).toList());
	}

	@PostMapping("/communication-preferences")
	@ResponseStatus(HttpStatus.CREATED)
	@PreAuthorize("hasAuthority('privacy:write')")
	PreferenceResponse recordPreference(@AuthenticationPrincipal SonrisaUserDetails actor,
			@PathVariable UUID patientId, @Valid @RequestBody PreferenceRequest body) {
		return PreferenceResponse.of(service.recordPreference(actor, patientId, body.channel(), body.status(),
				body.source(), Fields.blankToNull(body.note())));
	}
}
