package com.sonrisa.messaging.application;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.event.EventListener;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import com.sonrisa.agenda.application.ConfirmationService;
import com.sonrisa.agenda.domain.AppointmentConfirmation;
import com.sonrisa.audit.application.AuditService;
import com.sonrisa.audit.domain.AuditEventType;
import com.sonrisa.audit.domain.AuditOutcome;
import com.sonrisa.clinic.application.ClinicService;
import com.sonrisa.identity.domain.SonrisaUserDetails;
import com.sonrisa.messaging.domain.MessageKind;
import com.sonrisa.messaging.domain.MessageStatus;
import com.sonrisa.messaging.domain.MessageTemplate;
import com.sonrisa.messaging.domain.MessagingSettings;
import com.sonrisa.messaging.domain.MessagingSettings.NoResponseAction;
import com.sonrisa.messaging.domain.MessagingSettings.SimulationOutcome;
import com.sonrisa.messaging.domain.OutboundMessage;
import com.sonrisa.messaging.domain.ProviderKind;
import com.sonrisa.messaging.domain.StatusChange;
import com.sonrisa.messaging.domain.WhatsAppConnection;
import com.sonrisa.messaging.persistence.MessagingRepository;
import com.sonrisa.messaging.provider.MetaCloudConfig;
import com.sonrisa.messaging.provider.MetaGraphClient;
import com.sonrisa.messaging.port.SendResult;
import com.sonrisa.messaging.provider.WhatsAppCloudProvider;
import com.sonrisa.patient.application.CommunicationCheck;
import com.sonrisa.patient.application.PatientBrief;
import com.sonrisa.patient.application.PatientService;
import com.sonrisa.shared.messaging.AppointmentMessageEvent;
import com.sonrisa.shared.web.ApiException;

/**
 * Messaging application service: configuration, the outbox (enqueue, idempotent) and manual operations. It listens to the
 * agenda's {@link AppointmentMessageEvent}s inside the agenda's own transaction, so a message exists if and only if the
 * appointment change committed. Sending is done later by {@link OutboxDispatcher}, never here.
 */
@Service
public class MessagingService {

	private static final Logger log = LoggerFactory.getLogger(MessagingService.class);
	private static final String CHANNEL = "WHATSAPP";
	private static final String LANGUAGE = "es";
	private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy");
	private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");

	private final MessagingRepository repository;
	private final PatientService patients;
	private final ClinicService clinic;
	private final AuditService audit;
	private final Clock clock;
	private final WhatsAppCloudProvider cloud;
	private final MetaCloudConfig metaConfig;
	private final MetaGraphClient graph;
	private final int maxAttempts;
	/** The value Spring resolved at startup from every property source (the environment included), read-only. */
	private final boolean messagingEnabled;
	private final String defaultCountryCode;
	private final ConfirmationService confirmations;
	private final ConfirmationMessaging confirmationMessaging;
	/** A savepoint inside the agenda's transaction: what fails in here is undone without touching the appointment. */
	private final TransactionTemplate savepoint;

	MessagingService(MessagingRepository repository, PatientService patients, ClinicService clinic, AuditService audit,
			Clock clock, WhatsAppCloudProvider cloud, MetaCloudConfig metaConfig, MetaGraphClient graph,
			@Value("${sonrisa.messaging.max-attempts:3}") int maxAttempts,
			@Value("${sonrisa.messaging.enabled:false}") boolean messagingEnabled,
			@Value("${sonrisa.messaging.default-country-code:57}") String defaultCountryCode,
			ConfirmationService confirmations, ConfirmationMessaging confirmationMessaging,
			PlatformTransactionManager transactionManager) {
		this.repository = repository;
		this.patients = patients;
		this.clinic = clinic;
		this.audit = audit;
		this.clock = clock;
		this.cloud = cloud;
		this.metaConfig = metaConfig;
		this.graph = graph;
		this.maxAttempts = maxAttempts;
		this.messagingEnabled = messagingEnabled;
		this.defaultCountryCode = defaultCountryCode;
		this.confirmations = confirmations;
		this.confirmationMessaging = confirmationMessaging;
		this.savepoint = new TransactionTemplate(transactionManager);
		this.savepoint.setPropagationBehavior(TransactionDefinition.PROPAGATION_NESTED);
	}

