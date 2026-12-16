package com.sonrisa.catalog.web;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.sonrisa.catalog.application.TariffService;
import com.sonrisa.catalog.application.TariffService.PriceView;
import com.sonrisa.catalog.application.TariffService.ProposeCommand;
import com.sonrisa.identity.domain.SonrisaUserDetails;

/** Tariff history of a service (RF-086, RF-088). Money travels as a decimal string. */
@RestController
@RequestMapping("/api/services/{serviceId}/prices")
class TariffController {

	private final TariffService tariffs;

	TariffController(TariffService tariffs) {
		this.tariffs = tariffs;
	}

	record ProposeRequest(String priceType, String amount, LocalDate validFrom, String reason, Boolean validate) {
	}

	record RejectRequest(String reason) {
	}

	@GetMapping
	@PreAuthorize("hasAuthority('finance:read')")
	List<PriceView> history(@PathVariable UUID serviceId) {
		return tariffs.history(serviceId);
	}

	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	@PreAuthorize("hasAnyAuthority('finance:tariff:propose', 'finance:tariff:validate')")
	PriceView propose(@AuthenticationPrincipal SonrisaUserDetails actor, @PathVariable UUID serviceId, @RequestBody ProposeRequest body) {
		return tariffs.propose(actor, serviceId, new ProposeCommand(body.priceType(), body.amount(), body.validFrom(), body.reason(),
				Boolean.TRUE.equals(body.validate())));
	}

	@PostMapping("/{priceId}/validate")
	@PreAuthorize("hasAuthority('finance:tariff:validate')")
	PriceView validate(@AuthenticationPrincipal SonrisaUserDetails actor, @PathVariable UUID serviceId, @PathVariable UUID priceId) {
		return tariffs.validate(actor, serviceId, priceId);
	}

	@PostMapping("/{priceId}/reject")
	@PreAuthorize("hasAuthority('finance:tariff:validate')")
	PriceView reject(@AuthenticationPrincipal SonrisaUserDetails actor, @PathVariable UUID serviceId, @PathVariable UUID priceId,
			@RequestBody RejectRequest body) {
		return tariffs.reject(actor, serviceId, priceId, body.reason());
	}
}
