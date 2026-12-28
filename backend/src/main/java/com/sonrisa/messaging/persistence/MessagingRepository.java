package com.sonrisa.messaging.persistence;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Time;
import java.sql.Types;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import com.sonrisa.messaging.domain.MessageKind;
import com.sonrisa.messaging.domain.MessageStatus;
import com.sonrisa.messaging.domain.MessageTemplate;
import com.sonrisa.messaging.domain.MessagingSettings;
import com.sonrisa.messaging.domain.MessagingSettings.NoResponseAction;
import com.sonrisa.messaging.domain.MessagingSettings.SimulationOutcome;
import com.sonrisa.messaging.domain.OutboundMessage;
import com.sonrisa.messaging.domain.ProviderKind;
import com.sonrisa.messaging.domain.StatusChange;
import com.sonrisa.messaging.domain.TemplateLanguage;
import com.sonrisa.messaging.domain.WhatsAppConnection;
import com.sonrisa.messaging.port.SendResult;

/** SQL access to the messaging tables (V27). Phone numbers are never read or written here. */
@Repository
public class MessagingRepository {

	private static final String MESSAGE_COLUMNS = """
			id, kind, appointment_id, patient_id, template_id, to_phone_masked, rendered_text, status, blocked_reason,
			dedupe_key, provider, provider_message_id, attempts, next_attempt_at, error_code, error_detail, scheduled_for,
			sent_at, delivered_at, read_at, created_at""";

	private final JdbcClient jdbc;

	MessagingRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	// ---- settings and connection ------------------------------------------------------------------

	public MessagingSettings settings() {
		return jdbc.sql("""
				SELECT notifications_enabled, notify_on_create, notify_on_cancel, notify_on_reschedule, reminders_enabled,
				       reminder_lead_minutes, send_window_start, send_window_end, simulation_outcome,
				       reminder_followup_lead_minutes, confirmation_window_minutes, no_response_action
				FROM messaging_setting WHERE id = 1""")
				.query((rs, n) -> {
					Time start = rs.getTime("send_window_start");
					Time end = rs.getTime("send_window_end");
					int lead = rs.getInt("reminder_lead_minutes");
					Integer leadMinutes = rs.wasNull() ? null : lead;
					int followup = rs.getInt("reminder_followup_lead_minutes");
					Integer followupMinutes = rs.wasNull() ? null : followup;
					int window = rs.getInt("confirmation_window_minutes");
					Integer windowMinutes = rs.wasNull() ? null : window;
					return new MessagingSettings(rs.getBoolean("notifications_enabled"), rs.getBoolean("notify_on_create"),
							rs.getBoolean("notify_on_cancel"), rs.getBoolean("notify_on_reschedule"),
							rs.getBoolean("reminders_enabled"), leadMinutes,
							start == null ? null : start.toLocalTime(), end == null ? null : end.toLocalTime(),
							SimulationOutcome.valueOf(rs.getString("simulation_outcome")), followupMinutes, windowMinutes,
							NoResponseAction.valueOf(rs.getString("no_response_action")));
				}).single();
	}

	public void updateSettings(MessagingSettings s, UUID actorId) {
		jdbc.sql("""
				UPDATE messaging_setting SET notifications_enabled = :enabled, notify_on_create = :create,
				       notify_on_cancel = :cancel, notify_on_reschedule = :resched, reminders_enabled = :reminders,
				       reminder_lead_minutes = :lead, send_window_start = :ws, send_window_end = :we,
				       simulation_outcome = :outcome, reminder_followup_lead_minutes = :followup,
				       confirmation_window_minutes = :window, no_response_action = :noResponse, updated_by = :actor,
				       updated_at = now()
				WHERE id = 1""")
				.param("enabled", s.notificationsEnabled())
				.param("create", s.notifyOnCreate())
				.param("cancel", s.notifyOnCancel())
				.param("resched", s.notifyOnReschedule())
				.param("reminders", s.remindersEnabled())
				.param("lead", s.reminderLeadMinutes(), Types.INTEGER)
				.param("ws", s.sendWindowStart() == null ? null : Time.valueOf(s.sendWindowStart()), Types.TIME)
				.param("we", s.sendWindowEnd() == null ? null : Time.valueOf(s.sendWindowEnd()), Types.TIME)
				.param("outcome", s.simulationOutcome().name())
				.param("followup", s.reminderFollowupLeadMinutes(), Types.INTEGER)
				.param("window", s.confirmationWindowMinutes(), Types.INTEGER)
				.param("noResponse", s.noResponseAction().name())
				.param("actor", actorId, Types.OTHER)
				.update();
	}