	// ---- configuration ----------------------------------------------------------------------------

	/**
	 * {@code readiness} says where the account stands: NOT_CONFIGURED, CONFIGURED_DISABLED, SIMULATION_ACTIVE,
	 * CONNECTION_VALIDATED (Meta answered, sending still off) or REAL_SEND_ENABLED. A validated connection is never permission to send.
	 */
	public record ConnectionView(WhatsAppConnection connection, boolean simulation, boolean tokenConfigured, String readiness,
			boolean realSendEnabled, boolean appSecretConfigured, boolean verifyTokenConfigured, int allowedRecipients,
			boolean allowAnyRecipient, String graphApiVersion, String lastCheckError, boolean messagingEnabled,
			boolean correlationDataEnabled) {
	}

	public record ConnectionCommand(ProviderKind provider, String displayPhone, String displayName, String wabaId,
			String phoneNumberId) {
	}

	public record SettingsCommand(boolean notificationsEnabled, boolean notifyOnCreate, boolean notifyOnCancel,
			boolean notifyOnReschedule, boolean remindersEnabled, Integer reminderLeadMinutes, LocalTime sendWindowStart,
			LocalTime sendWindowEnd, SimulationOutcome simulationOutcome, Integer reminderFollowupLeadMinutes,
			Integer confirmationWindowMinutes, NoResponseAction noResponseAction) {
	}

	public int maxAttempts() {
		return maxAttempts;
	}

	@Transactional(readOnly = true)
	public ConnectionView connection() {
		WhatsAppConnection c = repository.connection();
		return view(c, null);
	}

	private ConnectionView view(WhatsAppConnection c, String lastCheckError) {
		boolean simulation = c.provider() == ProviderKind.SIMULATED;
		String readiness;
		if (simulation) {
			readiness = "SIMULATION_ACTIVE";
		}
		else if (!cloud.tokenConfigured() || cloud.phoneNumberId().isBlank()) {
			readiness = "NOT_CONFIGURED";
		}
		else if (cloud.ready() && repository.settings().notificationsEnabled()) {
			readiness = "REAL_SEND_ENABLED";
		}
		else if ("CONNECTED".equals(c.status())) {
			readiness = "CONNECTION_VALIDATED";
		}
		else {
			readiness = "CONFIGURED_DISABLED";
		}
		return new ConnectionView(c, simulation, cloud.tokenConfigured(), readiness, metaConfig.realSendEnabled(),
				metaConfig.hasAppSecret(), metaConfig.hasVerifyToken(), metaConfig.allowedRecipientCount(),
				metaConfig.allowAnyRecipient(), metaConfig.apiVersion(), lastCheckError, messagingEnabled,
				metaConfig.correlationDataEnabled());
	}

	/**
	 * Asks Meta (read-only) for the business number's data. It proves the credentials work; it neither sends anything nor
	 * enables sending. A failure leaves the status ERROR and returns why, never the token.
	 */
	@Transactional
	public ConnectionView validateConnection(SonrisaUserDetails actor) {
		WhatsAppConnection c = repository.connection();
		if (c.provider() != ProviderKind.WHATSAPP_CLOUD) {
			throw new ApiException(HttpStatus.CONFLICT, "Seleccione el proveedor WhatsApp Cloud API para validar la conexión.");
		}
		if (!cloud.tokenConfigured() || cloud.phoneNumberId().isBlank()) {
			throw new ApiException(HttpStatus.CONFLICT, "Faltan el token de acceso o el identificador del número en el servidor.");
		}
		Instant now = Instant.now(clock);
		String error = null;
		String status = "CONNECTED";
		try {
			MetaGraphClient.PhoneInfo info = graph.phoneInfo(cloud.phoneNumberId());
			repository.updateConnectionCheck(status, info.displayPhone(), info.verifiedName(), info.qualityRating(), now);
		}
		catch (MetaGraphClient.MetaApiException ex) {
			status = "ERROR";
			error = ex.internalCode();
			repository.updateConnectionCheck(status, null, null, null, now);
		}
		audit.record(AuditEventType.MESSAGING_CONNECTION_CHANGED, error == null ? AuditOutcome.SUCCESS : AuditOutcome.FAILURE,
				actor.id(), actor.username(), null, Map.of("provider", ProviderKind.WHATSAPP_CLOUD.name(), "status", status));
		return view(repository.connection(), error);
	}

