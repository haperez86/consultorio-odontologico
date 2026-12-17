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

	private final MetaCloudConfig config;
	private final MessagingRepository repository;
	private final PatientService patients;
	private final PrivacyService privacy;
	private final AuditService audit;
	private final JsonMapper json;
	private final Clock clock;

	WhatsAppWebhookService(MetaCloudConfig config, MessagingRepository repository, PatientService patients,
			PrivacyService privacy, AuditService audit, JsonMapper json, Clock clock) {
		this.config = config;
		this.repository = repository;
		this.patients = patients;
		this.privacy = privacy;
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
							inbound(message);
						}
					}
					case "message_template_status_update" -> templateUpdate(value, now);
					default -> {
						// Other fields (account, quality, phone number updates) are not acted upon in this phase.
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
		if (repository.applyProviderStatus(m.id(), m.status(), target, wamid.isBlank() ? null : wamid, at, null, null, now)) {
			repository.addHistory(m.id(), target.name(), detail, now);
		}
	}

	private void failed(OutboundMessage m, JsonNode error, String wamid, Instant at, Instant now) {
		if (rank(m.status()) >= 2 || m.status() == MessageStatus.FAILED || m.status() == MessageStatus.DEAD
				|| m.status() == MessageStatus.CANCELLED || m.status() == MessageStatus.BLOCKED) {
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
		}
	}

	/** A reply that is exactly a stop word withdraws WhatsApp consent. Any other text is ignored (no automated reading of free text). */
	private void inbound(JsonNode message) {
		if (!"text".equals(message.path("type").asString(""))) {
			return;
		}
		String word = normalize(message.path("text").path("body").asString(""));
		if (word.isEmpty() || !config.optOutKeywords().contains(word)) {
			return;
		}
		String from = message.path("from").asString("");
		for (var patientId : patients.idsByPhone(from)) {
			privacy.recordOptOutFromPatient(patientId, "WHATSAPP", "WHATSAPP", "Baja solicitada por el paciente por WhatsApp.");
		}
	}

	static String normalize(String text) {
		String plain = Normalizer.normalize(text, Normalizer.Form.NFD).replaceAll("\\p{M}", "");
		return plain.toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9 ]", " ").trim().replaceAll("\\s+", " ");
	}

	private void templateUpdate(JsonNode value, Instant now) {
		String name = value.path("message_template_name").asString("");
		String language = value.path("message_template_language").asString("");
		Optional<String> mapped = MetaTemplateStatus.map(value.path("event").asString(""));
		if (name.isBlank() || mapped.isEmpty()) {
			return;
		}
		String reason = value.path("reason").asString("");
		String shortReason = reason.isBlank() || "NONE".equalsIgnoreCase(reason) ? null : reason.substring(0, Math.min(reason.length(), 300));
		if (!repository.updateTemplateStatus(name, language, mapped.get(), shortReason, now) && language.contains("_")) {
			repository.updateTemplateStatus(name, language.substring(0, language.indexOf('_')), mapped.get(), shortReason, now);
		}
	}

	/** Visible for the status screen: how many webhook secrets are configured, never their values. */
	public Map<String, Boolean> secretsPresent() {
		return Map.of("appSecret", config.hasAppSecret(), "verifyToken", config.hasVerifyToken());
	}
}
