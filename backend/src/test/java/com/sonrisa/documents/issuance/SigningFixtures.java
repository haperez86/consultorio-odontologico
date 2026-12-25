package com.sonrisa.documents.issuance;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.when;

import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import com.sonrisa.documents.issuance.DocumentRepository.DocRow;
import com.sonrisa.documents.issuance.DocumentRepository.LinkRow;
import com.sonrisa.documents.issuance.DocumentRepository.ParticipantRow;
import com.sonrisa.documents.issuance.DocumentRepository.VersionInfo;

/** In-memory signing state behind a mocked {@link DocumentRepository}: same transitions as its SQL. Synthetic data only. */
final class SigningFixtures {

	private final Map<UUID, DocRow> docs = new HashMap<>();
	private final Map<UUID, ParticipantRow> people = new HashMap<>();
	final Map<String, LinkRow> linksByHash = new HashMap<>();
	private final UUID template = UUID.randomUUID();

	static DocRow document(UUID id, UUID patient, String status, UUID issuedFile, String issuedSha, UUID finalFile, String finalSha) {
		return new DocRow(id, patient, null, null, null, UUID.randomUUID(), null, status, "{}", UUID.randomUUID(), OffsetDateTime.now(),
				UUID.randomUUID(), OffsetDateTime.now(), issuedFile, issuedSha, finalFile, finalSha, null, null, null);
	}

	/** An issued document waiting for its patient; returns the participant. */
	ParticipantRow pendingDocument(String patientName) {
		DocRow doc = document(UUID.randomUUID(), UUID.randomUUID(), "PENDIENTE_FIRMA", UUID.randomUUID(), "a".repeat(64), null, null);
		docs.put(doc.id(), doc);
		ParticipantRow p = new ParticipantRow(UUID.randomUUID(), doc.id(), "PATIENT", patientName, "CC", "000", null, null, null, true, 1,
				"PENDING", null);
		people.put(p.id(), p);
		return p;
	}

	DocRow doc(UUID id) {
		return docs.get(id);
	}

	LinkRow link(UUID id) {
		return linksByHash.values().stream().filter(l -> l.id().equals(id)).findFirst().orElse(null);
	}

	void replace(LinkRow l, String status, int attempts, OffsetDateTime expires) {
		linksByHash.replaceAll((hash, old) -> old.id().equals(l.id()) ? new LinkRow(l.id(), l.documentId(), l.participantId(), l.otpHash(),
				attempts, l.maxAttempts(), status, l.createdBy(), expires) : old);
	}

	private int close(LinkRow l, String status) {
		if (l == null || !"ACTIVE".equals(l.status())) {
			return 0;
		}
		replace(l, status, l.otpAttempts(), l.expiresAt());
		return 1;
	}

	private int revoke(java.util.function.Predicate<LinkRow> which) {
		return List.copyOf(linksByHash.values()).stream().filter(which).mapToInt(l -> close(l, "REVOKED")).sum();
	}

	void wire(DocumentRepository repository, DocumentService documents) {
		when(repository.find(any())).thenAnswer(c -> Optional.ofNullable(docs.get(c.<UUID>getArgument(0))));
		when(documents.lockDocument(any())).thenAnswer(c -> Optional.ofNullable(docs.get(c.<UUID>getArgument(0)))
				.orElseThrow(DocumentService::notFound));
		when(repository.participant(any())).thenAnswer(c -> Optional.ofNullable(people.get(c.<UUID>getArgument(0))));
		when(repository.participants(any())).thenAnswer(
				c -> people.values().stream().filter(p -> p.documentId().equals(c.getArgument(0))).toList());
		when(repository.version(any())).thenReturn(Optional.of(new VersionInfo(template, UUID.randomUUID(), "SYN", "Formato sintético", true, 1,
				"APPROVED", null, null, "{}", null)));
		doAnswer(c -> {
			DocRow d = docs.get(c.<UUID>getArgument(0));
			docs.put(d.id(), new DocRow(d.id(), d.patientId(), d.recordId(), d.encounterId(), d.treatmentItemId(), d.templateVersionId(),
					d.documentSetId(), c.getArgument(1), d.fieldValuesJson(), d.createdBy(), d.createdAt(), d.issuedBy(), d.issuedAt(),
					d.unsignedFileId(), d.unsignedSha(), d.finalFileId(), d.finalSha(), null, null, null));
			return null;
		}).when(repository).setStatus(any(), anyString());
		doAnswer(c -> {
			ParticipantRow p = people.get(c.<UUID>getArgument(0));
			people.put(p.id(), new ParticipantRow(p.id(), p.documentId(), p.role(), p.fullName(), p.documentType(), p.documentNumber(), null,
					null, null, true, 1, c.getArgument(1), OffsetDateTime.now()));
			return null;
		}).when(repository).decideParticipant(any(), anyString());
		doAnswer(c -> {
			linksByHash.put(c.getArgument(3), new LinkRow(c.getArgument(0), c.getArgument(1), c.getArgument(2), c.getArgument(4), 0,
					c.getArgument(5), "ACTIVE", c.getArgument(6), c.getArgument(7)));
			return null;
		}).when(repository).insertLink(any(), any(), any(), anyString(), anyString(), anyInt(), any(), any());
		when(repository.linkByTokenHash(anyString())).thenAnswer(c -> Optional.ofNullable(linksByHash.get(c.<String>getArgument(0))));
		when(repository.link(any())).thenAnswer(c -> Optional.ofNullable(link(c.getArgument(0))));
		when(repository.setLinkStatus(any(), anyString())).thenAnswer(c -> close(link(c.getArgument(0)), c.getArgument(1)));
		when(repository.revokeActiveLinks(any())).thenAnswer(c -> revoke(l -> l.participantId().equals(c.getArgument(0))));
		when(repository.revokeActiveLinksOfDocument(any())).thenAnswer(c -> revoke(l -> l.documentId().equals(c.getArgument(0))));
		when(repository.countFailedAttempt(any())).thenAnswer(c -> {
			LinkRow l = link(c.getArgument(0));
			if (!"ACTIVE".equals(l.status()) || l.otpAttempts() >= l.maxAttempts()) {
				return Optional.empty();
			}
			replace(l, "ACTIVE", l.otpAttempts() + 1, l.expiresAt());
			return Optional.of(l.otpAttempts() + 1);
		});
	}
}