	public WhatsAppConnection connection() {
		return jdbc.sql("""
				SELECT provider, status, display_phone, display_name, waba_id, phone_number_id, quality_rating, last_checked_at
				FROM whatsapp_connection WHERE id = 1""")
				.query((rs, n) -> new WhatsAppConnection(ProviderKind.valueOf(rs.getString("provider")),
						rs.getString("status"), rs.getString("display_phone"), rs.getString("display_name"),
						rs.getString("waba_id"), rs.getString("phone_number_id"), rs.getString("quality_rating"),
						instant(rs, "last_checked_at")))
				.single();
	}

	public void updateConnection(ProviderKind provider, String status, String displayPhone, String displayName,
			String wabaId, String phoneNumberId, UUID actorId) {
		jdbc.sql("""
				UPDATE whatsapp_connection SET provider = :provider, status = :status, display_phone = :phone,
				       display_name = :name, waba_id = :waba, phone_number_id = :pnid, updated_by = :actor, updated_at = now()
				WHERE id = 1""")
				.param("provider", provider.name())
				.param("status", status)
				.param("phone", displayPhone, Types.VARCHAR)
				.param("name", displayName, Types.VARCHAR)
				.param("waba", wabaId, Types.VARCHAR)
				.param("pnid", phoneNumberId, Types.VARCHAR)
				.param("actor", actorId, Types.OTHER)
				.update();
	}

	// ---- templates --------------------------------------------------------------------------------

	public List<MessageTemplate> templates() {
		return jdbc.sql("""
				SELECT id, code, kind, meta_name, language, category, approval_status, body_preview, variables, active, quality_score, confirmation_buttons
				FROM message_template ORDER BY kind, language""").query(MessagingRepository::template).list();
	}

	public Optional<MessageTemplate> templateFor(MessageKind kind, String language) {
		return jdbc.sql("""
				SELECT id, code, kind, meta_name, language, category, approval_status, body_preview, variables, active, quality_score, confirmation_buttons
				FROM message_template WHERE kind = :kind AND language = :language""")
				.param("kind", kind.name()).param("language", language)
				.query(MessagingRepository::template).optional();
	}

	// ---- outbox -----------------------------------------------------------------------------------

	/** Idempotent insert: returns false (and writes nothing) when the dedupe key already exists. */
	public boolean insertMessage(UUID id, MessageKind kind, UUID appointmentId, UUID patientId, UUID templateId,
			String phoneMasked, String renderedText, MessageStatus status, String blockedReason, String dedupeKey,
			ProviderKind provider, Instant scheduledFor, UUID createdBy, Instant now) {
		int rows = jdbc.sql("""
				INSERT INTO message_outbox (id, kind, appointment_id, patient_id, template_id, to_phone_masked, rendered_text,
				                            status, blocked_reason, dedupe_key, provider, next_attempt_at, scheduled_for,
				                            created_by, created_at, updated_at)
				VALUES (:id, :kind, :appt, :patient, :tpl, :masked, :text, :status, :blocked, :dedupe, :provider, :sched,
				        :sched, :by, :now, :now)
				ON CONFLICT (dedupe_key) DO NOTHING""")
				.param("id", id)
				.param("kind", kind.name())
				.param("appt", appointmentId, Types.OTHER)
				.param("patient", patientId)
				.param("tpl", templateId, Types.OTHER)
				.param("masked", phoneMasked, Types.VARCHAR)
				.param("text", renderedText, Types.VARCHAR)
				.param("status", status.name())
				.param("blocked", blockedReason, Types.VARCHAR)
				.param("dedupe", dedupeKey)
				.param("provider", provider.name())
				.param("sched", utc(scheduledFor))
				.param("by", createdBy, Types.OTHER)
				.param("now", utc(now))
				.update();
		return rows == 1;
	}

