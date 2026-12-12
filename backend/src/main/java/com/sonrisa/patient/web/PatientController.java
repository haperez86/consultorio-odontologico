package com.sonrisa.patient.web;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.sonrisa.identity.domain.SonrisaUserDetails;
import com.sonrisa.patient.application.PatientService;
import com.sonrisa.patient.application.PatientService.DuplicateMatch;
import com.sonrisa.patient.application.PatientService.StatusFilter;
import com.sonrisa.patient.domain.Patient;
import com.sonrisa.patient.domain.PatientData;
import com.sonrisa.shared.web.ApiException;
import com.sonrisa.shared.web.PageResponse;
import com.sonrisa.shared.web.PlainText;

/** Patient administration (RF-006, RF-007). */
@RestController
@RequestMapping("/api/patients")
class PatientController {

	private static final int MAX_PAGE_SIZE = 50;

	private final PatientService service;

	PatientController(PatientService service) {
		this.service = service;
	}

	record PatientRequest(
			@NotBlank(message = "El tipo de documento es obligatorio.") @PlainText
			@Size(max = 10, message = "El tipo de documento admite hasta 10 caracteres.") String documentType,
			@NotBlank(message = "El número de documento es obligatorio.") @PlainText
			@Size(max = 30, message = "El número de documento admite hasta 30 caracteres.")
			@Pattern(regexp = Fields.DOCUMENT_NUMBER,
					message = "El número de documento solo admite letras, números, espacios, puntos y guiones.")
			String documentNumber,
			@NotBlank(message = "Los nombres son obligatorios.") @PlainText
			@Size(max = 100, message = "Los nombres admiten hasta 100 caracteres.") String firstName,
			@NotBlank(message = "Los apellidos son obligatorios.") @PlainText
			@Size(max = 100, message = "Los apellidos admiten hasta 100 caracteres.") String lastName,
			@NotNull(message = "La fecha de nacimiento es obligatoria.") LocalDate birthDate,
			@Pattern(regexp = "^(FEMENINO|MASCULINO|OTRO)?$", message = "El sexo no es válido.") String sex,
			@PlainText @Pattern(regexp = Fields.PHONE, message = "El teléfono no es válido.") String phone,
			@PlainText @Pattern(regexp = Fields.PHONE, message = "El teléfono secundario no es válido.")
			String secondaryPhone,
			@PlainText @Email(message = "El correo electrónico no es válido.")
			@Size(max = 254, message = "El correo admite hasta 254 caracteres.") String email,
			@PlainText @Size(max = 250, message = "La dirección admite hasta 250 caracteres.") String address,
			@PlainText @Size(max = 100, message = "La ciudad admite hasta 100 caracteres.") String city,
			@PlainText @Size(max = 500, message = "La justificación admite hasta 500 caracteres.")
			String duplicateJustification) {
	}

	record DeactivateRequest(
			@NotBlank(message = "El motivo es obligatorio.") @PlainText
			@Size(min = 5, max = 300, message = "El motivo debe tener entre 5 y 300 caracteres.") String reason) {
	}

	record DocumentTypeResponse(String code, String name) {
	}

	record PatientSummary(UUID id, String firstName, String lastName, String documentType, String documentNumber,
			String phone, LocalDate birthDate, int age, boolean minor, boolean needsRepresentative, String status) {

		static PatientSummary of(Patient p, LocalDate today) {
			return new PatientSummary(p.id(), p.firstName(), p.lastName(), p.documentType(), p.documentNumber(),
					p.phone(), p.birthDate(), p.age(today), p.minor(today), p.needsRepresentative(today),
					p.status());
		}
	}

	record PatientResponse(UUID id, String documentType, String documentNumber, String firstName, String lastName,
			LocalDate birthDate, int age, boolean minor, boolean needsRepresentative, String sex, String phone,
			String secondaryPhone, String email, String address, String city, String status, Instant deactivatedAt,
			String deactivationReason, String duplicateJustification, Instant createdAt, Instant updatedAt) {

		static PatientResponse of(Patient p, LocalDate today) {
			return new PatientResponse(p.id(), p.documentType(), p.documentNumber(), p.firstName(), p.lastName(),
					p.birthDate(), p.age(today), p.minor(today), p.needsRepresentative(today), p.sex(), p.phone(),
					p.secondaryPhone(), p.email(), p.address(), p.city(), p.status(), p.deactivatedAt(),
					p.deactivationReason(), p.duplicateJustification(), p.createdAt(), p.updatedAt());
		}
	}

