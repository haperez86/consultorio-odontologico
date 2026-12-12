package com.sonrisa.clinical.visual.application;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.sonrisa.audit.domain.AuditEventType;
import com.sonrisa.clinical.application.ClinicalGateway;
import com.sonrisa.clinical.application.ClinicalGateway.RecordRef;
import com.sonrisa.clinical.visual.domain.TimelineItem;
import com.sonrisa.clinical.visual.persistence.TimelineRepository;
import com.sonrisa.identity.domain.SonrisaUserDetails;
import com.sonrisa.shared.web.ApiException;
import com.sonrisa.shared.web.PageResponse;

/** Chronological view of a clinical record (S9). Titles are generic: no free clinical text. */
@Service
public class TimelineService {

	static final int MAX_SIZE = 50;

	private final ClinicalGateway gateway;
	private final TimelineRepository repository;

	TimelineService(ClinicalGateway gateway, TimelineRepository repository) {
		this.gateway = gateway;
		this.repository = repository;
	}

	/** @param types entry types to include; {@code null} or empty means all */
	@Transactional
	public PageResponse<TimelineItem> timeline(SonrisaUserDetails actor, UUID patientId, List<String> types, int page,
			int size) {
		RecordRef record = gateway.requireRecord(patientId);
		List<String> selected = types == null || types.isEmpty() ? TimelineRepository.TYPES : types;
		for (String type : selected) {
			if (!TimelineRepository.TYPES.contains(type)) {
				throw new ApiException(HttpStatus.BAD_REQUEST, "El tipo de entrada «" + type + "» no es válido.");
			}
		}
		if (page < 0 || size < 1 || size > MAX_SIZE) {
			throw new ApiException(HttpStatus.BAD_REQUEST,
					"La página debe ser 0 o mayor y el tamaño debe estar entre 1 y " + MAX_SIZE + ".");
		}
		long total = repository.count(record.id(), selected);
		List<TimelineItem> items = repository.page(record.id(), selected, size, (long) page * size);
		gateway.audit(AuditEventType.CLINICAL_RECORD_VIEWED, actor, patientId, Map.of("area", "timeline"));
		return PageResponse.of(items, page, size, total);
	}
}
