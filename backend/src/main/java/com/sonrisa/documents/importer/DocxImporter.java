package com.sonrisa.documents.importer;

import com.sonrisa.documents.importer.InvalidDocxException.Reason;
import java.util.Map;
import java.util.Optional;

/**
 * Converts the bytes of an untrusted DOCX into the structured template model. The archive is read strictly in
 * memory, every limit is enforced while inflating, and nothing from the file is ever logged or put in an error.
 */
public final class DocxImporter {

	private final DocxLimits limits;

	public DocxImporter() {
		this(DocxLimits.defaults());
	}

	public DocxImporter(DocxLimits limits) {
		this.limits = limits;
	}

	public ImportedTemplate importDocx(byte[] docx, FieldKeyResolver resolver) {
		FieldKeyResolver effective = resolver != null ? resolver : label -> Optional.empty();
		try {
			Map<String, byte[]> parts = DocxPackageReader.read(docx, limits);
			return new DocxConverter(limits, parts, effective).convert();
		} catch (InvalidDocxException e) {
			throw e;
		} catch (RuntimeException | StackOverflowError e) {
			// Never forward the original message or cause: they may quote the file.
			throw new InvalidDocxException(Reason.MALFORMED_XML);
		}
	}
}
