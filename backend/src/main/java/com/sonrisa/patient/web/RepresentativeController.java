package com.sonrisa.patient.web;

import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.sonrisa.identity.domain.SonrisaUserDetails;
import com.sonrisa.patient.application.RepresentativeService;
import com.sonrisa.patient.domain.Representative;
import com.sonrisa.shared.web.PlainText;

/** Representatives and guardians of a patient (RF-008). */
@RestController
@RequestMapping("/api/patients/{patientId}/representatives")
class RepresentativeController {

	private final RepresentativeService service;

	RepresentativeController(RepresentativeService service) {
		this.service = service;
	}

	record RepresentativeRequest(
			@NotBlank(message = "El nombre del representante es obligatorio.") @PlainText
			@Size(max = 150, message = "El nombre admite hasta 150 caracteres.") String fullName,
			@NotBlank(message = "El tipo de documento es obligatorio.") @PlainText
			@Size(max = 10, message = "El tipo de documento admite hasta 10 caracteres.") String documentType,
			@NotBlank(message = "El número de documento es obligatorio.") @PlainText
			@Size(max = 30, message = "El número de documento admite hasta 30 caracteres.") String documentNumber,
			@NotBlank(message = "El parentesco es obligatorio.") @PlainText
			@Size(max = 60, message = "El parentesco admite hasta 60 caracteres.") String relationship,
			@PlainText @Pattern(regexp = Fields.PHONE, message = "El teléfono no es válido.") String phone,
			@PlainText @Email(message = "El correo electrónico no es válido.")
			@Size(max = 254, message = "El correo admite hasta 254 caracteres.") String email,
			@PlainText @Size(max = 250, message = "La dirección admite hasta 250 caracteres.") String address,
			LocalDate validFrom, LocalDate validUntil) {
	}

	record RepresentativeResponse(UUID id, UUID patientId, String fullName, String documentType,
			String documentNumber, String relationship, String phone, String email, String address,
			LocalDate validFrom, LocalDate validUntil, boolean active) {

		static RepresentativeResponse of(Representative r) {
			return new RepresentativeResponse(r.id(), r.patientId(), r.fullName(), r.documentType(),
					r.documentNumber(), r.relationship(), r.phone(), r.email(), r.address(), r.validFrom(),
					r.validUntil(), r.active());
		}
	}

	@GetMapping
	@PreAuthorize("hasAuthority('patient:read')")
	List<RepresentativeResponse> list(@PathVariable UUID patientId) {
		return service.list(patientId).stream().map(RepresentativeResponse::of).toList();
	}

	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	@PreAuthorize("hasAuthority('patient:write')")
	RepresentativeResponse create(@AuthenticationPrincipal SonrisaUserDetails actor, @PathVariable UUID patientId,
			@Valid @RequestBody RepresentativeRequest body) {
		return RepresentativeResponse.of(service.create(actor, patientId, toDomain(patientId, body)));
	}

	@PutMapping("/{rid}")
	@PreAuthorize("hasAuthority('patient:write')")
	RepresentativeResponse update(@AuthenticationPrincipal SonrisaUserDetails actor, @PathVariable UUID patientId,
			@PathVariable UUID rid, @Valid @RequestBody RepresentativeRequest body) {
		return RepresentativeResponse.of(service.update(actor, patientId, rid, toDomain(patientId, body)));
	}

	@PostMapping("/{rid}/deactivate")
	@PreAuthorize("hasAuthority('patient:write')")
	RepresentativeResponse deactivate(@AuthenticationPrincipal SonrisaUserDetails actor,
			@PathVariable UUID patientId, @PathVariable UUID rid) {
		return RepresentativeResponse.of(service.setActive(actor, patientId, rid, false));
	}

	@PostMapping("/{rid}/activate")
	@PreAuthorize("hasAuthority('patient:write')")
	RepresentativeResponse activate(@AuthenticationPrincipal SonrisaUserDetails actor, @PathVariable UUID patientId,
			@PathVariable UUID rid) {
		return RepresentativeResponse.of(service.setActive(actor, patientId, rid, true));
	}

	private static Representative toDomain(UUID patientId, RepresentativeRequest b) {
		return new Representative(null, patientId, b.fullName().strip().replaceAll("\\s+", " "),
				b.documentType().strip().toUpperCase(Locale.ROOT), b.documentNumber().strip(),
				b.relationship().strip(), Fields.blankToNull(b.phone()), Fields.blankToNull(b.email()),
				Fields.blankToNull(b.address()), b.validFrom(), b.validUntil(), true);
	}
}
