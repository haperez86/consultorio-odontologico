package com.sonrisa.clinical.visual.web;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.sonrisa.clinical.visual.application.TimelineService;
import com.sonrisa.clinical.visual.domain.TimelineItem;
import com.sonrisa.identity.domain.SonrisaUserDetails;
import com.sonrisa.shared.web.PageResponse;

/** Chronological view of the clinical record. */
@RestController
@RequestMapping("/api/patients/{patientId}/clinical-record/timeline")
class TimelineController {

	private final TimelineService service;

	TimelineController(TimelineService service) {
		this.service = service;
	}

	@GetMapping
	@PreAuthorize("hasAuthority('clinical:read')")
	PageResponse<TimelineItem> timeline(@AuthenticationPrincipal SonrisaUserDetails actor,
			@PathVariable UUID patientId, @RequestParam(required = false) String types,
			@RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
		List<String> selected = types == null || types.isBlank() ? null
				: Arrays.stream(types.split(",")).map(t -> t.strip().toUpperCase(Locale.ROOT)).filter(t -> !t.isEmpty())
						.toList();
		return service.timeline(actor, patientId, selected, page, size);
	}
}
