package com.sonrisa.clinical.application;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

/** Figure of the operational panel: treatment plans in progress. No clinical content. */
@Service
public class ActiveTreatments {

	private final JdbcClient jdbc;

	ActiveTreatments(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	public long count() {
		return jdbc.sql("SELECT count(*) FROM treatment_plan WHERE status = 'EN_CURSO'").query(Long.class).single();
	}
}
