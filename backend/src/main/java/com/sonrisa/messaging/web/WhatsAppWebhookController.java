package com.sonrisa.messaging.web;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.sonrisa.messaging.application.WhatsAppWebhookService;

/**
 * Public endpoint for Meta's webhooks. It has no session: authenticity comes from the verify token (subscription check) and
 * the HMAC signature of the raw body (notifications). A request that fails either check gets no information back.
 */
@RestController
@RequestMapping("/api/public/whatsapp/webhook")
class WhatsAppWebhookController {

	private static final int MAX_BODY_BYTES = 3 * 1024 * 1024;

	private final WhatsAppWebhookService webhook;

	WhatsAppWebhookController(WhatsAppWebhookService webhook) {
		this.webhook = webhook;
	}

	@GetMapping
	ResponseEntity<String> verify(@RequestParam(name = "hub.mode", required = false) String mode,
			@RequestParam(name = "hub.verify_token", required = false) String token,
			@RequestParam(name = "hub.challenge", required = false) String challenge) {
		return webhook.verify(mode, token, challenge)
				.map(c -> ResponseEntity.ok().contentType(MediaType.TEXT_PLAIN).body(c))
				.orElseGet(() -> ResponseEntity.status(HttpStatus.FORBIDDEN).build());
	}

	@PostMapping
	ResponseEntity<Void> receive(@RequestBody byte[] body,
			@RequestHeader(name = "X-Hub-Signature-256", required = false) String signature) {
		if (body.length > MAX_BODY_BYTES) {
			return ResponseEntity.status(HttpStatus.CONTENT_TOO_LARGE).build();
		}
		if (!webhook.validSignature(body, signature)) {
			return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
		}
		webhook.process(body);
		return ResponseEntity.ok().build();
	}
}
