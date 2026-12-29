package com.sonrisa.clinic.application;

import java.time.Clock;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.sonrisa.audit.application.AuditService;
import com.sonrisa.audit.domain.AuditEventType;
import com.sonrisa.audit.domain.AuditOutcome;
import com.sonrisa.clinic.domain.Clinic;
import com.sonrisa.clinic.domain.OpeningRange;
import com.sonrisa.clinic.domain.Professional;
import com.sonrisa.clinic.persistence.ClinicRepository;
import com.sonrisa.identity.domain.SonrisaUserDetails;
import com.sonrisa.shared.web.ApiException;

/**
 * Clinic configuration (RF-004). The clinic brand comes from the table; the product brand is a constant.
 * Every change is audited in the same transaction, recording field names only (never values).
 */
@Service
public class ClinicService {

	public static final String PRODUCT_NAME = "Sonrisa";

	private final ClinicRepository repository;
	private final AuditService audit;
	private final Clock clock;

	ClinicService(ClinicRepository repository, AuditService audit, Clock clock) {
		this.repository = repository;
		this.audit = audit;
		this.clock = clock;
	}

	/** The calendar day at the clinic. The server runs in UTC, so {@code LocalDate.now()} is wrong in the evening. */
	@Transactional(readOnly = true)
	public java.time.LocalDate today() {
		return java.time.LocalDate.now(clock.withZone(zone()));
	}

	@Transactional(readOnly = true)
	public Clinic get() {
		return repository.find().orElseThrow(() -> new IllegalStateException("Clinic row is missing"));
	}

	/** Zone used to interpret "today" and to present instants; never null. */
	@Transactional(readOnly = true)
	public java.time.ZoneId zone() {
		return java.time.ZoneId.of(get().timezone());
	}

