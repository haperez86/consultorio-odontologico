package com.sonrisa.messaging.web;

import java.time.Instant;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import jakarta.validation.constraints.NotNull;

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
import org.springframework.web.bind.annotation.RestController;

import com.sonrisa.identity.domain.SonrisaUserDetails;
import com.sonrisa.messaging.application.MessagingService;
import com.sonrisa.messaging.application.MessagingService.ConnectionCommand;
import com.sonrisa.messaging.application.MessagingService.ConnectionView;
import com.sonrisa.messaging.application.MessagingService.SettingsCommand;
import com.sonrisa.messaging.application.OutboxDispatcher;
import com.sonrisa.messaging.domain.MessageKind;
import com.sonrisa.messaging.domain.MessageStatus;
import com.sonrisa.messaging.domain.MessageTemplate;
import com.sonrisa.messaging.domain.MessagingSettings;
import com.sonrisa.messaging.domain.MessagingSettings.NoResponseAction;
import com.sonrisa.messaging.domain.MessagingSettings.SimulationOutcome;
import com.sonrisa.messaging.domain.OutboundMessage;
import com.sonrisa.messaging.domain.ProviderKind;
import com.sonrisa.messaging.domain.StatusChange;
import com.sonrisa.patient.application.PatientBrief;
import com.sonrisa.patient.application.PatientService;
import com.sonrisa.shared.web.ApiException;

/** Messaging administration API. The access token is never accepted nor returned: it lives in the server environment. */
@RestController
@RequestMapping("/api/messaging")
class MessagingController {

	private static final DateTimeFormatter HH_MM = DateTimeFormatter.ofPattern("HH:mm");

	private final MessagingService service;
	private final OutboxDispatcher dispatcher;
	private final PatientService patients;

	MessagingController(MessagingService service, OutboxDispatcher dispatcher, PatientService patients) {
		this.service = service;
		this.dispatcher = dispatcher;
		this.patients = patients;
	}

	record ConnectionResponse(ProviderKind provider, boolean simulation, String status, String displayPhone,
			String displayName, String wabaId, String phoneNumberId, String qualityRating, boolean tokenConfigured,
			Instant lastCheckedAt, String readiness, boolean realSendEnabled, boolean appSecretConfigured,
			boolean verifyTokenConfigured, int allowedRecipients, boolean allowAnyRecipient, String graphApiVersion,
			String lastCheckError, boolean messagingEnabled, boolean correlationDataEnabled) {
		static ConnectionResponse of(ConnectionView v) {
			var c = v.connection();
			return new ConnectionResponse(c.provider(), v.simulation(), c.status(), maskPhone(c.displayPhone()), c.displayName(),
					c.wabaId(), c.phoneNumberId(), c.qualityRating(), v.tokenConfigured(), c.lastCheckedAt(), v.readiness(),
					v.realSendEnabled(), v.appSecretConfigured(), v.verifyTokenConfigured(), v.allowedRecipients(),
					v.allowAnyRecipient(), v.graphApiVersion(), v.lastCheckError(), v.messagingEnabled(),
					v.correlationDataEnabled());
		}

		/** The clinic's business number is shown masked (last four digits). */
		private static String maskPhone(String phone) {
			if (phone == null || phone.length() < 5) {
				return phone;
			}
			return "*".repeat(phone.length() - 4) + phone.substring(phone.length() - 4);
		}
	}

	record ConnectionRequest(@NotNull ProviderKind provider, String displayPhone, String displayName, String wabaId,
			String phoneNumberId) {
	}

