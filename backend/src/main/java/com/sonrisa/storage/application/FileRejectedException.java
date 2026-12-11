package com.sonrisa.storage.application;

import org.springframework.http.HttpStatus;

import com.sonrisa.shared.web.ApiException;

/** An upload that violates the storage rules. The reason code is audited; the message is for the user. */
public class FileRejectedException extends ApiException {

	private static final long serialVersionUID = 1L;

	/** Why a file was refused. */
	public enum Reason {
		EMPTY_FILE(HttpStatus.BAD_REQUEST, "El archivo está vacío."),
		TYPE_NOT_ALLOWED(HttpStatus.UNSUPPORTED_MEDIA_TYPE,
				"Tipo de archivo no permitido. Solo se aceptan PDF, PNG y JPEG."),
		TYPE_MISMATCH(HttpStatus.UNSUPPORTED_MEDIA_TYPE,
				"El tipo declarado o la extensión no coinciden con el contenido real del archivo."),
		TOO_LARGE(HttpStatus.PAYLOAD_TOO_LARGE, "El archivo supera el tamaño máximo permitido.");

		private final HttpStatus status;
		private final String message;

		Reason(HttpStatus status, String message) {
			this.status = status;
			this.message = message;
		}
	}

	private final Reason reason;

	public FileRejectedException(Reason reason) {
		super(reason.status, reason.message);
		this.reason = reason;
	}

	public Reason reason() {
		return reason;
	}
}