	public Optional<OutboundMessage> find(UUID id) {
		return jdbc.sql("SELECT " + MESSAGE_COLUMNS + " FROM message_outbox WHERE id = :id").param("id", id)
				.query(MessagingRepository::message).optional();
	}

	public Optional<OutboundMessage> findByDedupeKey(String dedupeKey) {
		return jdbc.sql("SELECT " + MESSAGE_COLUMNS + " FROM message_outbox WHERE dedupe_key = :k").param("k", dedupeKey)
				.query(MessagingRepository::message).optional();
	}

	public List<OutboundMessage> list(MessageStatus status, UUID appointmentId, UUID patientId, int limit) {
		return jdbc.sql("SELECT " + MESSAGE_COLUMNS + """
				 FROM message_outbox
				WHERE (CAST(:status AS varchar) IS NULL OR status = :status)
				  AND (CAST(:appt AS uuid) IS NULL OR appointment_id = :appt)
				  AND (CAST(:patient AS uuid) IS NULL OR patient_id = :patient)
				ORDER BY seq DESC LIMIT :limit""")
				.param("status", status == null ? null : status.name(), Types.VARCHAR)
				.param("appt", appointmentId, Types.OTHER)
				.param("patient", patientId, Types.OTHER)
				.param("limit", limit)
				.query(MessagingRepository::message).list();
	}

	public List<UUID> dueIds(Instant now, int limit) {
		return jdbc.sql("""
				SELECT id FROM message_outbox WHERE status = 'PENDING' AND next_attempt_at <= :now
				ORDER BY seq LIMIT :limit""")
				.param("now", utc(now)).param("limit", limit).query(UUID.class).list();
	}

	/**
	 * Atomically takes a message for sending. Zero rows means another worker already took it (no double processing). Records
	 * the provider that is really going to send it, which may not be the one selected when the message was queued, and the real
	 * time of the claim: a batch can take longer than the time after which a message is considered interrupted.
	 */
	public boolean claim(UUID id, ProviderKind provider, Instant dueAt, Instant claimedAt) {
		return jdbc.sql("""
				UPDATE message_outbox SET status = 'SENDING', attempts = attempts + 1, provider = :provider, updated_at = :claimed
				WHERE id = :id AND status = 'PENDING' AND next_attempt_at <= :due""")
				.param("id", id).param("provider", provider.name()).param("claimed", utc(claimedAt)).param("due", utc(dueAt))
				.update() == 1;
	}

	/** Simulated messages left in SENDING by a crashed worker go back to PENDING: nothing real can be duplicated. */
	public List<UUID> releaseStuckSimulated(Instant olderThan, Instant now) {
		return jdbc.sql("""
				UPDATE message_outbox SET status = 'PENDING', updated_at = :now
				WHERE status = 'SENDING' AND provider = 'SIMULATED' AND updated_at < :older RETURNING id""")
				.param("older", utc(olderThan)).param("now", utc(now)).query(UUID.class).list();
	}

	/**
	 * Messages a crashed worker left in SENDING with a real provider. Nobody knows whether the provider accepted them, so they
	 * end as FAILED with an uncertain outcome: only an administrator may send them again.
	 */
	public List<UUID> failStuckAsUnknown(Instant olderThan, String errorDetail, Instant now) {
		return jdbc.sql("""
				UPDATE message_outbox SET status = 'FAILED', error_code = :code, error_detail = :detail, updated_at = :now
				WHERE status = 'SENDING' AND provider <> 'SIMULATED' AND updated_at < :older RETURNING id""")
				.param("code", SendResult.OUTCOME_UNKNOWN).param("detail", errorDetail)
				.param("older", utc(olderThan)).param("now", utc(now)).query(UUID.class).list();
	}

