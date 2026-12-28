package com.sonrisa.audit.web;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.sonrisa.audit.application.AuditService;
import com.sonrisa.audit.domain.AuditEvent;
import com.sonrisa.audit.domain.AuditEventType;
import com.sonrisa.audit.persistence.AuditRepository.Filter;
import com.sonrisa.shared.web.ApiException;

@RestController
@RequestMapping("/api/admin/audit-events")
class AuditEventController {

	private final AuditService auditService;

	AuditEventController(AuditService auditService) {
		this.auditService = auditService;
	}

	@GetMapping
	@PreAuthorize("hasAuthority('audit:read')")
	PageResponse list(
			@RequestParam(required = false) String eventType,
			@RequestParam(required = false) String actor,
			@RequestParam(required = false) Instant from,
			@RequestParam(required = false) Instant to,
			@RequestParam(defaultValue = "0") int page,
			@RequestParam(defaultValue = "20") int size) {
		String type = null;
		if (eventType != null && !eventType.isBlank()) {
			try {
				type = AuditEventType.valueOf(eventType.trim().toUpperCase()).name();
			}
			catch (IllegalArgumentException ex) {
				throw new ApiException(HttpStatus.BAD_REQUEST, "El tipo de evento no es válido.");
			}
		}
		AuditService.Page<AuditEvent> result = auditService.search(new Filter(type, actor, from, to), page, size);
		return new PageResponse(result.items().stream().map(AuditEventView::from).toList(),
				result.page(), result.size(), result.totalElements(), result.totalPages());
	}

	/** Without the stored details: they carry patient identifiers and free-text reasons that the screen has no use for. */
	record AuditEventView(long id, Instant occurredAt, String eventType, String outcome, UUID actorUserId,
			String actorEmail, UUID targetUserId, String ipAddress) {

		static AuditEventView from(AuditEvent e) {
			return new AuditEventView(e.id(), e.occurredAt(), e.eventType(), e.outcome(), e.actorUserId(),
					e.actorEmail(), e.targetUserId(), e.ipAddress());
		}
	}

	record PageResponse(List<AuditEventView> items, int page, int size, long totalElements, int totalPages) {
	}
}
