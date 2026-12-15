package com.sonrisa.documents.overlay;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.List;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;

import com.sonrisa.documents.overlay.FieldMapConfig.FieldSpec;
import com.sonrisa.documents.overlay.FieldMapConfig.Participant;
import com.sonrisa.documents.overlay.FieldMapConfig.Source;

/**
 * A one-page invented form that reproduces the hard cases found in the real formats: rules drawn as floating lines
 * slightly above the label baseline, blanks written as underscores, and a three-column signature table where "Nombre:"
 * repeats for patient, dentist and witness. Invented text only.
 */
public final class SyntheticFormPdf {

	static final PDType1Font F = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
	static final PDType1Font B = new PDType1Font(Standard14Fonts.FontName.HELVETICA_BOLD);

	private SyntheticFormPdf() {
	}

	public static byte[] build() {
		try (PDDocument doc = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
			PDPage page = new PDPage(PDRectangle.LETTER);
			doc.addPage(page);
			org.apache.pdfbox.pdmodel.font.PDFont square = squareFont(doc);
			try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
				text(cs, B, 11, 60, 100, "DATOS DEL PACIENTE");
				text(cs, F, 9, 60, 130, "Nombre completo:");
				hline(cs, 200, 500, 127);
				text(cs, F, 9, 60, 150, "Documento de identidad:");
				hline(cs, 200, 500, 152);
				text(cs, F, 9, 60, 170, "Teléfono: ______________________");
				text(cs, F, 9, 60, 190, "Historia clínica N.°:");
				hline(cs, 200, 350, 192);
				text(cs, B, 11, 60, 210, "ODONTÓLOGO TRATANTE");
				text(cs, F, 9, 60, 240, "Nombre:");
				hline(cs, 200, 500, 237);
				text(cs, F, 9, 60, 260, "Registro profesional:");
				hline(cs, 200, 500, 262);
				text(cs, B, 11, 60, 320, "FIRMAS");
				text(cs, B, 8, 50, 345, "PACIENTE O REPRESENTANTE LEGAL");
				text(cs, B, 8, 230, 345, "ODONTÓLOGO TRATANTE");
				text(cs, B, 8, 410, 345, "TESTIGO (OPCIONAL)");
				for (int x : new int[] { 50, 230, 410 }) {
					text(cs, F, 8, x, 370, "Nombre:");
					hline(cs, x + 40, x + 150, 372);
					text(cs, F, 8, x, 395, "Documento:");
					hline(cs, x + 50, x + 150, 397);
					text(cs, F, 8, x, 425, "Firma:");
					hline(cs, x + 30, x + 150, 440);
				}
				if (square != null) {
					text(cs, B, 11, 60, 283, "DIENTE A TRATAR");
					cs.beginText();
					cs.setFont(square, 9);
					cs.newLineAtOffset(60, PDRectangle.LETTER.getHeight() - 303);
					cs.showText("Arcada:   \u25A0 Superior     \u25A0 Inferior");
					cs.endText();
				}
				text(cs, F, 8, 60, 700, "Texto legal fijo de prueba que jamás debe ser alterado.");
			}
			doc.save(out);
			return out.toByteArray();
		}
		catch (IOException ex) {
			throw new UncheckedIOException(ex);
		}
	}

	/** A system font that has the \u25A0 glyph of the original formats, or null on machines without one. */
	static java.nio.file.Path squareFontFile() {
		for (String f : new String[] { "C:/Windows/Fonts/arial.ttf", "/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf",
				"/usr/share/fonts/dejavu/DejaVuSans.ttf", "/Library/Fonts/Arial Unicode.ttf", "/System/Library/Fonts/Supplemental/Arial.ttf" }) {
			java.nio.file.Path p = java.nio.file.Path.of(f);
			if (java.nio.file.Files.isRegularFile(p)) {
				return p;
			}
		}
		return null;
	}

	public static boolean hasSquareFont() {
		return squareFontFile() != null;
	}

	private static org.apache.pdfbox.pdmodel.font.PDFont squareFont(PDDocument doc) throws IOException {
		java.nio.file.Path p = squareFontFile();
		return p == null ? null : org.apache.pdfbox.pdmodel.font.PDType0Font.load(doc, p.toFile());
	}

	/** The issuing map plus the arch selection (suggested from the tooth of the linked plan item, required). */
	public static FieldMapConfig withArchSelection() {
		FieldMapConfig c = issuanceConfig();
		List<String> sections = new java.util.ArrayList<>(c.sections());
		sections.add(sections.size() - 1, "DIENTE A TRATAR");
		return new FieldMapConfig(sections, c.columns(), c.fields(), c.signatures(), List.of(new FieldMapConfig.SelectionSpec("arcada", "Arcada",
				"DIENTE A TRATAR", true, false, "ARCH_OF_TOOTH", null, List.of(new FieldMapConfig.OptionSpec("SUPERIOR", "Superior", 1, false, false),
						new FieldMapConfig.OptionSpec("INFERIOR", "Inferior", 1, false, false)))));
	}

	private static void text(PDPageContentStream cs, PDType1Font font, float size, float x, float yFromTop, String t) throws IOException {
		cs.beginText();
		cs.setFont(font, size);
		cs.newLineAtOffset(x, PDRectangle.LETTER.getHeight() - yFromTop);
		cs.showText(t);
		cs.endText();
	}

	private static void hline(PDPageContentStream cs, float x0, float x1, float yFromTop) throws IOException {
		cs.setLineWidth(0.5f);
		cs.moveTo(x0, PDRectangle.LETTER.getHeight() - yFromTop);
		cs.lineTo(x1, PDRectangle.LETTER.getHeight() - yFromTop);
		cs.stroke();
	}

	public static FieldMapConfig config() {
		List<String> sections = List.of("DATOS DEL PACIENTE", "ODONTÓLOGO TRATANTE", "FIRMAS");
		List<String> columns = List.of("PACIENTE O REPRESENTANTE", "ODONTÓLOGO TRATANTE", "TESTIGO");
		return new FieldMapConfig(sections, columns, List.of(
				spec("patient.name", "Nombre completo:", "DATOS DEL PACIENTE", null, Participant.PATIENT, Source.PATIENT, true),
				spec("patient.document", "Documento de identidad:", "DATOS DEL PACIENTE", null, Participant.PATIENT, Source.PATIENT, true),
				spec("patient.phone", "Teléfono:", "DATOS DEL PACIENTE", null, Participant.PATIENT, Source.PATIENT, false),
				spec("professional.name", "Nombre:", "ODONTÓLOGO TRATANTE", null, Participant.PROFESSIONAL, Source.PROFESSIONAL, true),
				spec("professional.registry", "Registro profesional:", "ODONTÓLOGO TRATANTE", null, Participant.PROFESSIONAL, Source.PROFESSIONAL, true),
				spec("sign.patient.name", "Nombre:", "FIRMAS", "PACIENTE O REPRESENTANTE", Participant.PATIENT, Source.PATIENT, true),
				spec("sign.patient.document", "Documento:", "FIRMAS", "PACIENTE O REPRESENTANTE", Participant.PATIENT, Source.PATIENT, true),
				spec("sign.professional.name", "Nombre:", "FIRMAS", "ODONTÓLOGO TRATANTE", Participant.PROFESSIONAL, Source.PROFESSIONAL, true),
				spec("sign.professional.document", "Documento:", "FIRMAS", "ODONTÓLOGO TRATANTE", Participant.PROFESSIONAL, Source.PROFESSIONAL, true),
				spec("sign.witness.name", "Nombre:", "FIRMAS", "TESTIGO", Participant.WITNESS, Source.MANUAL, false),
				spec("sign.witness.document", "Documento:", "FIRMAS", "TESTIGO", Participant.WITNESS, Source.MANUAL, false)),
				List.of(new FieldMapConfig.SignatureSpec("signature.patient", "Firma:", "FIRMAS", "PACIENTE O REPRESENTANTE", 1, Participant.PATIENT),
						new FieldMapConfig.SignatureSpec("signature.professional", "Firma:", "FIRMAS", "ODONTÓLOGO TRATANTE", 1, Participant.PROFESSIONAL),
						new FieldMapConfig.SignatureSpec("signature.witness", "Firma:", "FIRMAS", "TESTIGO", 1, Participant.WITNESS)));
	}

	/** The same map with the professional's signature-column blank keyed as the issuing flow fills it (registry). */
	public static FieldMapConfig issuanceConfig() {
		FieldMapConfig c = config();
		List<FieldSpec> fields = c.fields().stream().map(f -> f.key().equals("sign.professional.document")
				? new FieldSpec("sign.professional.registry", f.label(), f.section(), f.column(), f.occurrence(), f.participant(), f.source(), true)
				: f).toList();
		return new FieldMapConfig(c.sections(), c.columns(), fields, c.signatures());
	}

	/** The issuing map plus the clinical record number blank, mandatory or optional. */
	public static FieldMapConfig withRecordNumber(boolean required) {
		FieldMapConfig c = issuanceConfig();
		List<FieldSpec> fields = new java.util.ArrayList<>(c.fields());
		fields.add(spec("record.number", "Historia clínica N.°:", "DATOS DEL PACIENTE", null, Participant.PATIENT, Source.PATIENT, required));
		return new FieldMapConfig(c.sections(), c.columns(), fields, c.signatures());
	}

	/** Same format, but with an optional blank now required: a different reviewed map. */
	public static FieldMapConfig alteredIssuanceConfig() {
		FieldMapConfig c = issuanceConfig();
		List<FieldSpec> fields = c.fields().stream().map(f -> f.key().equals("patient.phone")
				? new FieldSpec(f.key(), f.label(), f.section(), f.column(), f.occurrence(), f.participant(), f.source(), true) : f).toList();
		return new FieldMapConfig(c.sections(), c.columns(), fields, c.signatures());
	}

	private static FieldSpec spec(String key, String label, String section, String column, Participant p, Source s, boolean required) {
		return new FieldSpec(key, label, section, column, 1, p, s, required);
	}
}