	/**
	 * Records the provider's answer to the current attempt. False when the message is no longer being sent (somebody else already
	 * decided its state), except for an uncertain outcome, which the real answer resolves.
	 */
	public boolean recordSendResult(UUID id, MessageStatus status, String providerMessageId, Instant sentAt,
			Instant deliveredAt, Instant nextAttemptAt, String errorCode, String errorDetail, Instant now) {
		return jdbc.sql("""
				UPDATE message_outbox SET status = :status, provider_message_id = COALESCE(:pmid, provider_message_id),
				       sent_at = COALESCE(:sentAt, sent_at), delivered_at = COALESCE(:deliveredAt, delivered_at),
				       next_attempt_at = COALESCE(:next, next_attempt_at), error_code = :ecode, error_detail = :edetail,
				       updated_at = :now
				WHERE id = :id AND (status = 'SENDING' OR (status = 'FAILED' AND error_code = :unknown))""")
				.param("id", id)
				.param("unknown", SendResult.OUTCOME_UNKNOWN)
				.param("status", status.name())
				.param("pmid", providerMessageId, Types.VARCHAR)
				.param("sentAt", sentAt == null ? null : utc(sentAt), Types.TIMESTAMP_WITH_TIMEZONE)
				.param("deliveredAt", deliveredAt == null ? null : utc(deliveredAt), Types.TIMESTAMP_WITH_TIMEZONE)
				.param("next", nextAttemptAt == null ? null : utc(nextAttemptAt), Types.TIMESTAMP_WITH_TIMEZONE)
				.param("ecode", errorCode, Types.VARCHAR)
				.param("edetail", errorDetail, Types.VARCHAR)
				.param("now", utc(now))
				.update() == 1;
	}

	/** Moves a message to a terminal or waiting state without provider data (blocked, cancelled, manual retry). */
	public boolean setStatus(UUID id, MessageStatus from, MessageStatus to, String blockedReason, Instant nextAttemptAt,
			boolean resetAttempts, Instant now) {
		return jdbc.sql("""
				UPDATE message_outbox SET status = :to, blocked_reason = :blocked,
				       next_attempt_at = COALESCE(:next, next_attempt_at),
				       attempts = CASE WHEN :reset THEN 0 ELSE attempts END,
				       error_code = CASE WHEN :reset THEN NULL ELSE error_code END,
				       error_detail = CASE WHEN :reset THEN NULL ELSE error_detail END, updated_at = :now
				WHERE id = :id AND status = :from""")
				.param("id", id).param("from", from.name()).param("to", to.name())
				.param("blocked", blockedReason, Types.VARCHAR)
				.param("next", nextAttemptAt == null ? null : utc(nextAttemptAt), Types.TIMESTAMP_WITH_TIMEZONE)
				.param("reset", resetAttempts)
				.param("now", utc(now)).update() == 1;
	}

	/** Pending (not yet sent) messages of an appointment that no longer applies. */
	public List<UUID> cancelPendingOfAppointment(UUID appointmentId, Instant now) {
		return jdbc.sql("""
				UPDATE message_outbox SET status = 'CANCELLED', updated_at = :now
				WHERE appointment_id = :appt AND status = 'PENDING' AND kind IN ('REMINDER', 'CREATED_NOTICE', 'RESCHEDULED_NOTICE')
				RETURNING id""")
				.param("appt", appointmentId).param("now", utc(now)).query(UUID.class).list();
	}


	// ---- provider notifications (webhooks) ----------------------------------------------------------

	public Optional<OutboundMessage> findByProviderMessageId(String providerMessageId) {
		return jdbc.sql("SELECT " + MESSAGE_COLUMNS + " FROM message_outbox WHERE provider_message_id = :p")
				.param("p", providerMessageId).query(MessagingRepository::message).optional();
	}