	record SettingsResponse(boolean notificationsEnabled, boolean notifyOnCreate, boolean notifyOnCancel,
			boolean notifyOnReschedule, boolean remindersEnabled, Integer reminderLeadMinutes, String sendWindowStart,
			String sendWindowEnd, SimulationOutcome simulationOutcome, int maxAttempts, Integer reminderFollowupLeadMinutes,
			Integer confirmationWindowMinutes, NoResponseAction noResponseAction) {
		static SettingsResponse of(MessagingSettings s, int maxAttempts) {
			return new SettingsResponse(s.notificationsEnabled(), s.notifyOnCreate(), s.notifyOnCancel(),
					s.notifyOnReschedule(), s.remindersEnabled(), s.reminderLeadMinutes(),
					s.sendWindowStart() == null ? null : HH_MM.format(s.sendWindowStart()),
					s.sendWindowEnd() == null ? null : HH_MM.format(s.sendWindowEnd()), s.simulationOutcome(), maxAttempts,
					s.reminderFollowupLeadMinutes(), s.confirmationWindowMinutes(), s.noResponseAction());
		}
	}

	/** The last three fields are optional: a client that does not send them keeps "no additional reminder, no deadline, mark expired". */
	record SettingsRequest(boolean notificationsEnabled, boolean notifyOnCreate, boolean notifyOnCancel,
			boolean notifyOnReschedule, boolean remindersEnabled, Integer reminderLeadMinutes, String sendWindowStart,
			String sendWindowEnd, @NotNull SimulationOutcome simulationOutcome, Integer reminderFollowupLeadMinutes,
			Integer confirmationWindowMinutes, NoResponseAction noResponseAction) {
	}

	record TemplateResponse(UUID id, String code, MessageKind kind, String metaName, String language, String category,
			String approvalStatus, String bodyPreview, List<String> variables, boolean active, String qualityScore) {
		static TemplateResponse of(MessageTemplate t) {
			return new TemplateResponse(t.id(), t.code(), t.kind(), t.metaName(), t.language(), t.category(),
					t.approvalStatus(), t.bodyPreview(), t.variables(), t.active(), t.qualityScore());
		}
	}

	record MessageResponse(UUID id, MessageKind kind, MessageStatus status, boolean simulated, ProviderKind provider,
			UUID patientId, String patientName, UUID appointmentId, String toPhoneMasked, String renderedText, int attempts,
			int maxAttempts, String errorCode, String errorDetail, String blockedReason, Instant scheduledFor,
			Instant createdAt, Instant sentAt, Instant deliveredAt, String providerMessageId) {
	}

	record StatusChangeResponse(String status, String detail, Instant at) {
		static StatusChangeResponse of(StatusChange c) {
			return new StatusChangeResponse(c.status(), c.detail(), c.at());
		}
	}

	record ProcessResponse(int processed, int sent, int failed, int blocked, int retried) {
	}

	@GetMapping("/connection")
	@PreAuthorize("hasAuthority('messaging:read')")
	ConnectionResponse connection() {
		return ConnectionResponse.of(service.connection());
	}

	@PutMapping("/connection")
	@PreAuthorize("hasAuthority('messaging:config')")
	ConnectionResponse updateConnection(@AuthenticationPrincipal SonrisaUserDetails actor,
			@org.springframework.validation.annotation.Validated @RequestBody ConnectionRequest body) {
		return ConnectionResponse.of(service.updateConnection(actor,
				new ConnectionCommand(body.provider(), body.displayPhone(), body.displayName(), body.wabaId(), body.phoneNumberId())));
	}

	@PostMapping("/connection/validate")
	@PreAuthorize("hasAuthority('messaging:config')")
	ConnectionResponse validateConnection(@AuthenticationPrincipal SonrisaUserDetails actor) {
		return ConnectionResponse.of(service.validateConnection(actor));
	}

	record SyncResponse(int updated) {
	}

	@PostMapping("/templates/sync")
	@PreAuthorize("hasAuthority('messaging:config')")
	SyncResponse syncTemplates(@AuthenticationPrincipal SonrisaUserDetails actor) {
		return new SyncResponse(service.syncTemplates(actor));
	}

	@GetMapping("/settings")
	@PreAuthorize("hasAuthority('messaging:read')")
	SettingsResponse settings() {
		return SettingsResponse.of(service.settings(), service.maxAttempts());
	}

