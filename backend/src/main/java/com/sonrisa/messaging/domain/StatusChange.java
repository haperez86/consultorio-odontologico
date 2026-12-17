package com.sonrisa.messaging.domain;

import java.time.Instant;

public record StatusChange(String status, String detail, Instant at) {
}