	@Transactional
	public Clinic update(SonrisaUserDetails actor, Clinic requested) {
		Clinic before = get();
		String timezone = requested.timezone() == null ? before.timezone() : requested.timezone();
		try {
			java.time.ZoneId.of(timezone);
		}
		catch (java.time.DateTimeException ex) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "La zona horaria no es válida.");
		}
		requested = new Clinic(requested.displayName(), requested.legalName(), requested.tagline(),
				requested.phone(), requested.email(), requested.address(), requested.city(),
				requested.primaryColor(), requested.accentColor(), timezone, requested.updatedAt());
		repository.update(requested);
		List<String> changed = new ArrayList<>();
		compare(changed, "displayName", before.displayName(), requested.displayName());
		compare(changed, "legalName", before.legalName(), requested.legalName());
		compare(changed, "tagline", before.tagline(), requested.tagline());
		compare(changed, "phone", before.phone(), requested.phone());
		compare(changed, "email", before.email(), requested.email());
		compare(changed, "address", before.address(), requested.address());
		compare(changed, "city", before.city(), requested.city());
		compare(changed, "primaryColor", before.primaryColor(), requested.primaryColor());
		compare(changed, "accentColor", before.accentColor(), requested.accentColor());
		compare(changed, "timezone", before.timezone(), requested.timezone());
		if (!changed.isEmpty()) {
			audit.record(AuditEventType.CLINIC_UPDATED, AuditOutcome.SUCCESS, actor.id(), actor.username(), null,
					Map.of("area", "clinic", "changedFields", changed));
		}
		return get();
	}

	@Transactional(readOnly = true)
	public List<OpeningRange> openingHours() {
		return repository.findOpeningHours();
	}

	/** Replaces the whole week. An empty list means the hours are not configured. */
	@Transactional
	public List<OpeningRange> replaceOpeningHours(SonrisaUserDetails actor, List<OpeningRange> requested) {
		// HH:mm sorts and compares correctly as text.
		List<OpeningRange> ranges = requested.stream()
				.sorted(Comparator.comparingInt(OpeningRange::weekday).thenComparing(OpeningRange::opensAt)).toList();
		OpeningRange previous = null;
		for (OpeningRange range : ranges) {
			if (range.opensAt().compareTo(range.closesAt()) >= 0) {
				throw new ApiException(HttpStatus.BAD_REQUEST, "La hora de apertura debe ser anterior a la de cierre.");
			}
			if (previous != null && previous.weekday() == range.weekday()
					&& range.opensAt().compareTo(previous.closesAt()) < 0) {
				throw new ApiException(HttpStatus.BAD_REQUEST, "Los horarios de un mismo día no pueden cruzarse.");
			}
			previous = range;
		}
		if (!ranges.equals(repository.findOpeningHours())) {
			repository.replaceOpeningHours(ranges);
			audit.record(AuditEventType.CLINIC_UPDATED, AuditOutcome.SUCCESS, actor.id(), actor.username(), null,
					Map.of("area", "clinic", "changedFields", List.of("openingHours")));
		}
		return ranges;
	}

	@Transactional(readOnly = true)
	public List<Professional> professionals() {
		return repository.findProfessionals();
	}

	@Transactional
	public Professional createProfessional(SonrisaUserDetails actor, Professional requested) {
		Professional created = new Professional(UUID.randomUUID(), requested.fullName(), requested.title(),
				requested.specialty(), requested.licenseNumber(), requested.displayOrder(), true);
		requireLicenseAvailable(created.licenseNumber(), null);
		guardDuplicateLicense(() -> repository.insertProfessional(created));
		auditProfessional(actor, created.id(), "created", null);
		return created;
	}

	@Transactional
	public Professional updateProfessional(SonrisaUserDetails actor, UUID id, Professional requested) {
		Professional before = find(id);
		if (before.active()) {
			requireLicenseAvailable(requested.licenseNumber(), id);
		}
		guardDuplicateLicense(() -> repository.updateProfessional(new Professional(id, requested.fullName(), requested.title(),
				requested.specialty(), requested.licenseNumber(), requested.displayOrder(), before.active())));
		List<String> changed = new ArrayList<>();
		compare(changed, "fullName", before.fullName(), requested.fullName());
		compare(changed, "title", before.title(), requested.title());
		compare(changed, "specialty", before.specialty(), requested.specialty());
		compare(changed, "licenseNumber", before.licenseNumber(), requested.licenseNumber());
		compare(changed, "displayOrder", before.displayOrder(), requested.displayOrder());
		if (!changed.isEmpty()) {
			auditProfessional(actor, id, "updated", changed);
		}
		return find(id);
	}

	@Transactional
	public Professional setProfessionalActive(SonrisaUserDetails actor, UUID id, boolean active) {
		Professional before = find(id);
		if (before.active() != active) {
			if (active) {
				requireLicenseAvailable(before.licenseNumber(), id);
			}
			guardDuplicateLicense(() -> repository.setProfessionalActive(id, active));
			auditProfessional(actor, id, active ? "activated" : "deactivated", null);
		}
		return find(id);
	}

	/** Business error (409) instead of a raw constraint violation when another active profile uses the same license. */
	private void requireLicenseAvailable(String licenseNumber, UUID excludingId) {
		if (repository.activeLicenseInUse(licenseNumber, excludingId)) {
			throw duplicateLicense();
		}
	}

	/** Same error when two requests race past the check and the unique index of the database decides. */
	private void guardDuplicateLicense(Runnable write) {
		try {
			write.run();
		}
		catch (org.springframework.dao.DuplicateKeyException ex) {
			throw duplicateLicense();
		}
	}

	private static ApiException duplicateLicense() {
		return new ApiException(HttpStatus.CONFLICT,
				"Ya existe otro perfil profesional activo con el mismo número de registro profesional.");
	}

	private Professional find(UUID id) {
		return repository.findProfessional(id)
				.orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "El profesional no existe."));
	}

	private void auditProfessional(SonrisaUserDetails actor, UUID professionalId, String action,
			List<String> changed) {
		Map<String, Object> details = new LinkedHashMap<>();
		details.put("area", "professional");
		details.put("action", action);
		details.put("professionalId", professionalId.toString());
		if (changed != null) {
			details.put("changedFields", changed);
		}
		audit.record(AuditEventType.CLINIC_UPDATED, AuditOutcome.SUCCESS, actor.id(), actor.username(), null, details);
	}

	private static void compare(List<String> changed, String field, Object before, Object after) {
		if (!Objects.equals(before, after)) {
			changed.add(field);
		}
	}
}
