package com.sonrisa.messaging.application;

import java.nio.charset.StandardCharsets;
import java.security.InvalidKeyException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.text.Normalizer;
import java.time.Clock;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import com.sonrisa.audit.application.AuditService;
import com.sonrisa.audit.domain.AuditEventType;
import com.sonrisa.audit.domain.AuditOutcome;
import com.sonrisa.messaging.domain.MessageStatus;
import com.sonrisa.messaging.domain.OutboundMessage;
import com.sonrisa.messaging.domain.ProviderKind;
import com.sonrisa.messaging.persistence.MessagingRepository;
import com.sonrisa.messaging.port.SendResult;
import com.sonrisa.messaging.provider.MetaCloudConfig;
import com.sonrisa.messaging.provider.MetaErrorClassifier;
import com.sonrisa.patient.application.PatientService;
import com.sonrisa.patient.application.PrivacyService;

/**
 * Handles Meta's webhooks. Nothing is trusted before {@link #validSignature}: the HMAC-SHA256 of the raw body with the app
 * secret. Every handler is idempotent (a duplicate or replayed notification changes nothing) and a status never moves
 * backwards: sent &lt; delivered &lt; read, and a failure cannot undo a delivery. Phone numbers and message texts are never logged.
 */
@Service
public class WhatsAppWebhookService {

	private static final Logger log = LoggerFactory.getLogger(WhatsAppWebhookService.class);

	static final Set<String> CATEGORIES = Set.of("UTILITY", "MARKETING", "AUTHENTICATION");
	private static final Set<String> QUALITY_SCORES = Set.of("GREEN", "YELLOW", "RED", "UNKNOWN");
	/** A sender phone number as WhatsApp writes it in wa_id: digits only, so a business-scoped user id never matches. */
	private static final Pattern PHONE_DIGITS = Pattern.compile("\\+?\\d{8,15}");

	private final MetaCloudConfig config;
	private final MessagingRepository repository;
	private final PatientService patients;
	private final PrivacyService privacy;
	private final ConfirmationReplyService replies;
	private final ConfirmationMessaging confirmationMessaging;
	private final AuditService audit;
	private final JsonMapper json;
	private final Clock clock;

	WhatsAppWebhookService(MetaCloudConfig config, MessagingRepository repository, PatientService patients,
			PrivacyService privacy, ConfirmationReplyService replies, ConfirmationMessaging confirmationMessaging,
			AuditService audit, JsonMapper json, Clock clock) {
		this.config = config;
		this.repository = repository;
		this.patients = patients;
		this.privacy = privacy;
		this.replies = replies;
		this.confirmationMessaging = confirmationMessaging;
		this.audit = audit;
		this.json = json;
		this.clock = clock;
	}

	// ---- verification and authenticity ----------------------------------------------------------------

	/** Answers Meta's one-time subscription check: the challenge to echo, only when the verify token matches. */
	public Optional<String> verify(String mode, String token, String challenge) {
		if (!config.hasVerifyToken() || !"subscribe".equals(mode) || token == null || challenge == null
				|| !constantTimeEquals(token, config.verifyToken())) {
			return Optional.empty();
		}
		return Optional.of(challenge);
	}

