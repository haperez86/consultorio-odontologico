package com.sonrisa.documents.issuance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.Base64;
import java.util.UUID;

import javax.imageio.ImageIO;

import org.junit.jupiter.api.Test;

import com.sonrisa.support.SyntheticFidelityConfig;

import tools.jackson.databind.JsonNode;

/**
 * A signature image is validated completely before anything is stored or drawn: a corrupt, empty or non-PNG image is a controlled
 * 422 (never a 500), leaves no evidence, no stored image, no signed PDF and no half-signed document, and a valid PNG still works.
 */
class SignatureStrokeValidationTest extends DocumentTestSupport {

	private static final String PATIENT_ONLY = "{\"signers\":[{\"role\":\"PATIENT\",\"required\":true}]}";

	private static byte[] png(int w, int h) throws Exception {
		BufferedImage image = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
		for (int x = 2; x < w - 2; x++) {
			image.setRGB(x, h / 2, 0xFF000000);
		}
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		ImageIO.write(image, "png", out);
		return out.toByteArray();
	}

	private static String b64(byte[] bytes) {
		return Base64.getEncoder().encodeToString(bytes);
	}

	@Test
	void unitValidatorAcceptsOnlyCompletelyDecodablePngs() throws Exception {
		byte[] good = png(40, 16);
		assertThat(SigningService.isDecodablePng(good)).isTrue();
		byte[] badCrc = good.clone();
		badCrc[badCrc.length - 20] ^= 0x7F; // inside IDAT or its CRC
		assertThat(SigningService.isDecodablePng(badCrc)).isFalse();
		assertThat(SigningService.isDecodablePng(java.util.Arrays.copyOf(good, good.length / 2))).as("truncated").isFalse();
		assertThat(SigningService.isDecodablePng(new byte[0])).isFalse();
		assertThat(SigningService.isDecodablePng(new byte[] { (byte) 0x89, 'P', 'N', 'G' })).as("signature only").isFalse();
		assertThat(SigningService.isDecodablePng("texto que no es una imagen".getBytes(StandardCharsets.UTF_8))).isFalse();
		assertThat(SigningService.isDecodablePng("%PDF-1.7 ...".getBytes(StandardCharsets.UTF_8))).isFalse();
		assertThat(SigningService.isDecodablePng(png(4001, 2))).as("absurd dimensions").isFalse();
	}

	@Test
	void invalidImagesAreRefusedWithAControlledErrorAndLeaveNothingBehind() throws Exception {
		Actor dentist = actor("DENTIST");
		String template = approvedTemplate(dentist, SyntheticFidelityConfig.PREFIX + "STROKE_" + UUID.randomUUID().toString().substring(0, 6).toUpperCase(),
				FidelityPdfIntegrationTest.FIELDS, PATIENT_ONLY, "DIENTE");
		UUID patient = patient(LocalDate.now().minusYears(30));
		String id = createDocument(dentist, patient, template, participants(patientParticipant()), 201).get("id").asString();
		JsonNode doc = JSON.readTree(dentist.client().post("/api/patient-documents/" + id + "/issue", "{}").andExpect(status().isOk()).andReturn()
				.getResponse().getContentAsString(StandardCharsets.UTF_8));
		approve(dentist, id);
		String participant = participantId(doc, "PATIENT");
		int files = jdbc.sql("SELECT count(*) FROM stored_file").query(Integer.class).single();

		byte[] good = png(40, 16);
		byte[] corrupt = good.clone();
		corrupt[corrupt.length - 20] ^= 0x7F;
		String[] invalid = { b64(corrupt), b64(java.util.Arrays.copyOf(good, good.length / 2)), b64(new byte[] { (byte) 0x89, 'P', 'N', 'G' }),
				b64("no soy una imagen".getBytes(StandardCharsets.UTF_8)), b64("%PDF-1.7 contenido".getBytes(StandardCharsets.UTF_8)), "no-es-base64!!",
				"data:image/png;base64," + b64(corrupt), b64(png(4001, 2)) };
		for (String stroke : invalid) {
			String body = dentist.client().post("/api/patient-documents/" + id + "/participants/" + participant + "/sign",
					signBody(true, stroke, "[]")).andExpect(status().isUnprocessableEntity()).andReturn().getResponse()
					.getContentAsString(StandardCharsets.UTF_8);
			assertThat(JSON.readTree(body).get("detail").asString()).isEqualTo("La imagen de la firma no es válida.");
			assertThat(body).doesNotContain("Exception", "javax.", "java.", "at com.sonrisa", "/");
		}
		assertThat(statusOf(id)).as("no half-signed document").isEqualTo("PENDIENTE_FIRMA");
		assertThat(jdbc.sql("SELECT count(*) FROM signature_evidence WHERE document_id = CAST(:d AS uuid)").param("d", id).query(Long.class).single()).isZero();
		assertThat(jdbc.sql("SELECT final_pdf_file_id IS NULL FROM patient_document WHERE id = CAST(:d AS uuid)").param("d", id).query(Boolean.class).single()).isTrue();
		assertThat(jdbc.sql("SELECT status FROM document_participant WHERE id = CAST(:p AS uuid)").param("p", participant).query(String.class).single())
				.isNotEqualTo("SIGNED");
		assertThat(jdbc.sql("SELECT count(*) FROM stored_file").query(Integer.class).single()).as("no stored image or PDF").isEqualTo(files);

		// a valid PNG still works on the very same document
		dentist.client().post("/api/patient-documents/" + id + "/participants/" + participant + "/sign", signBody(true, b64(good), "[]"))
				.andExpect(status().isOk());
		assertThat(statusOf(id)).isEqualTo("FIRMADO");
	}
}
