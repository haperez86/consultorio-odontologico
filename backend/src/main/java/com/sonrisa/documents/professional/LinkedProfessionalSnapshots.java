package com.sonrisa.documents.professional;

import java.time.OffsetDateTime;
import java.util.UUID;

import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import com.sonrisa.shared.web.ApiException;

/** V16 implementation: the database validates and fingerprints the snapshot; this class only transports the call. */
@Component
class LinkedProfessionalSnapshots implements ProfessionalSnapshots {

	private final JdbcClient jdbc;
	private final ProfessionalProfileResolver resolver;

	LinkedProfessionalSnapshots(JdbcClient jdbc, ProfessionalProfileResolver resolver) {
		this.jdbc = jdbc;
		this.resolver = resolver;
	}

	@Override
	public void record(UUID documentId, UUID issuingUserId, VerifiedProfessional p) {
		if (p.linkId() == null || p.userId() == null || !issuingUserId.equals(p.userId())) {
			throw new ApiException(HttpStatus.CONFLICT,
					"El profesional responsable del documento debe ser quien lo emite y estar asociado a su perfil.");
		}
		try {
			// snapshot_sha256 is overwritten by the database trigger; the placeholder only satisfies NOT NULL.
			jdbc.sql("""
					INSERT INTO document_professional_snapshot (document_id, link_id, professional_id, user_id, full_name, title,
					                                           specialty, license_number, snapshot_sha256)
					VALUES (:doc, :link, :prof, :user, :name, :title, :specialty, :license, repeat('0', 64))
					""").param("doc", documentId).param("link", p.linkId()).param("prof", p.professionalId())
					.param("user", p.userId()).param("name", p.fullName()).param("title", p.title())
					.param("specialty", p.specialty()).param("license", p.licenseNumber()).update();
		}
		catch (DataAccessException ex) {
			// The message of the database is not echoed: the whole issuing is rolled back by the caller.
			throw new ApiException(HttpStatus.CONFLICT,
					"No se pudo registrar el profesional responsable del documento. La emisión no se realizó.");
		}
	}

	@Override
	public void requireValidForSigning(UUID documentId, UUID signingUserId, OffsetDateTime issuedAt) {
		var snapshot = jdbc.sql("""
				SELECT user_id, professional_id,
				       snapshot_sha256 = professional_snapshot_hash(document_id, professional_id, user_id, full_name, title,
				                                                    specialty, license_number) AS intact
				  FROM document_professional_snapshot WHERE document_id = :doc
				""").param("doc", documentId).query((rs, n) -> new Object[] { rs.getObject("user_id", UUID.class),
				rs.getObject("professional_id", UUID.class), rs.getBoolean("intact") }).optional();
		if (snapshot.isEmpty()) {
			OffsetDateTime cutover = jdbc.sql("SELECT applied_at FROM professional_link_cutover WHERE id = 1")
					.query(OffsetDateTime.class).single();
			if (issuedAt != null && issuedAt.isBefore(cutover)) {
				return; // historical document: issued before V16, it keeps its historical rules
			}
			throw new ApiException(HttpStatus.CONFLICT,
					"El documento no tiene registrado su profesional responsable; no puede firmarse.");
		}
		UUID owner = (UUID) snapshot.get()[0];
		UUID professional = (UUID) snapshot.get()[1];
		if (!Boolean.TRUE.equals(snapshot.get()[2])) {
			throw new ApiException(HttpStatus.CONFLICT, "La integridad del profesional responsable del documento no se pudo verificar.");
		}
		if (!owner.equals(signingUserId)) {
			throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY,
					"El odontólogo que firma debe ser el mismo profesional que emitió el documento.");
		}
		ProfessionalLookup lookup = resolver.lookup(signingUserId);
		if (!lookup.isVerified()) {
			throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, lookup.userMessage());
		}
		if (!lookup.professional().professionalId().equals(professional)) {
			throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY,
					"Su usuario ya no está asociado al perfil profesional con el que se emitió este documento.");
		}
	}
}
