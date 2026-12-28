package com.sonrisa.clinical.visual.domain;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Read models of treatment plans (RF-027). */
public final class TreatmentPlan {

	public static final List<String> STATUSES = List.of("PROPUESTO", "EN_CURSO", "COMPLETADO", "CANCELADO");

	private TreatmentPlan() {
	}

	public static boolean closed(String status) {
		return "COMPLETADO".equals(status) || "CANCELADO".equals(status);
	}

	public record ItemCounts(int total, int pending, int inProgress, int done, int cancelled) {
	}

	public record PlanSummary(UUID id, String title, String status, Instant createdAt, Author author,
			ItemCounts itemCounts) {
	}

	public record PlanItem(UUID id, int seq, String description, UUID serviceId, String serviceName,
			Integer toothCode, String surface, int plannedSessions, int doneSessions, String status, int version, String anatomicalArea) {

		public PlanItem withServiceName(String name) {
			return new PlanItem(id, seq, description, serviceId, name, toothCode, surface, plannedSessions,
					doneSessions, status, version, anatomicalArea);
		}
	}

	public record PlanEvent(String eventType, UUID itemId, String fromStatus, String toStatus, UUID encounterId,
			Instant occurredAt, Author actor, String reason) {
	}

	public record PlanDetail(UUID id, String title, String status, Instant createdAt, Author author,
			ItemCounts itemCounts, String objective, String alternatives, String risks, int version,
			List<PlanItem> items, List<PlanEvent> events, String justification, Instant acceptedAt, Author acceptedBy) {
	}

	/** Plan header as stored. */
	public record PlanRow(UUID id, String title, String objective, String alternatives, String risks, String status,
			int version, Instant createdAt, Author author, String justification, Instant acceptedAt, Author acceptedBy) {
	}
}
