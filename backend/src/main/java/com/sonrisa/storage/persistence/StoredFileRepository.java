package com.sonrisa.storage.persistence;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import com.sonrisa.storage.domain.FileCategory;
import com.sonrisa.storage.domain.StoredFile;

@Repository
public class StoredFileRepository {

	private static final String COLUMNS = """
			id, storage_key, original_name, content_type, size_bytes, sha256, category, uploaded_by,
			created_at, deleted_at""";

	private final JdbcClient jdbc;

	StoredFileRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	public void insert(StoredFile file) {
		jdbc.sql("""
				INSERT INTO stored_file
				    (id, storage_key, original_name, content_type, size_bytes, sha256, category, uploaded_by, created_at)
				VALUES
				    (:id, :key, :name, :type, :size, :sha, :category, :uploadedBy, :createdAt)
				""")
				.param("id", file.id())
				.param("key", file.storageKey())
				.param("name", file.originalName())
				.param("type", file.contentType())
				.param("size", file.sizeBytes())
				.param("sha", file.sha256())
				.param("category", file.category().name())
				.param("uploadedBy", file.uploadedBy())
				.param("createdAt", OffsetDateTime.ofInstant(file.createdAt(), java.time.ZoneOffset.UTC))
				.update();
	}

	public Optional<StoredFile> findById(UUID id) {
		return jdbc.sql("SELECT " + COLUMNS + " FROM stored_file WHERE id = :id")
				.param("id", id)
				.query(StoredFileRepository::map)
				.optional();
	}

	/** Key and recorded size of a row, for reconciliation. */
	public record KeyAndSize(UUID storageKey, long sizeBytes, boolean deleted) {
	}

	public List<KeyAndSize> findAllKeys() {
		return jdbc.sql("SELECT storage_key, size_bytes, deleted_at IS NOT NULL AS deleted FROM stored_file")
				.query((rs, row) -> new KeyAndSize(rs.getObject("storage_key", UUID.class), rs.getLong("size_bytes"),
						rs.getBoolean("deleted")))
				.list();
	}

	public boolean existsByStorageKey(UUID key) {
		return jdbc.sql("SELECT count(*) FROM stored_file WHERE storage_key = :key").param("key", key)
				.query(Long.class).single() > 0;
	}

	private static StoredFile map(ResultSet rs, int row) throws SQLException {
		OffsetDateTime deleted = rs.getObject("deleted_at", OffsetDateTime.class);
		Instant deletedAt = deleted == null ? null : deleted.toInstant();
		return new StoredFile(
				rs.getObject("id", UUID.class),
				rs.getObject("storage_key", UUID.class),
				rs.getString("original_name"),
				rs.getString("content_type"),
				rs.getLong("size_bytes"),
				rs.getString("sha256"),
				FileCategory.valueOf(rs.getString("category")),
				rs.getObject("uploaded_by", UUID.class),
				rs.getObject("created_at", OffsetDateTime.class).toInstant(),
				deletedAt);
	}
}
