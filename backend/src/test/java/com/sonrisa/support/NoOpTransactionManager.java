package com.sonrisa.support;

import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;

/** Transaction boundaries without a database, for tests whose repositories are test doubles. */
public class NoOpTransactionManager extends AbstractPlatformTransactionManager {

	private static final long serialVersionUID = 1L;

	@Override
	protected Object doGetTransaction() {
		return new Object();
	}

	@Override
	protected void doBegin(Object transaction, TransactionDefinition definition) {
		// nothing to begin
	}

	@Override
	protected void doCommit(DefaultTransactionStatus status) {
		// nothing to commit
	}

	@Override
	protected void doRollback(DefaultTransactionStatus status) {
		// nothing to roll back
	}
}
