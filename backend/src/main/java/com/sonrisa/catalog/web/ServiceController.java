package com.sonrisa.catalog.web;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.sonrisa.catalog.application.CatalogService;
import com.sonrisa.catalog.application.TariffService;
import com.sonrisa.catalog.application.TariffService.CurrentPrice;
import com.sonrisa.catalog.application.TariffService.ServiceFinance;
import com.sonrisa.catalog.domain.ServiceEntry;
import com.sonrisa.identity.domain.SonrisaUserDetails;
import com.sonrisa.shared.web.PlainText;

/** Service catalog (RF-005). The reference price is only returned to users who can manage the catalog. */
@RestController
@RequestMapping("/api/services")
class ServiceController {

	private static final String MANAGE = "service:manage";

	private final CatalogService service;
	private final TariffService tariffs;

	ServiceController(CatalogService service, TariffService tariffs) {
		this.service = service;
		this.tariffs = tariffs;
	}

	/** Classification of a service (finance extension of the catalog): optional category code and optional parent service. */
	record ClassificationRequest(String categoryCode, UUID parentServiceId) {
	}

	record ServiceRequest(
			@NotBlank(message = "El nombre del servicio es obligatorio.") @PlainText
			@Size(max = 120, message = "El nombre del servicio admite hasta 120 caracteres.") String name,
			@PlainText(allowLineBreaks = true)
			@Size(max = 500, message = "La descripción admite hasta 500 caracteres.") String description,
			@PlainText @Size(max = 60, message = "La categoría admite hasta 60 caracteres.") String category,
			@Min(value = 5, message = "La duración sugerida debe estar entre 5 y 480 minutos.")
			@Max(value = 480, message = "La duración sugerida debe estar entre 5 y 480 minutos.")
			Integer suggestedDurationMinutes,
			@Pattern(regexp = "^(FIXED|FROM|PER_UNIT|PER_SESSION|VARIABLE)?$",
					message = "El tipo de precio no es válido.") String priceType,
			@DecimalMin(value = "0.00", message = "El precio de referencia no puede ser negativo.")
			@Digits(integer = 10, fraction = 2, message = "El precio de referencia admite hasta 10 enteros y 2 decimales.")
			BigDecimal referencePrice) {
	}

	record ServiceResponse(UUID id, String name, String description, String category,
			Integer suggestedDurationMinutes, String priceType, BigDecimal referencePrice, boolean active,
			Instant createdAt, Instant updatedAt, CurrentPrice currentPrice, Integer pendingPrices, UUID parentServiceId,
			String categoryCode) {

		/** {@code finance} adds the classification; the prices of the tariff only travel to users who may see them. */
		static ServiceResponse of(ServiceEntry s, boolean canSeePrice, ServiceFinance finance, boolean canSeeFinance) {
			return new ServiceResponse(s.id(), s.name(), s.description(), s.category(), s.suggestedDurationMinutes(),
					s.priceType(), canSeePrice ? s.referencePrice() : null, s.active(), s.createdAt(),
					s.updatedAt(), canSeeFinance && finance != null ? finance.currentPrice() : null,
					canSeeFinance && finance != null ? finance.pendingPrices() : null,
					finance == null ? null : finance.parentServiceId(), finance == null ? null : finance.categoryCode());
		}
	}

	@GetMapping
	@PreAuthorize("hasAuthority('service:read')")
	List<ServiceResponse> list(@AuthenticationPrincipal SonrisaUserDetails actor,
			@RequestParam(required = false) Boolean active) {
		boolean price = canSeePrice(actor);
		boolean finance = canSeeFinance(actor);
		List<ServiceEntry> entries = service.list(active);
		var overview = tariffs.overview(entries.stream().map(ServiceEntry::id).toList(), finance);
		return entries.stream().map(s -> ServiceResponse.of(s, price, overview.get(s.id()), finance)).toList();
	}

	@GetMapping("/{id}")
	@PreAuthorize("hasAuthority('service:read')")
	ServiceResponse get(@AuthenticationPrincipal SonrisaUserDetails actor, @PathVariable UUID id) {
		return response(actor, service.get(id));
	}

	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	@PreAuthorize("hasAuthority('service:manage')")
	ServiceResponse create(@AuthenticationPrincipal SonrisaUserDetails actor, @Valid @RequestBody ServiceRequest body) {
		return response(actor, service.create(actor, toDomain(body)));
	}

	@PutMapping("/{id}")
	@PreAuthorize("hasAuthority('service:manage')")
	ServiceResponse update(@AuthenticationPrincipal SonrisaUserDetails actor, @PathVariable UUID id,
			@Valid @RequestBody ServiceRequest body) {
		return response(actor, service.update(actor, id, toDomain(body)));
	}

	@PutMapping("/{id}/classification")
	@PreAuthorize("hasAuthority('service:manage')")
	ServiceResponse classify(@AuthenticationPrincipal SonrisaUserDetails actor, @PathVariable UUID id,
			@RequestBody ClassificationRequest body) {
		tariffs.classify(actor, id, body.categoryCode(), body.parentServiceId());
		return response(actor, service.get(id));
	}

	@PostMapping("/{id}/deactivate")
	@PreAuthorize("hasAuthority('service:manage')")
	ServiceResponse deactivate(@AuthenticationPrincipal SonrisaUserDetails actor, @PathVariable UUID id) {
		return response(actor, service.setActive(actor, id, false));
	}

	@PostMapping("/{id}/activate")
	@PreAuthorize("hasAuthority('service:manage')")
	ServiceResponse activate(@AuthenticationPrincipal SonrisaUserDetails actor, @PathVariable UUID id) {
		return response(actor, service.setActive(actor, id, true));
	}

	private ServiceResponse response(SonrisaUserDetails actor, ServiceEntry entry) {
		boolean finance = canSeeFinance(actor);
		return ServiceResponse.of(entry, canSeePrice(actor), tariffs.overview(List.of(entry.id()), finance).get(entry.id()), finance);
	}

	private static boolean canSeeFinance(SonrisaUserDetails actor) {
		return actor.permissions().contains(MANAGE) || actor.permissions().contains("finance:read");
	}

	private static boolean canSeePrice(SonrisaUserDetails actor) {
		return actor.permissions().contains(MANAGE);
	}

	private static ServiceEntry toDomain(ServiceRequest body) {
		return new ServiceEntry(null, body.name().strip().replaceAll("\\s+", " "), blankToNull(body.description()),
				blankToNull(body.category()), body.suggestedDurationMinutes(), blankToNull(body.priceType()),
				body.referencePrice(), true, null, null);
	}

	private static String blankToNull(String value) {
		return value == null || value.isBlank() ? null : value.strip();
	}
}
