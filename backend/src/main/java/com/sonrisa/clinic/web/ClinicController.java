package com.sonrisa.clinic.web;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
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
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.sonrisa.clinic.application.ClinicService;
import com.sonrisa.clinic.domain.Clinic;
import com.sonrisa.clinic.domain.OpeningRange;
import com.sonrisa.clinic.domain.Professional;
import com.sonrisa.identity.domain.SonrisaUserDetails;
import com.sonrisa.shared.web.PlainText;

/** Clinic configuration and professionals (RF-004). Empty optional values are stored as absent. */
@RestController
@RequestMapping("/api/clinic")
class ClinicController {

	private static final String COLOR = "^(#[0-9A-Fa-f]{6})?$";
	private static final String PHONE = "^(\\+?[0-9][0-9 ()-]{5,28}[0-9])?$";

	private final ClinicService service;

	ClinicController(ClinicService service) {
		this.service = service;
	}

	record ClinicRequest(
			@NotBlank(message = "El nombre del consultorio es obligatorio.") @PlainText
			@Size(max = 150, message = "El nombre del consultorio admite hasta 150 caracteres.") String displayName,
			@PlainText @Size(max = 200, message = "La razón social admite hasta 200 caracteres.") String legalName,
			@PlainText @Size(max = 200, message = "El lema admite hasta 200 caracteres.") String tagline,
			@PlainText @Pattern(regexp = PHONE, message = "El teléfono no es válido.") String phone,
			@PlainText @Email(message = "El correo electrónico no es válido.")
			@Size(max = 254, message = "El correo admite hasta 254 caracteres.") String email,
			@PlainText(allowLineBreaks = true) @Size(max = 250, message = "La dirección admite hasta 250 caracteres.") String address,
			@PlainText @Size(max = 100, message = "La ciudad admite hasta 100 caracteres.") String city,
			@Pattern(regexp = COLOR, message = "El color principal debe tener el formato #RRGGBB.") String primaryColor,
			@Pattern(regexp = COLOR, message = "El color de acento debe tener el formato #RRGGBB.") String accentColor,
			@PlainText @Size(max = 60, message = "La zona horaria admite hasta 60 caracteres.") String timezone) {
	}

	record ProfessionalRequest(
			@NotBlank(message = "El nombre del profesional es obligatorio.") @PlainText
			@Size(max = 150, message = "El nombre admite hasta 150 caracteres.") String fullName,
			@PlainText @Size(max = 100, message = "El título admite hasta 100 caracteres.") String title,
			@PlainText @Size(max = 100, message = "La especialidad admite hasta 100 caracteres.") String specialty,
			@PlainText @Size(max = 50, message = "El número de registro admite hasta 50 caracteres.") String licenseNumber,
			@Min(value = 0, message = "El orden no puede ser negativo.")
			@Max(value = 10000, message = "El orden no puede superar 10000.") Integer displayOrder) {
	}

	record ClinicResponse(String displayName, String legalName, String tagline, String phone, String email,
			String address, String city, String primaryColor, String accentColor, String timezone,
			Instant updatedAt) {

		static ClinicResponse of(Clinic c) {
			return new ClinicResponse(c.displayName(), c.legalName(), c.tagline(), c.phone(), c.email(),
					c.address(), c.city(), c.primaryColor(), c.accentColor(), c.timezone(), c.updatedAt());
		}
	}

	record ProfessionalResponse(UUID id, String fullName, String title, String specialty, String licenseNumber,
			int displayOrder, boolean active) {

		static ProfessionalResponse of(Professional p) {
			return new ProfessionalResponse(p.id(), p.fullName(), p.title(), p.specialty(), p.licenseNumber(),
					p.displayOrder(), p.active());
		}
	}

	@GetMapping
	@PreAuthorize("hasAuthority('clinic:read')")
	ClinicResponse get() {
		return ClinicResponse.of(service.get());
	}

