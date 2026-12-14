package com.sonrisa.documents.professional;

import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import com.sonrisa.documents.professional.ProfessionalLookup.Status;

/**
 * Resolves the official professional profile through the CURRENT link of V16. Evaluated on every call (never cached): the
 * account, its DENTIST role, the link and the profile must all hold at the moment of creating, issuing and signing. The
 * association is never inferred from e-mail, user name or any other field.
 */
@Component
class LinkedProfessionalResolver implements ProfessionalProfileResolver {

	private final JdbcClient jdbc;

	LinkedProfessionalResolver(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	private record Row(UUID linkId, UUID professionalId, String fullName, String title, String specialty, String license,
			boolean profileActive, boolean userEnabled, boolean dentist) {
	}

	@Override
	public ProfessionalLookup lookup(UUID appUserId) {
		if (appUserId == null) {
			return ProfessionalLookup.of(Status.NOT_LINKED);
		}
		Row row = jdbc.sql("""
				SELECT l.id AS link_id, p.id AS professional_id, p.full_name, p.title, p.specialty, p.license_number,
				       p.active AS profile_active, u.enabled AS user_enabled,
				       EXISTS (SELECT 1 FROM app_user_role r WHERE r.user_id = u.id AND r.role_code = 'DENTIST') AS dentist
				  FROM app_user_professional_link l
				  JOIN clinic_professional p ON p.id = l.professional_id
				  JOIN app_user u ON u.id = l.user_id
				 WHERE l.user_id = :user AND l.unlinked_at IS NULL
				""").param("user", appUserId).query((rs, n) -> new Row(rs.getObject("link_id", UUID.class),
				rs.getObject("professional_id", UUID.class), rs.getString("full_name"), rs.getString("title"),
				rs.getString("specialty"), rs.getString("license_number"), rs.getBoolean("profile_active"),
				rs.getBoolean("user_enabled"), rs.getBoolean("dentist"))).optional().orElse(null);
		if (row == null) {
			return ProfessionalLookup.of(Status.NOT_LINKED);
		}
		if (!row.userEnabled() || !row.dentist()) {
			return ProfessionalLookup.of(Status.ACCOUNT_INELIGIBLE);
		}
		if (!row.profileActive()) {
			return ProfessionalLookup.of(Status.INACTIVE);
		}
		if (row.fullName() == null || row.fullName().isBlank() || row.license() == null || row.license().isBlank()) {
			return ProfessionalLookup.of(Status.PROFILE_INCOMPLETE);
		}
		return ProfessionalLookup.verified(new VerifiedProfessional(row.professionalId(), row.fullName(), row.license(),
				row.specialty(), row.title(), appUserId, row.linkId()));
	}
}
