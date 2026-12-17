package com.sonrisa.documents.overlay;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.List;
import java.util.Map;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.springframework.stereotype.Component;

import com.sonrisa.documents.overlay.PdfFieldWriter.DrawnValue;

/**
 * Base PDF + field map + values → the same PDF with the blanks filled in place. Fails (never silently degrades) when a
 * required value is missing, a field cannot be located, a value does not fit, or the result does not verify.
 */
@Component
public class FieldFiller {

	/** @param placements where each configured field is; useful for the dentist's review screen */
	public record Filled(byte[] pdf, List<FieldPlacement> placements, List<DrawnValue> drawn) {
	}

	/** Analyzes the base PDF once per template version: the dentist reviews this before approving the template. */
	public List<FieldPlacement> locate(byte[] basePdf, FieldMapConfig config) {
		try (PDDocument doc = Loader.loadPDF(basePdf)) {
			return FieldLocator.locate(GeometryExtractor.extract(doc), config);
		}
		catch (IOException ex) {
			throw new UncheckedIOException(ex);
		}
	}

	/** Where the printed glyph of every selectable option is. */
	public List<SelectionPlacement> locateSelections(byte[] basePdf, FieldMapConfig config) {
		try (PDDocument doc = Loader.loadPDF(basePdf)) {
			return FieldLocator.locateSelections(GeometryExtractor.extract(doc), config);
		}
		catch (IOException ex) {
			throw new UncheckedIOException(ex);
		}
	}

	/**
	 * Fills the blanks and marks the confirmed options.
	 *
	 * @param confirmed group key to the codes of the options the dentist confirmed; nothing is marked that is not in here
	 */
	public Filled fill(byte[] basePdf, FieldMapConfig config, Map<String, String> values, Map<String, java.util.Set<String>> confirmed) {
		Filled filled = fill(basePdf, config, values);
		List<SelectionPlacement> all = locateSelections(basePdf, config); // fails when a glyph is not found, even if none is marked
		List<SelectionPlacement> chosen = all.stream()
				.filter(p -> confirmed.getOrDefault(p.group().key(), java.util.Set.of()).contains(p.option().code())).toList();
		SelectionMarkWriter.Written marked = SelectionMarkWriter.write(filled.pdf(), chosen);
		return new Filled(marked.pdf(), filled.placements(), filled.drawn());
	}

	public Filled fill(byte[] basePdf, FieldMapConfig config, Map<String, String> values) {
		List<FieldPlacement> placements = locate(basePdf, config);
		PdfFieldWriter.Written written = PdfFieldWriter.write(basePdf, placements, values);
		List<String> problems = OverlayVerifier.verify(basePdf, written.pdf(), placements, written.drawn(), values);
		if (!problems.isEmpty()) {
			throw new IllegalStateException("The filled PDF did not verify: " + String.join("; ", problems));
		}
		return new Filled(written.pdf(), placements, written.drawn());
	}

	/** Signature areas of the format, validated (empty, big enough). Reviewed by the dentist together with the fields. */
	public List<SignatureArea> locateSignatures(byte[] pdf, FieldMapConfig config) {
		try (PDDocument doc = Loader.loadPDF(pdf)) {
			return FieldLocator.locateSignatures(GeometryExtractor.extract(doc), config);
		}
		catch (IOException ex) {
			throw new UncheckedIOException(ex);
		}
	}

	/** Reports every signature area (compatible, insufficient, occupied, or needing manual review) instead of failing on the first. */
	public List<SignatureAssessment> assessSignatures(byte[] pdf, FieldMapConfig config) {
		try (PDDocument doc = Loader.loadPDF(pdf)) {
			return FieldLocator.assessSignatures(GeometryExtractor.extract(doc), config);
		}
		catch (IOException ex) {
			throw new UncheckedIOException(ex);
		}
	}

	/** Draws the signatures of the participants who already signed, each inside its own area. */
	public PdfSignatureWriter.Written sign(byte[] pdf, FieldMapConfig config, Map<String, byte[]> strokesByAreaKey) {
		return sign(pdf, config, strokesByAreaKey, Map.of());
	}

	/**
	 * @param textMarksByAreaKey for participants who signed through an authenticated session without drawing: the mark that
	 * says so, printed inside their own area
	 */
	public PdfSignatureWriter.Written sign(byte[] pdf, FieldMapConfig config, Map<String, byte[]> strokesByAreaKey,
			Map<String, List<String>> textMarksByAreaKey) {
		List<SignatureArea> areas = locateSignatures(pdf, config);
		List<PdfSignatureWriter.Stamp> stamps = new java.util.ArrayList<>();
		for (Map.Entry<String, byte[]> e : strokesByAreaKey.entrySet()) {
			stamps.add(new PdfSignatureWriter.Stamp(area(areas, e.getKey()), e.getValue()));
		}
		for (Map.Entry<String, List<String>> e : textMarksByAreaKey.entrySet()) {
			stamps.add(PdfSignatureWriter.Stamp.text(area(areas, e.getKey()), e.getValue()));
		}
		return PdfSignatureWriter.write(pdf, stamps);
	}

	private static SignatureArea area(List<SignatureArea> areas, String key) {
		return areas.stream().filter(a -> a.key().equals(key)).findFirst()
				.orElseThrow(() -> new IllegalArgumentException("Unknown signature area: " + key));
	}
}
