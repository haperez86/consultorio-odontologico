package com.sonrisa.messaging.provider;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Component;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import com.sonrisa.messaging.port.OutboundRequest;
import com.sonrisa.messaging.port.SendResult;

/**
 * The only class that talks to Meta's Graph API, through the official HTTPS endpoint with the JDK client. It never logs or
 * returns the token, the recipient number, the message text or Meta's raw response body. Outcome rules for a send:
 * a connection that never opened is retryable (nothing was sent); a lost answer after the request left is OUTCOME_UNKNOWN
 * (never retried automatically, the Cloud API has no idempotency key); an error answer from Meta is classified by its code.
 */
@Component
public class MetaGraphClient {

	public record PhoneInfo(String displayPhone, String verifiedName, String qualityRating, String codeVerificationStatus) {
	}

	public record RemoteTemplate(String name, String language, String status, String category) {
	}

	/** A failed read call, with Meta's numeric code (-1 when there was none). The message never carries secrets. */
	public static class MetaApiException extends RuntimeException {
		private final transient int metaCode;
		private final String internalCode;

		MetaApiException(String internalCode, int metaCode, String message) {
			super(message);
			this.internalCode = internalCode;
			this.metaCode = metaCode;
		}

		public String internalCode() {
			return internalCode;
		}

		public int metaCode() {
			return metaCode;
		}
	}

	private final MetaCloudConfig config;
	private final JsonMapper json;
	private final HttpClient http;

	MetaGraphClient(MetaCloudConfig config, JsonMapper json) {
		this.config = config;
		this.json = json;
		this.http = HttpClient.newBuilder().connectTimeout(config.connectTimeout()).followRedirects(HttpClient.Redirect.NEVER).build();
	}

	// ---- send ---------------------------------------------------------------------------------------

