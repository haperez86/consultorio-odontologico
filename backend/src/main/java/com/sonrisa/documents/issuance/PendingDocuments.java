package com.sonrisa.documents.issuance;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

/** Figure of the operational panel: issued documents that still lack a signature. No document content. */
@Service
public class PendingDocuments {

	private final JdbcClient jdbc;

	PendingDocuments(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	public long countAwaitingSignature() {
		return jdbc.sql("""
				SELECT count(*) FROM patient_document
				WHERE status IN ('PENDIENTE_FIRMA', 'ENVIADO', 'VISTO', 'PARCIALMENTE_FIRMADO')""").query(Long.class).single();
	}
}