	/** Reads the approval status Meta holds for the clinic's templates and stores it. Returns how many templates changed status. */
	@Transactional
	public int syncTemplates(SonrisaUserDetails actor) {
		WhatsAppConnection c = repository.connection();
		String waba = c.wabaId() != null && !c.wabaId().isBlank() ? c.wabaId() : metaConfig.envWabaId();
		if (c.provider() != ProviderKind.WHATSAPP_CLOUD || !cloud.tokenConfigured() || waba.isBlank()) {
			throw new ApiException(HttpStatus.CONFLICT, "Faltan el proveedor Meta, el token o el identificador de la cuenta (WABA ID).");
		}
		Instant now = Instant.now(clock);
		int updated = 0;
		try {
			for (MetaGraphClient.RemoteTemplate t : graph.templates(waba)) {
				var id = repository.findTemplateId(t.name(), t.language());
				var mapped = MetaTemplateStatus.map(t.status());
				if (id.isEmpty() || mapped.isEmpty()) {
					continue;
				}
				// The manual sync is the freshest truth: it applies at "now" and outranks any earlier webhook event.
				if (repository.updateTemplateStatus(id.get(), mapped.get(), null, now, now)) {
					updated++;
				}
				if (WhatsAppWebhookService.CATEGORIES.contains(t.category())) {
					repository.updateTemplateCategory(id.get(), t.category(), now, now);
				}
			}
		}
		catch (MetaGraphClient.MetaApiException ex) {
			throw new ApiException(HttpStatus.BAD_GATEWAY, "No se pudo consultar las plantillas en Meta (" + ex.internalCode() + ").");
		}
		audit.record(AuditEventType.MESSAGING_SETTINGS_CHANGED, AuditOutcome.SUCCESS, actor.id(), actor.username(), null,
				Map.of("templatesSynced", updated));
		return updated;
	}