	/** {@code X-Hub-Signature-256} must be {@code sha256=} + HMAC-SHA256(raw body, app secret). Without a secret nothing is valid. */
	public boolean validSignature(byte[] rawBody, String header) {
		if (!config.hasAppSecret() || header == null || !header.startsWith("sha256=") || rawBody == null) {
			return false;
		}
		try {
			Mac mac = Mac.getInstance("HmacSHA256");
			mac.init(new SecretKeySpec(config.appSecret().getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
			String expected = HexFormat.of().formatHex(mac.doFinal(rawBody));
			return constantTimeEquals(expected, header.substring("sha256=".length()).toLowerCase(Locale.ROOT));
		}
		catch (NoSuchAlgorithmException | InvalidKeyException ex) {
			return false;
		}
	}

	private static boolean constantTimeEquals(String a, String b) {
		return MessageDigest.isEqual(a.getBytes(StandardCharsets.UTF_8), b.getBytes(StandardCharsets.UTF_8));
	}

	// ---- processing (only after the signature was validated) -----------------------------------------------

	@Transactional
	public void process(byte[] rawBody) {
		JsonNode root;
		try {
			root = json.readTree(rawBody);
		}
		catch (RuntimeException ex) {
			log.warn("WhatsApp webhook with a valid signature but an unreadable body was ignored");
			return;
		}
		Instant now = Instant.now(clock);
		for (JsonNode entry : root.path("entry")) {
			for (JsonNode change : entry.path("changes")) {
				String field = change.path("field").asString("");
				JsonNode value = change.path("value");
				switch (field) {
					case "messages" -> {
						for (JsonNode status : value.path("statuses")) {
							applyStatus(status, now);
						}
						for (JsonNode message : value.path("messages")) {
							inbound(message, value.path("contacts"), now);
						}
					}
					// Template events are separate notifications with their own structure (no metadata, statuses or messages).
					case "message_template_status_update" -> templateUpdate(value, eventTime(entry, now), now);
					case "template_category_update" -> categoryUpdate(value, eventTime(entry, now), now);
					case "message_template_quality_update" -> qualityUpdate(value, eventTime(entry, now), now);
					default -> {
						// Other fields (account and phone number updates) are not acted upon.
					}
				}
			}
		}
	}

	private void applyStatus(JsonNode st, Instant now) {
		String wamid = st.path("id").asString("");
		String status = st.path("status").asString("");
		String correlation = st.path("biz_opaque_callback_data").asString("");
		Optional<OutboundMessage> found = wamid.isBlank() ? Optional.empty() : repository.findByProviderMessageId(wamid);
		if (found.isEmpty() && !correlation.isBlank()) {
			found = repository.findByDedupeKey(correlation);
		}
		if (found.isEmpty() || found.get().provider() != ProviderKind.WHATSAPP_CLOUD) {
			return;
		}
		OutboundMessage m = found.get();
		if (m.providerMessageId() != null && !wamid.isBlank() && !m.providerMessageId().equals(wamid)) {
			return;
		}
		Instant at = st.path("timestamp").asLong(0) > 0 ? Instant.ofEpochSecond(st.path("timestamp").asLong()) : now;
		switch (status) {
			case "sent" -> advance(m, MessageStatus.SENT, wamid, at, now, "Meta: enviado");
			case "delivered" -> advance(m, MessageStatus.DELIVERED, wamid, at, now, "Meta: entregado al destinatario");
			case "read" -> advance(m, MessageStatus.READ, wamid, at, now, "Meta: leído por el destinatario");
			case "failed" -> failed(m, st.path("errors").path(0), wamid, at, now);
			default -> {
				// "played" and unknown values do not apply to templated text.
			}
		}
	}

	private static int rank(MessageStatus s) {
		return switch (s) {
			case SENT -> 1;
			case DELIVERED -> 2;
			case READ -> 3;
			default -> 0;
		};
	}

	private void advance(OutboundMessage m, MessageStatus target, String wamid, Instant at, Instant now, String detail) {
		if (rank(target) <= rank(m.status())) {
			return;
		}
		if (target == MessageStatus.SENT && (aboutPreviousAttempt(m) || certainFailure(m))) {
			// "sent" only says Meta took the message: late, it neither undoes a known failure nor stands for a queued retry.
			return;
		}
		if (repository.applyProviderStatus(m.id(), m.status(), target, wamid.isBlank() ? null : wamid, at, null, null, now)) {
			repository.addHistory(m.id(), target.name(), detail, now);
			// Webhooks are unordered: if the request was already "no contact", the message did arrive and the patient can still answer.
			confirmationMessaging.messageReachable(m.id(), now);
		}
	}

	/** Failed for a known reason, unlike an uncertain outcome, which a later notification from Meta does resolve. */
	private static boolean certainFailure(OutboundMessage m) {
		return m.status() == MessageStatus.DEAD
				|| m.status() == MessageStatus.FAILED && !SendResult.OUTCOME_UNKNOWN.equals(m.errorCode());
	}

	/** A message waiting to go out that already has a Meta id was queued again by hand: the id belongs to the failed attempt. */
	private static boolean aboutPreviousAttempt(OutboundMessage m) {
		return m.providerMessageId() != null && (m.status() == MessageStatus.PENDING || m.status() == MessageStatus.SENDING);
	}

	private void failed(OutboundMessage m, JsonNode error, String wamid, Instant at, Instant now) {
		if (rank(m.status()) >= 2 || certainFailure(m) || aboutPreviousAttempt(m) || m.status() == MessageStatus.CANCELLED
				|| m.status() == MessageStatus.BLOCKED) {
			return;
		}
		int code = error.path("code").asInt(-1);
		MetaErrorClassifier.Classified c = MetaErrorClassifier.classify(0, code);
		String errorCode = code == -1 ? "PROVIDER_REJECTED" : c.code().equals("PROVIDER_REJECTED") ? "META_" + code : c.code();
		if (repository.applyProviderStatus(m.id(), m.status(), MessageStatus.FAILED, wamid.isBlank() ? null : wamid, at, errorCode,
				c.detail(), now)) {
			repository.addHistory(m.id(), MessageStatus.FAILED.name(), "Meta informó un fallo de entrega (" + errorCode + ")", now);
			audit.record(AuditEventType.MESSAGE_FAILED, AuditOutcome.FAILURE, null, null, null,
					MessagingService.auditDetails(m.id(), m.kind(), m.appointmentId(), m.provider(), errorCode));
			// Meta accepted the message and only later said it could not deliver it: the staff must see it as "no contact".
			confirmationMessaging.messageUnreachable(m.id(), errorCode, now);
		}
	}

	/** A reply that is exactly a stop word withdraws WhatsApp consent. Any other text is ignored (no automated reading of free text). */
	private void inbound(JsonNode message, JsonNode contacts, Instant now) {
		String type = message.path("type").asString("");
		if ("button".equals(type)) {
			// Tap on a quick-reply button of a template: the answer to a confirmation request (never read from free text).
			replies.handle(message, senderPhone(message, contacts), now);
			return;
		}
		if (!"text".equals(type)) {
			return;
		}
		String word = normalize(message.path("text").path("body").asString(""));
		if (word.isEmpty() || !config.optOutKeywords().contains(word)) {
			return;
		}
		String from = senderPhone(message, contacts);
		if (from.isBlank()) {
			// Meta omits "from" when the user adopted a username and the number is unavailable (identify by from_user_id then).
			// We keep no business-scoped user id per patient, so this stop request cannot be matched: say so, never guess.
			log.warn("A WhatsApp stop request could not be matched to a patient: the notification has no phone number");
			return;
		}
		for (var patientId : patients.idsByPhone(from)) {
			privacy.recordOptOutFromPatient(patientId, "WHATSAPP", "WHATSAPP", "Baja solicitada por el paciente por WhatsApp.");
		}
	}

	/** {@code from}, or (only when absent) the digits-only {@code wa_id} of the contact that has the message's {@code from_user_id}. */
	private static String senderPhone(JsonNode message, JsonNode contacts) {
		String from = message.path("from").asString("");
		if (!from.isBlank()) {
			return from;
		}
		String userId = message.path("from_user_id").asString("");
		for (JsonNode contact : contacts) {
			String contactUser = contact.path("user_id").asString("");
			String waId = contact.path("wa_id").asString("");
			if (!userId.isBlank() && userId.equals(contactUser) && PHONE_DIGITS.matcher(waId).matches()) {
				return waId;
			}
		}
		return "";
	}

	static String normalize(String text) {
		String plain = Normalizer.normalize(text, Normalizer.Form.NFD).replaceAll("\\p{M}", "");
		return plain.toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9 ]", " ").trim().replaceAll("\\s+", " ");
	}

	/** The time Meta gave the event (entry.time, Unix seconds), or now when absent. Used so an old event never overwrites a newer one. */
	private static Instant eventTime(JsonNode entry, Instant now) {
		long seconds = entry.path("time").asLong(0);
		return seconds > 0 ? Instant.ofEpochSecond(seconds) : now;
	}

	private void templateUpdate(JsonNode value, Instant eventAt, Instant now) {
		Optional<UUID> id = repository.findTemplateId(value.path("message_template_name").asString(""),
				value.path("message_template_language").asString(""));
		if (id.isEmpty()) {
			return;
		}
		Optional<String> mapped = MetaTemplateStatus.map(value.path("event").asString(""));
		if (mapped.isEmpty()) {
			// ARCHIVED, UNARCHIVED, LOCKED, FLAGGED, LIMIT_EXCEEDED: documented event names whose effect on sending Meta's pages do not
			// state. Changing the status on a guess could block or allow a template wrongly; Meta itself rejects a send it does not
			// accept (132001 / 132015 / 132016 are permanent failures), and the manual sync restores the real status.
			log.info("A WhatsApp template event was received that does not change the approval status");
			return;
		}
		String reason = value.path("reason").asString("");
		String shortReason = reason.isBlank() || "NONE".equalsIgnoreCase(reason) ? null : reason.substring(0, Math.min(reason.length(), 300));
		repository.updateTemplateStatus(id.get(), mapped.get(), shortReason, now, eventAt);
	}

	/**
	 * A completed recategorisation carries previous_category and new_category. A notice (the change comes 24 hours later) carries
	 * correct_category and a timestamp instead and changes nothing yet: applying it early would show a category Meta has not set.
	 */
	private void categoryUpdate(JsonNode value, Instant eventAt, Instant now) {
		Optional<UUID> id = repository.findTemplateId(value.path("message_template_name").asString(""),
				value.path("message_template_language").asString(""));
		String category = value.path("new_category").asString("");
		if (id.isEmpty() || value.path("previous_category").asString("").isBlank() || !CATEGORIES.contains(category)) {
			return;
		}
		repository.updateTemplateCategory(id.get(), category, now, eventAt);
	}

	private void qualityUpdate(JsonNode value, Instant eventAt, Instant now) {
		Optional<UUID> id = repository.findTemplateId(value.path("message_template_name").asString(""),
				value.path("message_template_language").asString(""));
		String score = value.path("new_quality_score").asString("");
		if (id.isEmpty() || !QUALITY_SCORES.contains(score)) {
			return;
		}
		repository.updateTemplateQuality(id.get(), score, now, eventAt);
	}

	/** Visible for the status screen: how many webhook secrets are configured, never their values. */
	public Map<String, Boolean> secretsPresent() {
		return Map.of("appSecret", config.hasAppSecret(), "verifyToken", config.hasVerifyToken());
	}
}
