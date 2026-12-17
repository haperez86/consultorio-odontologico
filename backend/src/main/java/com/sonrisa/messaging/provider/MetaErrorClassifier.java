package com.sonrisa.messaging.provider;

/**
 * Maps Meta Graph/Cloud API error codes to a stable internal code and whether trying again can help. Codes come from the
 * official error-code reference. Unknown codes are permanent: an administrator looks at them, nothing is retried blindly.
 */
public final class MetaErrorClassifier {

	public record Classified(String code, String detail, boolean retryable) {
	}

	private MetaErrorClassifier() {
	}

	public static Classified classify(int httpStatus, int metaCode) {
		return switch (metaCode) {
			case 0, 190, 102, 200 -> perm("AUTH_INVALID", "Las credenciales de Meta no son válidas o vencieron.");
			case 3, 10, 131005, 299 -> perm("PERMISSION_DENIED", "El token no tiene los permisos necesarios.");
			case 133010 -> perm("NUMBER_NOT_REGISTERED", "El número empresarial no está registrado en Meta.");
			case 132001, 132015, 132016, 132007 -> perm("TEMPLATE_NOT_APPROVED", "La plantilla no está aprobada, está pausada o inhabilitada en Meta.");
			case 132000, 132005, 132012, 131008, 131009, 100 -> perm("INVALID_PARAMETERS", "Meta rechazó los parámetros del mensaje.");
			case 131026, 131021, 131030, 131047 -> perm("RECIPIENT_INVALID", "El destinatario no puede recibir este mensaje.");
			case 131042 -> perm("PAYMENT_ISSUE", "La cuenta de Meta tiene un problema de pago.");
			case 368 -> perm("ACCOUNT_RESTRICTED", "La cuenta de WhatsApp Business está restringida.");
			case 130429, 131056, 131048, 80007, 4, 80004 -> new Classified("RATE_LIMITED", "Meta limitó la tasa de envío.", true);
			case 131000, 131016, 1, 2 -> new Classified("PROVIDER_TEMPORARY", "Error temporal de Meta.", true);
			default -> {
				if (metaCode >= 200 && metaCode <= 299) {
					yield perm("PERMISSION_DENIED", "El token no tiene los permisos necesarios.");
				}
				if (httpStatus == 429) {
					yield new Classified("RATE_LIMITED", "Meta limitó la tasa de envío.", true);
				}
				if (httpStatus >= 500) {
					yield new Classified("PROVIDER_TEMPORARY", "Error temporal de Meta.", true);
				}
				yield perm("PROVIDER_REJECTED", "Meta rechazó la solicitud.");
			}
		};
	}

	private static Classified perm(String code, String detail) {
		return new Classified(code, detail, false);
	}
}