	@PutMapping
	@PreAuthorize("hasAuthority('clinic:update')")
	ClinicResponse update(@AuthenticationPrincipal SonrisaUserDetails actor, @Valid @RequestBody ClinicRequest body) {
		Clinic requested = new Clinic(body.displayName().strip(), blankToNull(body.legalName()),
				blankToNull(body.tagline()), blankToNull(body.phone()), blankToNull(body.email()),
				blankToNull(body.address()), blankToNull(body.city()), color(body.primaryColor()),
				color(body.accentColor()), blankToNull(body.timezone()), null);
		return ClinicResponse.of(service.update(actor, requested));
	}

	private static final String TIME = "^([01][0-9]|2[0-3]):[0-5][0-9]$";

	record OpeningRangeRequest(
			@Min(value = 1, message = "El día no es válido.") @Max(value = 7, message = "El día no es válido.") int weekday,
			@NotNull(message = "La hora de apertura es obligatoria.") @Pattern(regexp = TIME, message = "La hora de apertura no es válida.") String opensAt,
			@NotNull(message = "La hora de cierre es obligatoria.") @Pattern(regexp = TIME, message = "La hora de cierre no es válida.") String closesAt) {
	}

	record OpeningHoursRequest(
			@NotNull(message = "El horario es obligatorio.") @Size(max = 28, message = "El horario tiene demasiadas franjas.")
			List<@Valid @NotNull OpeningRangeRequest> ranges) {
	}

	record OpeningHoursResponse(List<OpeningRange> ranges) {
	}

	@GetMapping("/hours")
	@PreAuthorize("hasAuthority('clinic:read')")
	OpeningHoursResponse hours() {
		return new OpeningHoursResponse(service.openingHours());
	}

	@PutMapping("/hours")
	@PreAuthorize("hasAuthority('clinic:update')")
	OpeningHoursResponse updateHours(@AuthenticationPrincipal SonrisaUserDetails actor,
			@Valid @RequestBody OpeningHoursRequest body) {
		return new OpeningHoursResponse(service.replaceOpeningHours(actor, body.ranges().stream()
				.map(r -> new OpeningRange(r.weekday(), r.opensAt(), r.closesAt())).toList()));
	}

	@GetMapping("/professionals")
	@PreAuthorize("hasAuthority('clinic:read')")
	List<ProfessionalResponse> professionals() {
		return service.professionals().stream().map(ProfessionalResponse::of).toList();
	}

	@PostMapping("/professionals")
	@ResponseStatus(HttpStatus.CREATED)
	@PreAuthorize("hasAuthority('clinic:update')")
	ProfessionalResponse createProfessional(@AuthenticationPrincipal SonrisaUserDetails actor,
			@Valid @RequestBody ProfessionalRequest body) {
		return ProfessionalResponse.of(service.createProfessional(actor, toDomain(null, body)));
	}

	@PutMapping("/professionals/{id}")
	@PreAuthorize("hasAuthority('clinic:update')")
	ProfessionalResponse updateProfessional(@AuthenticationPrincipal SonrisaUserDetails actor, @PathVariable UUID id,
			@Valid @RequestBody ProfessionalRequest body) {
		return ProfessionalResponse.of(service.updateProfessional(actor, id, toDomain(id, body)));
	}

	@PostMapping("/professionals/{id}/deactivate")
	@PreAuthorize("hasAuthority('clinic:update')")
	ProfessionalResponse deactivate(@AuthenticationPrincipal SonrisaUserDetails actor, @PathVariable UUID id) {
		return ProfessionalResponse.of(service.setProfessionalActive(actor, id, false));
	}

	@PostMapping("/professionals/{id}/activate")
	@PreAuthorize("hasAuthority('clinic:update')")
	ProfessionalResponse activate(@AuthenticationPrincipal SonrisaUserDetails actor, @PathVariable UUID id) {
		return ProfessionalResponse.of(service.setProfessionalActive(actor, id, true));
	}

	private static Professional toDomain(UUID id, ProfessionalRequest body) {
		return new Professional(id, body.fullName().strip(), blankToNull(body.title()),
				blankToNull(body.specialty()), blankToNull(body.licenseNumber()),
				body.displayOrder() == null ? 0 : body.displayOrder(), true);
	}

	private static String blankToNull(String value) {
		return value == null || value.isBlank() ? null : value.strip();
	}

	private static String color(String value) {
		String text = blankToNull(value);
		return text == null ? null : text.toUpperCase(java.util.Locale.ROOT);
	}
}
