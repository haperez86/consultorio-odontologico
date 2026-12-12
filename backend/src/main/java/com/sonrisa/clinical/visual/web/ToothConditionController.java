package com.sonrisa.clinical.visual.web;

import java.util.List;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.sonrisa.clinical.visual.application.OdontogramService;
import com.sonrisa.clinical.visual.domain.ToothCondition;

/** Catalog of odontogram conditions (RF-024). The list is a proposal pending validation by the dentist. */
@RestController
@RequestMapping("/api/clinical/tooth-conditions")
class ToothConditionController {

	private final OdontogramService service;

	ToothConditionController(OdontogramService service) {
		this.service = service;
	}

	@GetMapping
	@PreAuthorize("hasAuthority('clinical:read')")
	List<ToothCondition> list() {
		return service.conditions();
	}
}
