package com.sonrisa.identity.application;

import org.springframework.session.FindByIndexNameSessionRepository;
import org.springframework.stereotype.Service;

/** Revokes stored sessions of a user (sessions are indexed by principal name = username). */
@Service
public class UserSessionService {

	private final FindByIndexNameSessionRepository<?> sessions;

	UserSessionService(FindByIndexNameSessionRepository<?> sessions) {
		this.sessions = sessions;
	}

	public void invalidateAll(String username) {
		sessions.findByPrincipalName(username).keySet().forEach(sessions::deleteById);
	}

	public void invalidateOthers(String username, String currentSessionId) {
		sessions.findByPrincipalName(username).keySet().stream()
				.filter(id -> !id.equals(currentSessionId))
				.forEach(sessions::deleteById);
	}
}