	@Transactional
	public ConnectionView updateConnection(SonrisaUserDetails actor, ConnectionCommand command) {
		if (command.provider() == null) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "Indique el proveedor.");
		}
		String phone = blankToNull(command.displayPhone());
		if (phone != null && !phone.matches("\\+?[0-9 ()-]{7,20}")) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "El número comercial no es válido.");
		}
		String waba = blankToNull(command.wabaId());
		String phoneNumberId = blankToNull(command.phoneNumberId());
		String status = command.provider() == ProviderKind.SIMULATED ? "SIMULATED"
				: (waba != null && phoneNumberId != null && cloud.tokenConfigured() ? "PENDING" : "NOT_CONFIGURED");
		repository.updateConnection(command.provider(), status, phone, blankToNull(command.displayName()), waba,
				phoneNumberId, actor.id());
		// Never audit values that could identify the account: only what changed in kind.
		audit.record(AuditEventType.MESSAGING_CONNECTION_CHANGED, AuditOutcome.SUCCESS, actor.id(), actor.username(), null,
				Map.of("provider", command.provider().name(), "status", status));
		return connection();
	}

	@Transactional(readOnly = true)
	public MessagingSettings settings() {
		return repository.settings();
	}

	@Transactional
	public MessagingSettings updateSettings(SonrisaUserDetails actor, SettingsCommand c) {
		if (c.reminderLeadMinutes() != null && c.reminderLeadMinutes() <= 0) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "La anticipación del recordatorio debe ser mayor que cero.");
		}
		if ((c.sendWindowStart() == null) != (c.sendWindowEnd() == null)) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "Indique el inicio y el fin de la ventana de envío, o ninguno.");
		}
		if (c.sendWindowStart() != null && c.sendWindowStart().equals(c.sendWindowEnd())) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "La ventana de envío no puede tener el mismo inicio y fin.");
		}
		if (c.simulationOutcome() == null) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "Indique el resultado de la simulación.");
		}
		if (c.reminderFollowupLeadMinutes() != null) {
			if (c.reminderFollowupLeadMinutes() <= 0) {
				throw new ApiException(HttpStatus.BAD_REQUEST, "La anticipación del recordatorio adicional debe ser mayor que cero.");
			}
			if (c.reminderLeadMinutes() == null || c.reminderFollowupLeadMinutes() >= c.reminderLeadMinutes()) {
				throw new ApiException(HttpStatus.BAD_REQUEST,
						"El recordatorio adicional debe salir más cerca de la cita que el primer recordatorio.");
			}
		}
		if (c.confirmationWindowMinutes() != null && c.confirmationWindowMinutes() <= 0) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "El plazo para responder debe ser mayor que cero.");
		}
		NoResponseAction noResponse = c.noResponseAction() == null ? NoResponseAction.MARK_EXPIRED : c.noResponseAction();
		MessagingSettings next = new MessagingSettings(c.notificationsEnabled(), c.notifyOnCreate(), c.notifyOnCancel(),
				c.notifyOnReschedule(), c.remindersEnabled(), c.reminderLeadMinutes(), c.sendWindowStart(),
				c.sendWindowEnd(), c.simulationOutcome(), c.reminderFollowupLeadMinutes(), c.confirmationWindowMinutes(),
				noResponse);
		MessagingSettings before = repository.settings();
		repository.updateSettings(next, actor.id());
		Map<String, Object> details = new LinkedHashMap<>();
		details.put("notificationsEnabled", before.notificationsEnabled() + "->" + next.notificationsEnabled());
		details.put("notifyOnCreate", next.notifyOnCreate());
		details.put("notifyOnCancel", next.notifyOnCancel());
		details.put("notifyOnReschedule", next.notifyOnReschedule());
		details.put("remindersEnabled", next.remindersEnabled());
		details.put("reminderFollowupLeadMinutes", next.reminderFollowupLeadMinutes());
		details.put("confirmationWindowMinutes", next.confirmationWindowMinutes());
		details.put("noResponseAction", next.noResponseAction().name());
		audit.record(AuditEventType.MESSAGING_SETTINGS_CHANGED, AuditOutcome.SUCCESS, actor.id(), actor.username(), null,
				details);
		return next;
	}

	@Transactional(readOnly = true)
	public List<MessageTemplate> templates() {
		return repository.templates();
	}

	// ---- reading ----------------------------------------------------------------------------------

	@Transactional(readOnly = true)
	public List<OutboundMessage> messages(MessageStatus status, UUID appointmentId, UUID patientId, int limit) {
		return repository.list(status, appointmentId, patientId, Math.min(Math.max(limit, 1), 200));
	}

	@Transactional(readOnly = true)
	public OutboundMessage message(UUID id) {
		return repository.find(id).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "El mensaje no existe."));
	}

	@Transactional(readOnly = true)
	public List<StatusChange> history(UUID id) {
		message(id);
		return repository.history(id);
	}

	// ---- enqueue (idempotent) ---------------------------------------------------------------------

	/**
	 * Agenda hook. Runs in the agenda's transaction, so a message exists only if the appointment change commits. A failure here
	 * must never break the appointment: each step has its own savepoint, and an unexpected error undoes that step only and is
	 * logged. Catching the exception would not be enough, because PostgreSQL refuses every statement after a failed one.
	 * Withdrawing what no longer applies is a separate step from announcing the change, so a failed notice never leaves an old
	 * reminder queued.
	 */
	@EventListener
	public void onAppointmentEvent(AppointmentMessageEvent event) {
		Instant now = Instant.now(clock);
		switch (event.kind()) {
			case CREATED -> announce(event, MessageKind.CREATED_NOTICE, now);
			case CANCELLED -> {
				withdraw(event, "CITA_CANCELADA", now);
				announce(event, MessageKind.CANCELLED_NOTICE, now);
			}
			case RESCHEDULED -> announce(event, MessageKind.RESCHEDULED_NOTICE, now);
			case SUPERSEDED -> withdraw(event, "CITA_REPROGRAMADA", now);
		}
	}

	private void announce(AppointmentMessageEvent event, MessageKind kind, Instant now) {
		isolated(event, "queue the notice", () -> enqueue(kind, event.appointmentId(), event.patientId(), event.startsAt(),
				event.actorUserId(), now));
	}

	private void withdraw(AppointmentMessageEvent event, String reason, Instant now) {
		// Two steps: either one alone already stops the reminder (the dispatcher does not send it when its request is closed).
		isolated(event, "withdraw the pending messages", () -> withdrawPending(event.appointmentId(), now));
		isolated(event, "close the confirmation request", () -> closeConfirmation(event.appointmentId(), reason, now));
	}

	private void isolated(AppointmentMessageEvent event, String step, Runnable work) {
		try {
			savepoint.executeWithoutResult(status -> work.run());
		}
		catch (RuntimeException ex) {
			// Only the type: a database message may quote the values of the row, and with them personal data.
			log.error("Could not {} for appointment {} ({}): {}", step, event.appointmentId(), event.kind(), ex.getClass().getName());
		}
	}

	/**
	 * Queues one message. Returns empty when the kind is switched off (everything is off by default) and the existing
	 * message when the same request was already made (idempotency by {@code dedupe_key}).
	 */
	@Transactional
	public Optional<OutboundMessage> enqueue(MessageKind kind, UUID appointmentId, UUID patientId, Instant startsAt,
			UUID actorUserId, Instant now) {
		return enqueue(kind, appointmentId, patientId, startsAt, actorUserId, now, false);
	}

	/**
	 * Queues the automatic reminder, which also asks the patient to confirm. {@code followup} is the optional additional
	 * reminder: it shares the confirmation request of the first one and is only queued while that request is still open.
	 */
	@Transactional
	public Optional<OutboundMessage> enqueueReminder(UUID appointmentId, UUID patientId, Instant startsAt, boolean followup,
			Instant now) {
		return enqueue(MessageKind.REMINDER, appointmentId, patientId, startsAt, null, now, followup);
	}

	private Optional<OutboundMessage> enqueue(MessageKind kind, UUID appointmentId, UUID patientId, Instant startsAt,
			UUID actorUserId, Instant now, boolean followup) {
		MessagingSettings settings = repository.settings();
		if (!settings.allows(kind)) {
			return Optional.empty();
		}
		Optional<AppointmentConfirmation> open = kind == MessageKind.REMINDER ? confirmations.pendingOf(appointmentId) : Optional.empty();
		if (followup && open.isEmpty()) {
			return Optional.empty();
		}
		String dedupe = kind.name() + ":" + appointmentId + (kind == MessageKind.REMINDER ? ":" + startsAt.getEpochSecond() : "");
		if (followup) {
			dedupe = "REMINDER_FOLLOWUP:" + appointmentId + ":" + startsAt.getEpochSecond();
		}
		Optional<OutboundMessage> existing = repository.findByDedupeKey(dedupe);
		if (existing.isPresent()) {
			return existing;
		}
		ProviderKind provider = repository.connection().provider();
		Optional<MessageTemplate> template = repository.templateFor(kind, LANGUAGE).filter(MessageTemplate::active);
		String blocked = template.isEmpty() ? "TEMPLATE_UNAVAILABLE" : null;
		CommunicationCheck check = patients.communicationAllowed(patientId, CHANNEL);
		if (blocked == null && !check.allowed()) {
			blocked = check.reason();
		}
		Optional<String> phone = patients.contactPhone(patientId).flatMap(p -> PhoneNormalizer.toE164(p, defaultCountryCode));
		if (blocked == null && phone.isEmpty()) {
			blocked = "INVALID_PHONE";
		}
		String masked = phone.map(PhoneNormalizer::mask).orElse(null);
		String text = template.map(t -> render(t, patientId, startsAt)).orElse(null);
		UUID id = UUID.randomUUID();
		MessageStatus status = blocked == null ? MessageStatus.PENDING : MessageStatus.BLOCKED;
		boolean created = repository.insertMessage(id, kind, appointmentId, patientId, template.map(MessageTemplate::id).orElse(null),
				masked, text, status, blocked, dedupe, provider, now, actorUserId, now);
		if (!created) {
			return repository.findByDedupeKey(dedupe);
		}
		repository.addHistory(id, status.name(), blocked == null ? "En cola" : "No se enviará: " + blocked, now);
		audit.record(blocked == null ? AuditEventType.MESSAGE_QUEUED : AuditEventType.MESSAGE_BLOCKED, AuditOutcome.SUCCESS,
				actorUserId, null, null, auditDetails(id, kind, appointmentId, provider, blocked));
		if (template.isPresent() && template.get().confirmationButtons()) {
			// The message that carries the buttons belongs to a confirmation request, opened here the first time.
			AppointmentConfirmation request = open.orElseGet(
					() -> confirmations.open(appointmentId, patientId, startsAt, settings.confirmationWindow(), now));
			repository.linkConfirmation(id, request.id());
			if (blocked != null) {
				confirmationMessaging.messageUnreachable(id, blocked, now);
			}
		}
		return repository.find(id);
	}

	private void closeConfirmation(UUID appointmentId, String reason, Instant now) {
		confirmations.pendingOf(appointmentId).ifPresent(c -> confirmations.expire(c, reason, now));
	}

	private void withdrawPending(UUID appointmentId, Instant now) {
		for (UUID id : repository.cancelPendingOfAppointment(appointmentId, now)) {
			repository.addHistory(id, MessageStatus.CANCELLED.name(), "La cita ya no aplica", now);
			audit.record(AuditEventType.MESSAGE_CANCELLED, AuditOutcome.SUCCESS, null, null, null,
					Map.of("messageId", id.toString(), "reason", "APPOINTMENT_CHANGED"));
		}
	}

	/** Reminder text: first name, date, time and clinic name only. */
	private String render(MessageTemplate template, UUID patientId, Instant startsAt) {
		PatientBrief brief = patients.briefs(List.of(patientId)).get(patientId);
		ZoneId zone = clinic.zone();
		ZonedDateTime local = startsAt.atZone(zone);
		return template.bodyPreview()
				.replace("{{nombre}}", brief == null ? "" : brief.firstName())
				.replace("{{fecha}}", DATE.format(local))
				.replace("{{hora}}", TIME.format(local))
				.replace("{{consultorio}}", clinic.get().displayName());
	}

	// ---- manual operations ------------------------------------------------------------------------

	@Transactional
	public OutboundMessage retry(SonrisaUserDetails actor, UUID id) {
		return retry(actor, id, false);
	}

	/**
	 * A send whose outcome is uncertain (the answer was lost after the request left) may already have reached the patient, and the
	 * Cloud API has no idempotency key: retrying it blindly could send the message twice. It is therefore never retried
	 * automatically, and a manual retry needs {@code confirmUncertain}: the administrator was warned that Meta may have received
	 * it and that resending can duplicate it, and accepted that risk. Both the warning and the confirmation are audited.
	 */
	@Transactional(noRollbackFor = ApiException.class)
	public OutboundMessage retry(SonrisaUserDetails actor, UUID id, boolean confirmUncertain) {
		OutboundMessage m = message(id);
		Instant now = Instant.now(clock);
		boolean uncertain = m.status() == MessageStatus.FAILED && SendResult.OUTCOME_UNKNOWN.equals(m.errorCode());
		if (uncertain && !confirmUncertain) {
			// The warning itself is audited (this transaction is kept despite the 409, see noRollbackFor).
			audit.record(AuditEventType.MESSAGE_RETRY_REQUESTED, AuditOutcome.FAILURE, actor.id(), actor.username(), null,
					retryDetails(id, m, true, false));
			throw new ApiException(HttpStatus.CONFLICT, UNCERTAIN_RETRY_WARNING);
		}
		if (!m.status().retryableByHand() || !repository.setStatus(id, m.status(), MessageStatus.PENDING, null, now, true, now)) {
			throw new ApiException(HttpStatus.CONFLICT, "Solo se pueden reintentar mensajes fallidos o agotados.");
		}
		confirmationMessaging.messageReachable(id, now);
		repository.addHistory(id, MessageStatus.PENDING.name(), uncertain
				? "Reintento manual confirmado por la persona administradora: Meta pudo haber recibido el mensaje y el reenvío puede generar un duplicado"
				: "Reintento manual", now);
		audit.record(AuditEventType.MESSAGE_RETRY_REQUESTED, AuditOutcome.SUCCESS, actor.id(), actor.username(), null,
				retryDetails(id, m, uncertain, uncertain));
		return message(id);
	}

	/** Shown to the administrator before an uncertain send is resent; it never claims the message did not go out. */
	static final String UNCERTAIN_RETRY_WARNING = "Meta pudo haber recibido este mensaje. Si lo reenvía, el paciente puede recibir un "
			+ "duplicado. Verifique en WhatsApp Manager y reenvíe solo si acepta ese riesgo.";

	private static Map<String, Object> retryDetails(UUID id, OutboundMessage m, boolean uncertain, boolean confirmed) {
		Map<String, Object> details = new LinkedHashMap<>();
		details.put("messageId", id.toString());
		details.put("from", m.status().name());
		if (uncertain) {
			details.put("warning", "META_MAY_HAVE_RECEIVED_DUPLICATE_RISK");
			details.put("confirmedByAdministrator", confirmed);
		}
		return details;
	}

	@Transactional
	public OutboundMessage cancel(SonrisaUserDetails actor, UUID id) {
		OutboundMessage m = message(id);
		Instant now = Instant.now(clock);
		if (m.status() != MessageStatus.PENDING
				|| !repository.setStatus(id, MessageStatus.PENDING, MessageStatus.CANCELLED, null, null, false, now)) {
			throw new ApiException(HttpStatus.CONFLICT, "Solo se pueden cancelar mensajes pendientes.");
		}
		repository.addHistory(id, MessageStatus.CANCELLED.name(), "Cancelado manualmente", now);
		audit.record(AuditEventType.MESSAGE_CANCELLED, AuditOutcome.SUCCESS, actor.id(), actor.username(), null,
				Map.of("messageId", id.toString(), "reason", "MANUAL"));
		return message(id);
	}

	static Map<String, Object> auditDetails(UUID messageId, MessageKind kind, UUID appointmentId, ProviderKind provider,
			String reason) {
		Map<String, Object> details = new LinkedHashMap<>();
		details.put("messageId", messageId.toString());
		details.put("kind", kind.name());
		if (appointmentId != null) {
			details.put("appointmentId", appointmentId.toString());
		}
		details.put("provider", provider.name());
		details.put("simulated", provider == ProviderKind.SIMULATED);
		if (reason != null) {
			details.put("reason", reason);
		}
		return details;
	}

	private static String blankToNull(String value) {
		return value == null || value.isBlank() ? null : value.trim();
	}
}
