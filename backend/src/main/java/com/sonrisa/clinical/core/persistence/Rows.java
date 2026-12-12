package com.sonrisa.clinical.core.persistence;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.UUID;

import com.sonrisa.clinical.core.domain.ClinicalViews.Author;

/** Small ResultSet helpers shared by the clinical core repositories. */
final class Rows {

	private Rows() {
	}

	static UUID uuid(ResultSet rs, String column) throws SQLException {
		return rs.getObject(column, UUID.class);
	}

	static Instant instant(ResultSet rs, String column) throws SQLException {
		OffsetDateTime value = rs.getObject(column, OffsetDateTime.class);
		return value == null ? null : value.toInstant();
	}

	static Integer integer(ResultSet rs, String column) throws SQLException {
		return rs.getObject(column, Integer.class);
	}

	/** Author read from {@code <prefix>_id} / {@code <prefix>_name} (a join on app_user). */
	static Author author(ResultSet rs, String prefix) throws SQLException {
		UUID id = uuid(rs, prefix + "_id");
		return id == null ? null : new Author(id, rs.getString(prefix + "_name"));
	}
}