	record DuplicateMatchResponse(PatientSummary patient, String reason) {
	}

	record DuplicatesResponse(List<DuplicateMatchResponse> matches) {
	}

	@GetMapping("/document-types")
	@PreAuthorize("hasAuthority('patient:read')")
	List<DocumentTypeResponse> documentTypes() {
		return service.documentTypes().stream().map(t -> new DocumentTypeResponse(t.code(), t.name())).toList();
	}

	@GetMapping
	@PreAuthorize("hasAuthority('patient:read')")
	PageResponse<PatientSummary> list(@RequestParam(required = false) String q,
			@RequestParam(defaultValue = "ACTIVE") String status, @RequestParam(defaultValue = "0") int page,
			@RequestParam(defaultValue = "20") int size) {
		if (page < 0 || size < 1 || size > MAX_PAGE_SIZE) {
			throw new ApiException(HttpStatus.BAD_REQUEST,
					"La página debe ser 0 o mayor y el tamaño debe estar entre 1 y " + MAX_PAGE_SIZE + ".");
		}
		StatusFilter filter;
		try {
			filter = StatusFilter.valueOf(status);
		}
		catch (IllegalArgumentException ex) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "El estado debe ser ACTIVE, INACTIVE o ALL.");
		}
		LocalDate today = service.today();
		var result = service.search(q, filter, page, size);
		return PageResponse.of(result.items().stream().map(p -> PatientSummary.of(p, today)).toList(), page, size,
				result.total());
	}

	@GetMapping("/duplicates")
	@PreAuthorize("hasAuthority('patient:read')")
	DuplicatesResponse duplicates(@RequestParam(required = false) String documentType,
			@RequestParam(required = false) String documentNumber, @RequestParam(required = false) String firstName,
			@RequestParam(required = false) String lastName,
			@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate birthDate) {
		LocalDate today = service.today();
		List<DuplicateMatch> matches = service.duplicates(documentType, documentNumber, firstName, lastName,
				birthDate);
		return new DuplicatesResponse(matches.stream()
				.map(m -> new DuplicateMatchResponse(PatientSummary.of(m.patient(), today), m.reason().name()))
				.toList());
	}

	@GetMapping("/{id}")
	@PreAuthorize("hasAuthority('patient:read')")
	PatientResponse get(@AuthenticationPrincipal SonrisaUserDetails actor, @PathVariable UUID id) {
		return PatientResponse.of(service.view(actor, id), service.today());
	}

	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	@PreAuthorize("hasAuthority('patient:write')")
	PatientResponse create(@AuthenticationPrincipal SonrisaUserDetails actor,
			@Valid @RequestBody PatientRequest body) {
		return PatientResponse.of(service.create(actor, toData(body)), service.today());
	}

	@PutMapping("/{id}")
	@PreAuthorize("hasAuthority('patient:write')")
	PatientResponse update(@AuthenticationPrincipal SonrisaUserDetails actor, @PathVariable UUID id,
			@Valid @RequestBody PatientRequest body) {
		return PatientResponse.of(service.update(actor, id, toData(body)), service.today());
	}

	@PostMapping("/{id}/deactivate")
	@PreAuthorize("hasAuthority('patient:deactivate')")
	PatientResponse deactivate(@AuthenticationPrincipal SonrisaUserDetails actor, @PathVariable UUID id,
			@Valid @RequestBody DeactivateRequest body) {
		return PatientResponse.of(service.deactivate(actor, id, body.reason().strip()), service.today());
	}

	@PostMapping("/{id}/reactivate")
	@PreAuthorize("hasAuthority('patient:deactivate')")
	PatientResponse reactivate(@AuthenticationPrincipal SonrisaUserDetails actor, @PathVariable UUID id) {
		return PatientResponse.of(service.reactivate(actor, id), service.today());
	}

	private static PatientData toData(PatientRequest b) {
		return new PatientData(b.documentType().strip().toUpperCase(java.util.Locale.ROOT), b.documentNumber().strip(),
				b.firstName().strip().replaceAll("\\s+", " "), b.lastName().strip().replaceAll("\\s+", " "),
				b.birthDate(), Fields.blankToNull(b.sex()), Fields.blankToNull(b.phone()),
				Fields.blankToNull(b.secondaryPhone()), Fields.blankToNull(b.email()),
				Fields.blankToNull(b.address()), Fields.blankToNull(b.city()),
				Fields.blankToNull(b.duplicateJustification()));
	}
}
