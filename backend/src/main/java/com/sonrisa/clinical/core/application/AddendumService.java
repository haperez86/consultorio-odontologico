package com.sonrisa.clinical.core.application;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.sonrisa.audit.domain.AuditEventType;
import com.sonrisa.clinical.application.ClinicalGateway;
import com.sonrisa.clinical.application.ClinicalGateway.RecordRef;
import com.sonrisa.clinical.core.domain.ClinicalCommands.AddendumInput;
import com.sonrisa.clinical.core.domain.ClinicalViews.Addendum;
import com.sonrisa.clinical.core.persistence.AddendumRepository;
import com.sonrisa.identity.domain.SonrisaUserDetails;
import com.sonrisa.shared.web.ApiException;

/** Addenda that clarify closed clinical entries without touching them (RF-029, CA-07). */
@Service
public class AddendumService {

	static final Set<String> TARGETS = Set.of("ENCOUNTER", "ANAMNESIS", "DIAGNOSIS", "TREATMENT_PLAN");

	private final AddendumRepository addenda;
	private final ClinicalGateway gateway;

	AddendumService(AddendumRepository addenda, ClinicalGateway gateway) {
		this.addenda = addenda;
		this.gateway = gateway;
	}

	@Transactional(readOnly = true)
	public List<Addendum> list(UUID patientId, String targetType, UUID targetId) {
		RecordRef ref = gateway.requireRecord(patientId);
		if (targetType != null && !TARGETS.contains(targetType)) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "El tipo de objetivo no es válido.");
		}
		return addenda.list(ref.id(), targetType, targetId);
	}

	@Transactional
	public Addendum create(SonrisaUserDetails actor, UUID patientId, AddendumInput requested) {
		RecordRef ref = gateway.requireWritableRecord(patientId);
		if (!TARGETS.contains(requested.targetType())) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "El tipo de objetivo no es válido.");
		}
		if (!addenda.targetExists(ref.id(), requested.targetType(), requested.targetId())) {
			throw new ApiException(HttpStatus.NOT_FOUND, "El registro a aclarar no existe.");
		}
		if ("ENCOUNTER".equals(requested.targetType()) && !addenda.encounterClosed(ref.id(), requested.targetId())) {
			throw new ApiException(HttpStatus.CONFLICT,
					"La atención sigue abierta: edítala directamente y usa la adenda solo después de cerrarla.");
		}
		UUID id = UUID.randomUUID();
		addenda.insert(id, ref.id(), new AddendumInput(requested.targetType(), requested.targetId(),
				Texts.clean(requested.reason()), Texts.clean(requested.content())), actor.id());
		gateway.audit(AuditEventType.CLINICAL_ADDENDUM_CREATED, actor, patientId,
				Map.of("addendumId", id.toString(), "targetType", requested.targetType(), "targetId",
						requested.targetId().toString()));
		return addenda.find(ref.id(), id);
	}
}
