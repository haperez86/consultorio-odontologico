package com.sonrisa.finance.shared;

import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import com.sonrisa.audit.application.AuditService;
import com.sonrisa.audit.domain.AuditEventType;
import com.sonrisa.audit.domain.AuditOutcome;
import com.sonrisa.identity.domain.SonrisaUserDetails;

/**
 * Audit of the financial operations (RF-128): identifiers, amounts and types only, never free text. A successful operation is
 * recorded inside its transaction; a rejected attempt is recorded in an independent one so it survives the rollback.
 */
@Component
public class FinanceAudit {

	private final AuditService audit;
	private final TransactionTemplate independentTx;

	FinanceAudit(AuditService audit, PlatformTransactionManager transactionManager) {
		this.audit = audit;
		this.independentTx = new TransactionTemplate(transactionManager);
		this.independentTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
	}

	/** Joins the current transaction (it requires one). */
	public void success(AuditEventType type, SonrisaUserDetails actor, Map<String, ?> details) {
		audit.record(type, AuditOutcome.SUCCESS, actor.id(), actor.username(), null, new LinkedHashMap<>(details));
	}

	public void failure(AuditEventType type, SonrisaUserDetails actor, Map<String, ?> details) {
		independentTx.executeWithoutResult(s -> audit.record(type, AuditOutcome.FAILURE, actor.id(), actor.username(), null,
				new LinkedHashMap<>(details)));
	}
}