	/**
	 * Applies a provider status only when the row is still in {@code from} (optimistic guard), so concurrent or repeated
	 * notifications change a message at most once. Returns false when nothing changed.
	 */
	public boolean applyProviderStatus(UUID id, MessageStatus from, MessageStatus to, String providerMessageId, Instant at,
			String errorCode, String errorDetail, Instant now) {
		return jdbc.sql("""
				UPDATE message_outbox SET status = :to,
				       provider_message_id = COALESCE(provider_message_id, :pmid),
				       sent_at = CASE WHEN :to IN ('SENT', 'DELIVERED', 'READ') THEN COALESCE(sent_at, :at) ELSE sent_at END,
				       delivered_at = CASE WHEN :to IN ('DELIVERED', 'READ') THEN COALESCE(delivered_at, :at) ELSE delivered_at END,
				       read_at = CASE WHEN :to = 'READ' THEN COALESCE(read_at, :at) ELSE read_at END,
				       error_code = :ecode, error_detail = :edetail, updated_at = :now
				WHERE id = :id AND status = :from""")
				.param("id", id).param("from", from.name()).param("to", to.name())
				.param("pmid", providerMessageId, Types.VARCHAR).param("at", utc(at))
				.param("ecode", errorCode, Types.VARCHAR).param("edetail", errorDetail, Types.VARCHAR)
				.param("now", utc(now)).update() == 1;
	}

	/** Records the template approval Meta reported. Returns false when no template matches the name and language. */
	/** The template Meta means, whichever way it spells the language (es_CO / es-CO / es). */
	public Optional<UUID> findTemplateId(String metaName, String language) {
		for (String candidate : TemplateLanguage.candidates(language)) {
			Optional<UUID> id = jdbc.sql("SELECT id FROM message_template WHERE meta_name = :name AND language = :lang")
					.param("name", metaName).param("lang", candidate).query(UUID.class).optional();
			if (id.isPresent()) {
				return id;
			}
		}
		return Optional.empty();
	}

	/**
	 * Each of the three template updates keeps the time of the Meta event it applied; an older event that arrives late
	 * (webhooks are unordered) changes nothing. {@code eventAt} is the event's own time, or the sync time for a manual sync.
	 */
	public boolean updateTemplateStatus(UUID id, String approvalStatus, String reason, Instant now, Instant eventAt) {
		return jdbc.sql("""
				UPDATE message_template SET approval_status = :status, status_reason = :reason, status_synced_at = :now,
				       status_event_at = :at, updated_at = :now
				WHERE id = :id AND (status_event_at IS NULL OR status_event_at <= :at)""")
				.param("status", approvalStatus).param("reason", reason, Types.VARCHAR).param("now", utc(now))
				.param("at", utc(eventAt)).param("id", id).update() == 1;
	}

	public boolean updateTemplateCategory(UUID id, String category, Instant now, Instant eventAt) {
		return jdbc.sql("""
				UPDATE message_template SET category = :category, category_event_at = :at, updated_at = :now
				WHERE id = :id AND (category_event_at IS NULL OR category_event_at <= :at)""")
				.param("category", category).param("now", utc(now)).param("at", utc(eventAt)).param("id", id).update() == 1;
	}

	public boolean updateTemplateQuality(UUID id, String qualityScore, Instant now, Instant eventAt) {
		return jdbc.sql("""
				UPDATE message_template SET quality_score = :score, quality_event_at = :at, updated_at = :now
				WHERE id = :id AND (quality_event_at IS NULL OR quality_event_at <= :at)""")
				.param("score", qualityScore).param("now", utc(now)).param("at", utc(eventAt)).param("id", id).update() == 1;
	}

	public void updateConnectionCheck(String status, String displayPhone, String displayName, String qualityRating, Instant now) {
		jdbc.sql("""
				UPDATE whatsapp_connection SET status = :status,
				       display_phone = COALESCE(NULLIF(:phone, ''), display_phone),
				       display_name = COALESCE(NULLIF(:name, ''), display_name),
				       quality_rating = NULLIF(:quality, ''), last_checked_at = :now, updated_at = :now
				WHERE id = 1""")
				.param("status", status).param("phone", displayPhone, Types.VARCHAR).param("name", displayName, Types.VARCHAR)
				.param("quality", qualityRating, Types.VARCHAR).param("now", utc(now)).update();
	}

	// ---- confirmation link (V30) -------------------------------------------------------------------

	public void linkConfirmation(UUID outboxId, UUID confirmationId) {
		jdbc.sql("UPDATE message_outbox SET confirmation_id = :c WHERE id = :id AND confirmation_id IS NULL")
				.param("c", confirmationId).param("id", outboxId).update();
	}

	public Optional<UUID> confirmationIdOf(UUID outboxId) {
		return jdbc.sql("SELECT confirmation_id FROM message_outbox WHERE id = :id AND confirmation_id IS NOT NULL")
				.param("id", outboxId).query(UUID.class).optional();
	}

