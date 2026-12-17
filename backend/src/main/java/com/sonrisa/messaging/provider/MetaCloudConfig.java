package com.sonrisa.messaging.provider;

import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Meta Cloud API settings, read from the server environment. Secrets are kept only to be used: no accessor returns their
 * value to the web layer (only {@code has*} booleans), and {@link #toString()} prints none of them.
 */
@Component
public class MetaCloudConfig {

	private final boolean realSendEnabled;
	private final String apiVersion;
	private final String baseUrl;
	private final Duration connectTimeout;
	private final Duration requestTimeout;
	private final String phoneNumberId;
	private final String wabaId;
	private final String accessToken;
	private final String appSecret;
	private final String verifyToken;
	private final Set<String> allowedRecipients;
	private final boolean allowAnyRecipient;
	private final Set<String> optOutKeywords;
	private final boolean correlationDataEnabled;

	MetaCloudConfig(@Value("${sonrisa.messaging.whatsapp.real-send-enabled:false}") boolean realSendEnabled,
			@Value("${sonrisa.messaging.whatsapp.graph-api-version:v24.0}") String apiVersion,
			@Value("${sonrisa.messaging.whatsapp.graph-base-url:https://graph.facebook.com}") String baseUrl,
			@Value("${sonrisa.messaging.whatsapp.connect-timeout:PT5S}") Duration connectTimeout,
			@Value("${sonrisa.messaging.whatsapp.request-timeout:PT15S}") Duration requestTimeout,
			@Value("${sonrisa.messaging.whatsapp.phone-number-id:}") String phoneNumberId,
			@Value("${sonrisa.messaging.whatsapp.waba-id:}") String wabaId,
			@Value("${sonrisa.messaging.whatsapp.access-token:}") String accessToken,
			@Value("${sonrisa.messaging.whatsapp.app-secret:}") String appSecret,
			@Value("${sonrisa.messaging.whatsapp.webhook-verify-token:}") String verifyToken,
			@Value("${sonrisa.messaging.whatsapp.allowed-recipients:}") String allowedRecipients,
			@Value("${sonrisa.messaging.whatsapp.allow-any-recipient:false}") boolean allowAnyRecipient,
			@Value("${sonrisa.messaging.whatsapp.opt-out-keywords:BAJA,STOP}") String optOutKeywords,
			@Value("${sonrisa.messaging.whatsapp.correlation-data-enabled:false}") boolean correlationDataEnabled) {
		this.realSendEnabled = realSendEnabled;
		this.apiVersion = apiVersion;
		this.baseUrl = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
		this.connectTimeout = connectTimeout;
		this.requestTimeout = requestTimeout;
		this.phoneNumberId = phoneNumberId == null ? "" : phoneNumberId.trim();
		this.wabaId = wabaId == null ? "" : wabaId.trim();
		this.accessToken = accessToken == null ? "" : accessToken.trim();
		this.appSecret = appSecret == null ? "" : appSecret.trim();
		this.verifyToken = verifyToken == null ? "" : verifyToken.trim();
		this.allowedRecipients = split(allowedRecipients).stream().map(MetaCloudConfig::digits).collect(Collectors.toSet());
		this.allowAnyRecipient = allowAnyRecipient;
		this.correlationDataEnabled = correlationDataEnabled;
		this.optOutKeywords = split(optOutKeywords).stream().map(k -> k.toUpperCase(java.util.Locale.ROOT)).collect(Collectors.toSet());
	}

	private static List<String> split(String csv) {
		return csv == null ? List.of() : Arrays.stream(csv.split(",")).map(String::trim).filter(s -> !s.isEmpty()).toList();
	}

	public static String digits(String phone) {
		return phone == null ? "" : phone.replaceAll("\\D", "");
	}

	public boolean realSendEnabled() { return realSendEnabled; }
	public String apiVersion() { return apiVersion; }
	public String baseUrl() { return baseUrl; }
	public Duration connectTimeout() { return connectTimeout; }
	public Duration requestTimeout() { return requestTimeout; }
	public Set<String> optOutKeywords() { return optOutKeywords; }
	public boolean allowAnyRecipient() { return allowAnyRecipient; }

	/**
	 * Whether the send request carries {@code biz_opaque_callback_data}. Off by default: Meta documents how the field comes back
	 * in status webhooks but its position in the send body is not confirmed in the official pages (see the phase 2.1 report).
	 */
	public boolean correlationDataEnabled() { return correlationDataEnabled; }
	public int allowedRecipientCount() { return allowedRecipients.size(); }

	public boolean hasToken() { return !accessToken.isEmpty(); }
	public boolean hasAppSecret() { return !appSecret.isEmpty(); }
	public boolean hasVerifyToken() { return !verifyToken.isEmpty(); }

	String accessToken() { return accessToken; }
	public String appSecret() { return appSecret; }
	public String verifyToken() { return verifyToken; }
	public String envPhoneNumberId() { return phoneNumberId; }
	public String envWabaId() { return wabaId; }

	/** A recipient may receive a real message only if it is an allowed test number or the clinic opened sending to anyone. */
	public boolean recipientAllowed(String e164) {
		return allowAnyRecipient || allowedRecipients.contains(digits(e164));
	}

	@Override
	public String toString() {
		return "MetaCloudConfig[apiVersion=" + apiVersion + ", realSendEnabled=" + realSendEnabled + "]";
	}
}
