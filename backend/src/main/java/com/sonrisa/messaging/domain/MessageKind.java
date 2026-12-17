package com.sonrisa.messaging.domain;

/** What a message is about. Each kind has exactly one template per language. */
public enum MessageKind {
	REMINDER, CREATED_NOTICE, CANCELLED_NOTICE, RESCHEDULED_NOTICE
}
