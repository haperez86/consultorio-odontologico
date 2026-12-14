package com.sonrisa.clinic.web;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.sonrisa.clinic.application.ProfessionalLinkService;
import com.sonrisa.clinic.persistence.ProfessionalLinkRepository.LinkRow;
import com.sonrisa.identity.domain.SonrisaUserDetails;
import com.sonrisa.shared.web.PlainText;

/** Links between accounts and professional profiles. Exclusive to the {@code professional:link} permission (ADMIN). */
@RestController
@RequestMapping("/api/clinic/professional-links")
@PreAuthorize("hasAuthority('professional:link')")
class ProfessionalLinkController {

	private final ProfessionalLinkService service;

	ProfessionalLinkController(ProfessionalLinkService service) {
		this.service = service;
	}

	record LinkRequest(
			@NotNull(message = "Indique el usuario.") UUID userId,
			@NotNull(message = "Indique el perfil profesional.") UUID professionalId,
			@PlainText @Size(max = 300, message = "La nota admite hasta 300 caracteres.") String note) {
	}

	record UnlinkRequest(
			@NotNull(message = "Indique el motivo de la desvinculación.") @PlainText
			@Size(min = 3, max = 300, message = "El motivo debe tener entre 3 y 300 caracteres.") String reason) {
	}

	record LinkResponse(UUID id, UUID userId, String userEmail, String userDisplayName, UUID professionalId,
			String professionalName, String licenseNumber, Instant linkedAt, UUID linkedBy, String note, Instant unlinkedAt,
			UUID unlinkedBy, String unlinkReason, boolean current) {

		static LinkResponse of(LinkRow r) {
			return new LinkResponse(r.id(), r.userId(), r.userEmail(), r.userDisplayName(), r.professionalId(),
					r.professionalName(), r.licenseNumber(), r.linkedAt().toInstant(), r.linkedBy(), r.linkNote(),
					r.unlinkedAt() == null ? null : r.unlinkedAt().toInstant(), r.unlinkedBy(), r.unlinkReason(),
					r.unlinkedAt() == null);
		}
	}

	@GetMapping
	List<LinkResponse> list(@AuthenticationPrincipal SonrisaUserDetails actor,
			@RequestParam(name = "current", defaultValue = "true") boolean currentOnly) {
		return service.list(actor, currentOnly).stream().map(LinkResponse::of).toList();
	}

	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	LinkResponse link(@AuthenticationPrincipal SonrisaUserDetails actor, @Valid @RequestBody LinkRequest body) {
		return LinkResponse.of(service.link(actor, body.userId(), body.professionalId(), body.note()));
	}

	@PostMapping("/{id}/unlink")
	LinkResponse unlink(@AuthenticationPrincipal SonrisaUserDetails actor, @PathVariable UUID id,
			@Valid @RequestBody UnlinkRequest body) {
		return LinkResponse.of(service.unlink(actor, id, body.reason()));
	}
}
