package com.sonrisa.clinic.web;

import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.sonrisa.clinic.application.ClinicService;
import com.sonrisa.clinic.domain.Clinic;

/**
 * Public data for the login screen: the clinic brand (from the table) and the product brand (a constant).
 * Colors appear only when configured. Never exposes contact data or professionals.
 */
@RestController
@RequestMapping("/api/public/branding")
class BrandingController {

	private final ClinicService clinic;

	BrandingController(ClinicService clinic) {
		this.clinic = clinic;
	}

	@GetMapping
	Map<String, String> branding() {
		Clinic c = clinic.get();
		Map<String, String> branding = new LinkedHashMap<>();
		branding.put("clinicName", c.displayName());
		branding.put("productName", ClinicService.PRODUCT_NAME);
		if (c.primaryColor() != null) {
			branding.put("primaryColor", c.primaryColor());
		}
		if (c.accentColor() != null) {
			branding.put("accentColor", c.accentColor());
		}
		return branding;
	}
}
