package com.sonrisa.shared.config;

import javax.sql.DataSource;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.support.JdbcTransactionManager;

/**
 * All data access is plain JDBC ({@code JdbcClient}) and there are no JPA entities, so transactions are JDBC transactions. The
 * JPA manager that Spring Boot would create instead cannot run a nested transaction (savepoint) and then keep the outer one:
 * the isolation the agenda needs from messaging. If JPA entities are ever introduced this decision must be revisited.
 */
@Configuration
class TransactionConfig {

	@Bean
	JdbcTransactionManager transactionManager(DataSource dataSource) {
		return new JdbcTransactionManager(dataSource);
	}
}
