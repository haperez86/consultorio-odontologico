package com.sonrisa.documents.issuance;

import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.sonrisa.documents.issuance.SigningService.ClientContext;
import com.sonrisa.documents.issuance.SigningService.LinkInfo;
import com.sonrisa.documents.issuance.SigningService.SignRequest;
import com.sonrisa.documents.issuance.SigningService.SignResult;

import jakarta.servlet.http.HttpServletRequest;

/**
 * Remote signing for people without an account. The token travels in the request body, never in the URL, so it does not
 * reach access logs; every step is authenticated by token and OTP, and every failure looks the same from outside.
 */
@RestController
@RequestMapping("/api/public/signing")
class PublicSigningController {

	private final SigningService signing;

	PublicSigningController(SigningService signing) {
		this.signing = signing;
	}

	// These bodies carry the signer's credentials: they are never printed, not even by the framework's debug logging.
	record OpenRequest(String token) {

		@Override
		public String toString() {
			return "OpenRequest[<redacted>]";
		}
	}

	record AuthRequest(String token, String otp) {

		@Override
		public String toString() {
			return "AuthRequest[<redacted>]";
		}
	}

	record SignBody(String token, String otp, SignRequest signature) {

		@Override
		public String toString() {
			return "SignBody[<redacted>]";
		}
	}

	record RejectBody(String token, String otp, String reason) {

		@Override
		public String toString() {
			return "RejectBody[<redacted>]";
		}
	}

	@PostMapping("/open")
	ResponseEntity<LinkInfo> open(@RequestBody OpenRequest request) {
		return noStore(signing.openLink(request.token()));
	}

	@PostMapping("/document")
	ResponseEntity<byte[]> document(@RequestBody AuthRequest request, @RequestHeader(value = "User-Agent", required = false) String agent,
			HttpServletRequest http) {
		byte[] pdf = signing.viewDocument(request.token(), request.otp(), new ClientContext(http.getRemoteAddr(), agent));
		return ResponseEntity.ok().contentType(MediaType.APPLICATION_PDF).cacheControl(CacheControl.noStore())
				.header("X-Content-Type-Options", "nosniff").body(pdf);
	}

	@PostMapping("/sign")
	ResponseEntity<SignResult> sign(@RequestBody SignBody request, @RequestHeader(value = "User-Agent", required = false) String agent,
			HttpServletRequest http) {
		return noStore(signing.signRemote(request.token(), request.otp(), request.signature(),
				new ClientContext(http.getRemoteAddr(), agent)));
	}

	@PostMapping("/reject")
	ResponseEntity<SignResult> reject(@RequestBody RejectBody request) {
		return noStore(signing.rejectRemote(request.token(), request.otp(), request.reason()));
	}

	private static <T> ResponseEntity<T> noStore(T body) {
		return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
	}
}
