package com.sonrisa.shared.web;

import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;

/** Builds {@link ProblemDetail} bodies with Spanish texts. */
public final class Problems {

	private Problems() {
	}

	public static ProblemDetail of(HttpStatusCode status, String detail) {
		ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
		problem.setTitle(titleFor(status));
		return problem;
	}

	public static ProblemDetail of(HttpStatusCode status) {
		return of(status, defaultDetailFor(status));
	}

	public static String titleFor(HttpStatusCode status) {
		return switch (status.value()) {
			case 400 -> "Solicitud inválida";
			case 401 -> "No autenticado";
			case 403 -> "Acceso denegado";
			case 404 -> "No encontrado";
			case 405 -> "Método no permitido";
			case 409 -> "Conflicto";
			case 415 -> "Formato no soportado";
			default -> status.is5xxServerError() ? "Error interno" : "Solicitud no válida";
		};
	}

	public static String defaultDetailFor(HttpStatusCode status) {
		return switch (status.value()) {
			case 400 -> "La solicitud no es válida.";
			case 401 -> "Debe iniciar sesión para continuar.";
			case 403 -> "No tiene permisos para realizar esta acción.";
			case 404 -> "El recurso solicitado no existe.";
			case 405 -> "El método no está permitido para este recurso.";
			case 409 -> "La operación entra en conflicto con el estado actual.";
			case 415 -> "El formato de la solicitud no es compatible.";
			default -> status.is5xxServerError()
					? "Ocurrió un error inesperado. Intente de nuevo más tarde."
					: "La solicitud no pudo procesarse.";
		};
	}

	public static ProblemDetail unauthorized() {
		return of(HttpStatus.UNAUTHORIZED);
	}
}
