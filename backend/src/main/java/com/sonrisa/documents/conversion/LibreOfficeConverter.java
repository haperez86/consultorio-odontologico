package com.sonrisa.documents.conversion;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import com.sonrisa.documents.conversion.ConversionException.Reason;
import com.sonrisa.documents.importer.DocxLimits;
import com.sonrisa.documents.importer.DocxPackageValidator;
import com.sonrisa.documents.importer.InvalidDocxException;

/**
 * Converts a DOCX to PDF with a headless LibreOffice. Reliability over speed:
 * <ul>
 * <li>the input is validated first (an empty or non-DOCX file never reaches the engine);</li>
 * <li>one external process per document, with its own throw-away profile, so nothing is reused after a failure;</li>
 * <li>a hard timeout kills the whole process tree; concurrency is capped by a semaphore;</li>
 * <li>the temporary directory is always removed;</li>
 * <li>the PDF is verified: real PDF, at least one page and the text of the DOCX present.</li>
 * </ul>
 * It never runs {@code soffice --version} (it can hang on Windows) and never touches the user's own LibreOffice profile.
 */
@Component
public class LibreOfficeConverter {

	private static final Logger log = LoggerFactory.getLogger(LibreOfficeConverter.class);

	private final ConversionProperties props;
	private final DocxLimits limits;
	private final Semaphore slots;
	private volatile Path engine;
	/** Warmed LibreOffice profile (a few hundred KB) copied afresh for every document: ~3x faster than a cold profile. */
	private volatile Map<String, byte[]> profileSeed;

	@org.springframework.beans.factory.annotation.Autowired
	public LibreOfficeConverter(ConversionProperties props) {
		this(props, DocxLimits.defaults());
	}

	LibreOfficeConverter(ConversionProperties props, DocxLimits limits) {
		this.props = props;
		this.limits = limits;
		this.slots = new Semaphore(props.maxConcurrent(), true);
	}

	/** True when a LibreOffice executable was found; does not start it. */
	public boolean isAvailable() {
		return locateEngine() != null;
	}

	public ConvertedPdf convert(byte[] docx) {
		DocxPackageValidator.Inspection input;
		try {
			input = DocxPackageValidator.inspect(docx, limits);
		}
		catch (InvalidDocxException ex) {
			throw new ConversionException(Reason.INVALID_INPUT, "The file is not an acceptable DOCX (" + ex.reason() + ").", ex);
		}
		Path soffice = locateEngine();
		if (soffice == null) {
			throw new ConversionException(Reason.ENGINE_UNAVAILABLE, "LibreOffice is not available on this server.");
		}
		boolean acquired = false;
		try {
			acquired = slots.tryAcquire(props.queueWait().toMillis(), TimeUnit.MILLISECONDS);
		}
		catch (InterruptedException ex) {
			Thread.currentThread().interrupt();
			throw new ConversionException(Reason.BUSY, "The conversion was interrupted.", ex);
		}
		if (!acquired) {
			throw new ConversionException(Reason.BUSY, "The conversion service is busy; try again.");
		}
		Path work = null;
		try {
			work = Files.createTempDirectory(baseDir(), "sonrisa-conv-");
			Path in = work.resolve("document.docx");
			Files.write(in, docx);
			Path out = work.resolve("out");
			Files.createDirectory(out);
			long start = System.nanoTime();
			Path profile = work.resolve("profile");
			Map<String, byte[]> seed = profileSeed;
			if (seed != null) {
				writeSeed(seed, profile);
			}
			try {
				runEngine(soffice, in, out, profile);
			}
			catch (ConversionException ex) {
				if (seed != null) {
					profileSeed = null; // never keep a seed that just failed: the next document starts cold
				}
				throw ex;
			}
			Duration elapsed = Duration.ofNanos(System.nanoTime() - start);
			Path pdfFile = out.resolve("document.pdf");
			if (!Files.isRegularFile(pdfFile) || Files.size(pdfFile) == 0) {
				throw new ConversionException(Reason.ENGINE_FAILED, "LibreOffice did not produce a PDF.");
			}
			byte[] pdf = Files.readAllBytes(pdfFile);
			PdfVerifier.Verified verified = PdfVerifier.verify(pdf, input.visibleText());
			if (seed == null && profileSeed == null) {
				profileSeed = captureSeed(profile); // only from a conversion whose PDF was verified
			}
			return new ConvertedPdf(pdf, DocxPackageValidator.sha256(pdf), input.sha256(), verified.pages(),
					verified.coverage(), elapsed);
		}
		catch (IOException ex) {
			throw new ConversionException(Reason.ENGINE_FAILED, "The conversion workspace failed.", ex);
		}
		finally {
			slots.release();
			if (work != null) {
				deleteQuietly(work);
			}
		}
	}

