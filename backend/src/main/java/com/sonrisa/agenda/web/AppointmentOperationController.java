package com.sonrisa.agenda.web;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

import jakarta.validation.Valid;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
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

import com.sonrisa.agenda.application.AppointmentOperationService;
import com.sonrisa.agenda.application.AppointmentOperationService.Registered;
import com.sonrisa.agenda.domain.AppointmentOperation;
import com.sonrisa.agenda.domain.AppointmentStatus;
import com.sonrisa.identity.domain.SonrisaUserDetails;
import com.sonrisa.shared.web.ApiException;

/** The caller's own appointment operations: register before creating, recover, abandon and acknowledge. */
@RestController
@RequestMapping("/api/appointments/operations")
class AppointmentOperationController {

	/** {@code appointmentStatus} is how the created appointment stands now, not how it was created. */
	record OperationResponse(UUID key, UUID patientId, Instant startsAt, AppointmentOperation.State state,
			UUID appointmentId, AppointmentStatus appointmentStatus) {

		static OperationResponse of(AppointmentOperation o) {
			return new OperationResponse(o.key(), o.patientId(), o.startsAt(), o.state(), o.appointmentId(),
					o.appointmentStatus());
		}
	}

	private final AppointmentOperationService service;

	AppointmentOperationController(AppointmentOperationService service) {
		this.service = service;
	}

	@PutMapping("/{key}")
	@PreAuthorize("hasAuthority('appointment:write')")
	ResponseEntity<OperationResponse> register(@AuthenticationPrincipal SonrisaUserDetails actor, @PathVariable UUID key,
			@Valid @RequestBody AppointmentController.CreateRequest body) {
		Registered result = auditing(service, actor, key, () -> service.register(actor, key, body.command()));
		return ResponseEntity.status(result.created() ? HttpStatus.CREATED : HttpStatus.OK)
				.body(OperationResponse.of(result.operation()));
	}

	/** Records a reuse of the key with other data, outside the transaction that refused it. */
	static <T> T auditing(AppointmentOperationService service, SonrisaUserDetails actor, UUID key, Supplier<T> action) {
		try {
			return action.get();
		}
		catch (ApiException ex) {
			if (AppointmentOperationService.MISMATCH.equals(ex.code())) {
				service.auditMismatch(actor, key);
			}
			throw ex;
		}
	}

	@GetMapping
	@PreAuthorize("hasAuthority('appointment:write')")
	List<OperationResponse> open(@AuthenticationPrincipal SonrisaUserDetails actor) {
		return service.open(actor).stream().map(OperationResponse::of).toList();
	}

	@GetMapping("/{key}")
	@PreAuthorize("hasAuthority('appointment:write')")
	OperationResponse get(@AuthenticationPrincipal SonrisaUserDetails actor, @PathVariable UUID key) {
		return OperationResponse.of(service.get(actor, key));
	}

	@PostMapping("/{key}/abandon")
	@PreAuthorize("hasAuthority('appointment:write')")
	OperationResponse abandon(@AuthenticationPrincipal SonrisaUserDetails actor, @PathVariable UUID key) {
		return OperationResponse.of(service.abandon(actor, key));
	}

	@PostMapping("/{key}/ack")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	@PreAuthorize("hasAuthority('appointment:write')")
	void acknowledge(@AuthenticationPrincipal SonrisaUserDetails actor, @PathVariable UUID key) {
		service.acknowledge(actor, key);
	}
}
