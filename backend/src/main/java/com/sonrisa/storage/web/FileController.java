package com.sonrisa.storage.web;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.UUID;

import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

import com.sonrisa.identity.domain.SonrisaUserDetails;
import com.sonrisa.storage.application.FileService;
import com.sonrisa.storage.application.VerifiedDownload;
import com.sonrisa.storage.domain.StoredFile;

/** Authenticated, backend-mediated access only: no public or signed URLs, no upload endpoint yet. */
@RestController
@RequestMapping("/api/files")
class FileController {

	private final FileService service;

	FileController(FileService service) {
		this.service = service;
	}

	record FileMetadata(UUID id, String originalName, String contentType, long sizeBytes, String sha256,
			String category, Instant createdAt) {

		static FileMetadata of(StoredFile file) {
			return new FileMetadata(file.id(), file.originalName(), file.contentType(), file.sizeBytes(),
					file.sha256(), file.category().name(), file.createdAt());
		}
	}

	@GetMapping("/{id}")
	@PreAuthorize("hasAuthority('file:read')")
	FileMetadata metadata(@AuthenticationPrincipal SonrisaUserDetails actor, @PathVariable UUID id) {
		return FileMetadata.of(service.metadata(actor, id));
	}

	/**
	 * Verification (size and SHA-256) happens here, before the response starts, so a corrupt file yields a clean
	 * error with no bytes. The body is then streamed with a fixed buffer.
	 */
	@GetMapping("/{id}/content")
	@PreAuthorize("hasAuthority('file:read')")
	ResponseEntity<StreamingResponseBody> content(@AuthenticationPrincipal SonrisaUserDetails actor,
			@PathVariable UUID id) {
		VerifiedDownload download = service.open(actor, id);
		StoredFile file = download.metadata();
		ContentDisposition disposition = ContentDisposition.attachment()
				.filename(file.originalName(), StandardCharsets.UTF_8).build();
		StreamingResponseBody body = out -> {
			try (download) {
				download.writeTo(out);
			}
		};
		return ResponseEntity.ok()
				.contentType(MediaType.parseMediaType(file.contentType()))
				.contentLength(file.sizeBytes())
				.header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
				.header("X-Content-Type-Options", "nosniff")
				.cacheControl(CacheControl.noStore())
				.body(body);
	}
}