	@PutMapping("/settings")
	@PreAuthorize("hasAuthority('messaging:config')")
	SettingsResponse updateSettings(@AuthenticationPrincipal SonrisaUserDetails actor,
			@org.springframework.validation.annotation.Validated @RequestBody SettingsRequest body) {
		MessagingSettings saved = service.updateSettings(actor,
				new SettingsCommand(body.notificationsEnabled(), body.notifyOnCreate(), body.notifyOnCancel(),
						body.notifyOnReschedule(), body.remindersEnabled(), body.reminderLeadMinutes(),
						time(body.sendWindowStart()), time(body.sendWindowEnd()), body.simulationOutcome(),
						body.reminderFollowupLeadMinutes(), body.confirmationWindowMinutes(), body.noResponseAction()));
		return SettingsResponse.of(saved, service.maxAttempts());
	}

	@GetMapping("/templates")
	@PreAuthorize("hasAuthority('messaging:read')")
	List<TemplateResponse> templates() {
		return service.templates().stream().map(TemplateResponse::of).toList();
	}

	@GetMapping("/messages")
	@PreAuthorize("hasAuthority('messaging:read')")
	List<MessageResponse> messages(@RequestParam(required = false) MessageStatus status,
			@RequestParam(required = false) UUID appointmentId, @RequestParam(required = false) UUID patientId,
			@RequestParam(defaultValue = "50") int limit) {
		List<OutboundMessage> list = service.messages(status, appointmentId, patientId, limit);
		Map<UUID, PatientBrief> names = patients.briefs(list.stream().map(OutboundMessage::patientId).collect(Collectors.toSet()));
		return list.stream().map(m -> response(m, names.get(m.patientId()))).toList();
	}

	@GetMapping("/messages/{id}/history")
	@PreAuthorize("hasAuthority('messaging:read')")
	List<StatusChangeResponse> history(@PathVariable UUID id) {
		return service.history(id).stream().map(StatusChangeResponse::of).toList();
	}

	@PostMapping("/messages/process")
	@PreAuthorize("hasAuthority('messaging:send')")
	ProcessResponse process() {
		OutboxDispatcher.Result r = dispatcher.processDue();
		return new ProcessResponse(r.processed(), r.sent(), r.failed(), r.blocked(), r.retried());
	}

	@PostMapping("/messages/{id}/retry")
	@PreAuthorize("hasAuthority('messaging:send')")
	MessageResponse retry(@AuthenticationPrincipal SonrisaUserDetails actor, @PathVariable UUID id,
			@RequestParam(defaultValue = "false") boolean confirmUncertain) {
		OutboundMessage m = service.retry(actor, id, confirmUncertain);
		return response(m, patients.briefs(List.of(m.patientId())).get(m.patientId()));
	}

	@PostMapping("/messages/{id}/cancel")
	@PreAuthorize("hasAuthority('messaging:send')")
	MessageResponse cancel(@AuthenticationPrincipal SonrisaUserDetails actor, @PathVariable UUID id) {
		OutboundMessage m = service.cancel(actor, id);
		return response(m, patients.briefs(List.of(m.patientId())).get(m.patientId()));
	}

	private MessageResponse response(OutboundMessage m, PatientBrief patient) {
		return new MessageResponse(m.id(), m.kind(), m.status(), m.provider() == ProviderKind.SIMULATED, m.provider(),
				m.patientId(), patient == null ? null : (patient.firstName() + " " + patient.lastName()).trim(),
				m.appointmentId(), m.toPhoneMasked(), m.renderedText(), m.attempts(), service.maxAttempts(), m.errorCode(),
				m.errorDetail(), m.blockedReason(), m.scheduledFor(), m.createdAt(), m.sentAt(), m.deliveredAt(),
				m.providerMessageId());
	}

	private static LocalTime time(String value) {
		if (value == null || value.isBlank()) {
			return null;
		}
		try {
			return LocalTime.parse(value.trim());
		}
		catch (DateTimeParseException ex) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "La hora debe tener el formato HH:mm.");
		}
	}
}