	private void runEngine(Path soffice, Path in, Path outDir, Path profile) throws IOException {
		List<String> cmd = List.of(soffice.toString(), "--headless", "--norestore", "--nolockcheck", "--nodefault",
				"--nologo", "-env:UserInstallation=" + profile.toUri(), "--convert-to", "pdf:writer_pdf_Export",
				"--outdir", outDir.toString(), in.toString());
		Process process = new ProcessBuilder(cmd).redirectErrorStream(true)
				.redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
		try {
			if (!process.waitFor(props.timeout().toMillis(), TimeUnit.MILLISECONDS)) {
				killTree(process);
				throw new ConversionException(Reason.TIMEOUT, "The conversion exceeded the time limit.");
			}
			if (process.exitValue() != 0) {
				throw new ConversionException(Reason.ENGINE_FAILED, "LibreOffice failed (exit " + process.exitValue() + ").");
			}
		}
		catch (InterruptedException ex) {
			killTree(process);
			Thread.currentThread().interrupt();
			throw new ConversionException(Reason.ENGINE_FAILED, "The conversion was interrupted.", ex);
		}
		finally {
			if (process.isAlive()) {
				killTree(process);
			}
		}
	}

	/** Kills this process and every descendant (soffice.exe spawns soffice.bin). Only our own tree, never by name. */
	private static void killTree(Process process) {
		ProcessHandle root = process.toHandle();
		List<ProcessHandle> all = new ArrayList<>(root.descendants().toList());
		all.add(root);
		all.forEach(ProcessHandle::destroyForcibly);
		try {
			process.waitFor(10, TimeUnit.SECONDS);
		}
		catch (InterruptedException ex) {
			Thread.currentThread().interrupt();
		}
	}

	private static void writeSeed(Map<String, byte[]> seed, Path profile) throws IOException {
		for (Map.Entry<String, byte[]> e : seed.entrySet()) {
			Path target = profile.resolve(e.getKey());
			Files.createDirectories(target.getParent());
			Files.write(target, e.getValue());
		}
	}

	private static Map<String, byte[]> captureSeed(Path profile) {
		Map<String, byte[]> files = new LinkedHashMap<>();
		try (Stream<Path> walk = Files.walk(profile)) {
			for (Path p : (Iterable<Path>) walk.filter(Files::isRegularFile)::iterator) {
				String name = p.getFileName().toString();
				if (name.equals(".lock") || name.endsWith(".lock") || Files.size(p) > 2_000_000) {
					continue;
				}
				files.put(profile.relativize(p).toString(), Files.readAllBytes(p));
			}
		}
		catch (IOException | RuntimeException ex) {
			return null;
		}
		return files.isEmpty() || files.size() > 500 ? null : Map.copyOf(files);
	}

	private Path baseDir() throws IOException {
		if (props.workDir() == null || props.workDir().isBlank()) {
			return Path.of(System.getProperty("java.io.tmpdir"));
		}
		Path dir = Path.of(props.workDir());
		Files.createDirectories(dir);
		return dir;
	}

	private static void deleteQuietly(Path dir) {
		for (int attempt = 0; attempt < 10; attempt++) {
			try (Stream<Path> walk = Files.walk(dir)) {
				walk.sorted(Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
			}
			catch (IOException ignored) {
				// retried below
			}
			if (!Files.exists(dir)) {
				return;
			}
			try {
				Thread.sleep(200);
			}
			catch (InterruptedException ex) {
				Thread.currentThread().interrupt();
				break;
			}
		}
		log.warn("Conversion workspace could not be fully removed: {}", dir.getFileName());
	}

	private Path locateEngine() {
		Path cached = engine;
		if (cached != null && Files.isExecutable(cached)) {
			return cached;
		}
		List<Path> candidates = new ArrayList<>();
		if (props.sofficePath() != null && !props.sofficePath().isBlank()) {
			candidates.add(Path.of(props.sofficePath()));
		}
		candidates.add(Path.of("C:\\Program Files\\LibreOffice\\program\\soffice.exe"));
		candidates.add(Path.of("/opt/libreoffice26.8/program/soffice"));
		candidates.add(Path.of("/usr/lib/libreoffice/program/soffice"));
		candidates.add(Path.of("/usr/bin/soffice"));
		String path = System.getenv("PATH");
		if (path != null) {
			for (String dir : path.split(java.io.File.pathSeparator)) {
				candidates.add(Path.of(dir, "soffice"));
				candidates.add(Path.of(dir, "soffice.exe"));
			}
		}
		for (Path c : candidates) {
			try {
				if (Files.isRegularFile(c) && Files.isExecutable(c)) {
					engine = c;
					return c;
				}
			}
			catch (RuntimeException ignored) {
				// invalid path entry
			}
		}
		return null;
	}
}
