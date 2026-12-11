package com.sonrisa.audit.application;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import tools.jackson.databind.json.JsonMapper;

import com.sonrisa.audit.domain.AuditEvent;
import com.sonrisa.audit.domain.AuditEventType;
import com.sonrisa.audit.domain.AuditOutcome;
import com.sonrisa.audit.persistence.AuditRepository;
import com.sonrisa.audit.persistence.AuditRepository.Filter;

/**
 * Public interface of the audit module.
 *
 * <p>{@link #record} joins the transaction of the sensitive action (it requires one), so a failed audit
 * write rolls the action back. Details must never contain passwords, tokens or clinical data.
 */
@Service
public class AuditService {

	private static final int MAX_USER_AGENT = 255;
	private static final int MAX_EMAIL = 254;

	private final AuditRepository repository;
	private final JsonMapper jsonMapper;

	AuditService(AuditRepository repository, JsonMapper jsonMapper) {
		this.repository = repository;
		this.jsonMapper = jsonMapper;
	}

	@Transactional(propagation = Propagation.MANDATORY)
	public void record(AuditEventType type, AuditOutcome outcome, UUID actorUserId, String actorEmail,
			UUID targetUserId, Map<String, ?> details) {
		String ip = null;
		String userAgent = null;
		RequestAttributes attributes = RequestContextHolder.getRequestAttributes();
		if (attributes instanceof ServletRequestAttributes servlet) {
			ip = servlet.getRequest().getRemoteAddr();
			userAgent = truncate(servlet.getRequest().getHeader("User-Agent"), MAX_USER_AGENT);
		}
		Map<String, Object> safeDetails = details == null ? Map.of() : new LinkedHashMap<>(details);
		repository.insert(type.name(), outcome.name(), actorUserId, truncate(actorEmail, MAX_EMAIL),
				targetUserId, ip, userAgent, jsonMapper.writeValueAsString(safeDetails));
	}

	@Transactional(readOnly = true)
	public Page<AuditEvent> search(Filter filter, int page, int size) {
		int safeSize = Math.min(Math.max(size, 1), 100);
		int safePage = Math.max(page, 0);
		long total = repository.count(filter);
		List<AuditEvent> items = repository.search(filter, safeSize, (long) safePage * safeSize);
		int totalPages = (int) ((total + safeSize - 1) / safeSize);
		return new Page<>(items, safePage, safeSize, total, totalPages);
	}

	private static String truncate(String value, int max) {
		if (value == null) {
			return null;
		}
		return value.length() <= max ? value : value.substring(0, max);
	}

	public record Page<T>(List<T> items, int page, int size, long totalElements, int totalPages) {
	}
}