	public SendResult sendTemplate(String phoneNumberId, OutboundRequest request, List<String> orderedParameters) {
		String body;
		try {
			body = json.writeValueAsString(templatePayload(request, orderedParameters));
		}
		catch (RuntimeException ex) {
			return SendResult.failure("INVALID_PARAMETERS", "No se pudo preparar el mensaje.", false);
		}
		HttpResponse<String> response;
		try {
			response = http.send(post(url(phoneNumberId, "messages"), body), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
		}
		catch (HttpConnectTimeoutException | java.net.ConnectException | java.nio.channels.UnresolvedAddressException ex) {
			return SendResult.failure("TRANSPORT_ERROR", "No se pudo conectar con Meta; no se envió nada.", true);
		}
		catch (javax.net.ssl.SSLHandshakeException ex) {
			return SendResult.failure("TRANSPORT_ERROR", "No se pudo establecer la conexión segura con Meta.", true);
		}
		catch (IOException ex) {
			return SendResult.unknown("Meta no respondió a tiempo: no se sabe si el mensaje salió.");
		}
		catch (InterruptedException ex) {
			Thread.currentThread().interrupt();
			return SendResult.unknown("El envío se interrumpió: no se sabe si el mensaje salió.");
		}
		return interpret(response.statusCode(), response.body());
	}

	SendResult interpret(int status, String responseBody) {
		JsonNode root = parse(responseBody);
		if (status >= 200 && status < 300) {
			JsonNode first = root == null ? null : root.path("messages").path(0);
			String id = first == null ? "" : first.path("id").asString("");
			if (id.isBlank()) {
				return SendResult.unknown("Meta aceptó la solicitud pero no devolvió el identificador del mensaje.");
			}
			if ("paused".equalsIgnoreCase(first.path("message_status").asString(""))) {
				return SendResult.failure("TEMPLATE_NOT_APPROVED", "Meta pausó el mensaje.", false);
			}
			return SendResult.sent(id);
		}
		JsonNode error = root == null ? null : root.path("error");
		if (error == null || error.isMissingNode()) {
			// No readable answer from Meta: a gateway failure may hide an accepted request.
			return status == 429 ? SendResult.failure("RATE_LIMITED", "Meta limitó la tasa de envío.", true)
					: status >= 500 ? SendResult.unknown("Meta respondió con un error de servidor sin detalle.")
							: SendResult.failure("PROVIDER_REJECTED", "Meta rechazó la solicitud.", false);
		}
		MetaErrorClassifier.Classified c = MetaErrorClassifier.classify(status, error.path("code").asInt(-1));
		return SendResult.failure(c.code(), c.detail(), c.retryable());
	}

	private Map<String, Object> templatePayload(OutboundRequest r, List<String> params) {
		Map<String, Object> template = new LinkedHashMap<>();
		template.put("name", r.templateName());
		template.put("language", Map.of("code", r.language()));
		List<Map<String, Object>> components = new ArrayList<>();
		if (!params.isEmpty()) {
			List<Map<String, String>> parameters = new ArrayList<>();
			params.forEach(p -> parameters.add(Map.of("type", "text", "text", p)));
			components.add(Map.of("type", "body", "parameters", parameters));
		}
		// Quick-reply buttons: the payload comes back in messages[].button.payload when the patient taps (Meta messages webhook).
		for (int i = 0; i < r.buttonPayloads().size(); i++) {
			components.add(Map.of("type", "button", "sub_type", "quick_reply", "index", String.valueOf(i), "parameters",
					List.of(Map.of("type", "payload", "payload", r.buttonPayloads().get(i)))));
		}
		if (!components.isEmpty()) {
			template.put("components", components);
		}
		Map<String, Object> payload = new LinkedHashMap<>();
		payload.put("messaging_product", "whatsapp");
		payload.put("recipient_type", "individual");
		payload.put("to", MetaCloudConfig.digits(r.toPhone()));
		payload.put("type", "template");
		payload.put("template", template);
		if (config.correlationDataEnabled()) {
			// Echoed back by the status webhooks: lets a status be matched to the message even if the send answer was lost.
			// Off by default: where Meta expects this field in the send body is not confirmed by its official pages.
			payload.put("biz_opaque_callback_data", r.idempotencyKey());
		}
		return payload;
	}

	// ---- read calls (connection check, template sync) --------------------------------------------------

	public PhoneInfo phoneInfo(String phoneNumberId) {
		JsonNode n = get(url(phoneNumberId, null) + "?fields=display_phone_number,verified_name,quality_rating,code_verification_status");
		return new PhoneInfo(n.path("display_phone_number").asString(""), n.path("verified_name").asString(""),
				n.path("quality_rating").asString(""), n.path("code_verification_status").asString(""));
	}

	/** Meta allows 6000 templates at most (250 for an unverified business); 100 per page. */
	static final int MAX_TEMPLATE_PAGES = 60;

	/**
	 * Lists the templates, following Graph cursor pagination ({@code paging.next} plus {@code paging.cursors.after}) while Meta
	 * says there is more. The official WhatsApp page documents the response items and {@code paging.cursors}, not the way to ask
	 * for the next page: this is the standard Graph convention, so it stops on a repeated cursor and after
	 * {@link #MAX_TEMPLATE_PAGES} pages instead of looping.
	 */
	public List<RemoteTemplate> templates(String wabaId) {
		List<RemoteTemplate> out = new ArrayList<>();
		java.util.Set<String> seen = new java.util.HashSet<>();
		String after = null;
		for (int page = 0; page < MAX_TEMPLATE_PAGES; page++) {
			JsonNode n = get(url(wabaId, "message_templates") + "?limit=100&fields="
					+ URLEncoder.encode("name,language,status,category", StandardCharsets.UTF_8)
					+ (after == null ? "" : "&after=" + URLEncoder.encode(after, StandardCharsets.UTF_8)));
			for (JsonNode t : n.path("data")) {
				out.add(new RemoteTemplate(t.path("name").asString(""), t.path("language").asString(""),
						t.path("status").asString(""), t.path("category").asString("")));
			}
			JsonNode paging = n.path("paging");
			String next = paging.path("cursors").path("after").asString("");
			if (paging.path("next").asString("").isBlank() || next.isBlank() || !seen.add(next)) {
				break;
			}
			after = next;
		}
		return out;
	}

	private JsonNode get(String url) {
		HttpResponse<String> response;
		try {
			response = http.send(HttpRequest.newBuilder(URI.create(url)).timeout(config.requestTimeout())
					.header("Authorization", "Bearer " + config.accessToken()).GET().build(),
					HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
		}
		catch (IOException ex) {
			throw new MetaApiException("TRANSPORT_ERROR", -1, "No se pudo consultar a Meta.");
		}
		catch (InterruptedException ex) {
			Thread.currentThread().interrupt();
			throw new MetaApiException("TRANSPORT_ERROR", -1, "La consulta a Meta se interrumpió.");
		}
		JsonNode root = parse(response.body());
		if (response.statusCode() >= 200 && response.statusCode() < 300 && root != null) {
			return root;
		}
		int code = root == null ? -1 : root.path("error").path("code").asInt(-1);
		MetaErrorClassifier.Classified c = MetaErrorClassifier.classify(response.statusCode(), code);
		throw new MetaApiException(c.code(), code, c.detail());
	}

	// ---- helpers ------------------------------------------------------------------------------------

	private String url(String id, String edge) {
		return config.baseUrl() + "/" + config.apiVersion() + "/" + URLEncoder.encode(id, StandardCharsets.UTF_8)
				+ (edge == null ? "" : "/" + edge);
	}

	private HttpRequest post(String url, String body) {
		return HttpRequest.newBuilder(URI.create(url)).timeout(config.requestTimeout())
				.header("Authorization", "Bearer " + config.accessToken()).header("Content-Type", "application/json")
				.POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8)).build();
	}

	private JsonNode parse(String body) {
		if (body == null || body.isBlank()) {
			return null;
		}
		try {
			return json.readTree(body);
		}
		catch (RuntimeException ex) {
			return null;
		}
	}
}