	/** Whether {@code wamid} is the id Meta gave to a message of this confirmation request (the reply's {@code context.id}). */
	public boolean belongsToConfirmation(UUID confirmationId, String wamid) {
		return jdbc.sql("SELECT count(*) FROM message_outbox WHERE confirmation_id = :c AND provider_message_id = :w")
				.param("c", confirmationId).param("w", wamid).query(Long.class).single() > 0;
	}

	/**
	 * Whether another message of the request is on its way, was accepted or delivered, or has an uncertain outcome: then the
	 * patient is, or may be, reachable and the request cannot be declared SIN_CONTACTO. Having a Meta id is not enough: Meta
	 * may have reported afterwards that the message could not be delivered.
	 */
	public boolean hasOtherLiveMessage(UUID confirmationId, UUID exceptMessageId) {
		return jdbc.sql("""
				SELECT count(*) FROM message_outbox
				WHERE confirmation_id = :c AND id <> :m
				  AND (status IN ('PENDING', 'SENDING', 'SENT', 'DELIVERED', 'READ')
				       OR (status = 'FAILED' AND error_code = :unknown))""")
				.param("c", confirmationId).param("m", exceptMessageId).param("unknown", SendResult.OUTCOME_UNKNOWN).query(Long.class).single() > 0;
	}

	// ---- history ----------------------------------------------------------------------------------

	public void addHistory(UUID outboxId, String status, String detail, Instant now) {
		jdbc.sql("""
				INSERT INTO message_status_history (id, outbox_id, status, detail, created_at)
				VALUES (:id, :outbox, :status, :detail, :now)""")
				.param("id", UUID.randomUUID()).param("outbox", outboxId).param("status", status)
				.param("detail", detail, Types.VARCHAR).param("now", utc(now)).update();
	}

	public List<StatusChange> history(UUID outboxId) {
		return jdbc.sql("SELECT status, detail, created_at FROM message_status_history WHERE outbox_id = :id ORDER BY seq")
				.param("id", outboxId)
				.query((rs, n) -> new StatusChange(rs.getString("status"), rs.getString("detail"), instant(rs, "created_at")))
				.list();
	}

	// ---- mapping ----------------------------------------------------------------------------------

	private static MessageTemplate template(ResultSet rs, int n) throws SQLException {
		return new MessageTemplate(rs.getObject("id", UUID.class), rs.getString("code"),
				MessageKind.valueOf(rs.getString("kind")), rs.getString("meta_name"), rs.getString("language"),
				rs.getString("category"), rs.getString("approval_status"), rs.getString("body_preview"),
				Arrays.asList(rs.getString("variables").split(",")), rs.getBoolean("active"), rs.getString("quality_score"),
				rs.getBoolean("confirmation_buttons"));
	}

	private static OutboundMessage message(ResultSet rs, int n) throws SQLException {
		return new OutboundMessage(rs.getObject("id", UUID.class), MessageKind.valueOf(rs.getString("kind")),
				rs.getObject("appointment_id", UUID.class), rs.getObject("patient_id", UUID.class),
				rs.getObject("template_id", UUID.class), rs.getString("to_phone_masked"), rs.getString("rendered_text"),
				MessageStatus.valueOf(rs.getString("status")), rs.getString("blocked_reason"), rs.getString("dedupe_key"),
				ProviderKind.valueOf(rs.getString("provider")), rs.getString("provider_message_id"), rs.getInt("attempts"),
				instant(rs, "next_attempt_at"), rs.getString("error_code"), rs.getString("error_detail"),
				instant(rs, "scheduled_for"), instant(rs, "sent_at"), instant(rs, "delivered_at"), instant(rs, "read_at"),
				instant(rs, "created_at"));
	}

	private static Instant instant(ResultSet rs, String column) throws SQLException {
		OffsetDateTime value = rs.getObject(column, OffsetDateTime.class);
		return value == null ? null : value.toInstant();
	}

	private static OffsetDateTime utc(Instant instant) {
		return instant.atOffset(ZoneOffset.UTC);
	}
}
