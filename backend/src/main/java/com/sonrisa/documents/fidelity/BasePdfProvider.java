package com.sonrisa.documents.fidelity;

/** DOCX original → base PDF. The result is the document the patient will see; fields and signatures are drawn on it. */
public interface BasePdfProvider {

	byte[] basePdf(byte[] originalDocx);
}
