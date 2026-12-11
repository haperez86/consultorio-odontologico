package com.sonrisa.storage.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class FilesystemStorageTest {

	@TempDir
	Path temp;

	private Path root;
	private FilesystemStorage storage;

	@BeforeEach
	void setUp() {
		root = temp.resolve("private-root");
		storage = new FilesystemStorage(root);
	}

	private static InputStream stream(String text) {
		return new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8));
	}

	private List<Path> regularFiles() throws IOException {
		try (Stream<Path> walk = Files.walk(root.toRealPath())) {
			return walk.filter(Files::isRegularFile).toList();
		}
	}

	@Test
	void writesAndReadsBackUnderARandomNameWithoutExtension() throws Exception {
		UUID key = UUID.randomUUID();

		storage.write(key, stream("synthetic bytes"));

		try (InputStream in = storage.open(key)) {
			assertThat(new String(in.readAllBytes(), StandardCharsets.UTF_8)).isEqualTo("synthetic bytes");
		}
		List<Path> files = regularFiles();
		assertThat(files).hasSize(1);
		Path onDisk = files.get(0);
		assertThat(onDisk.getFileName().toString()).isEqualTo(key.toString()).doesNotContain(".");
		assertThat(onDisk.getParent().getFileName().toString()).isEqualTo(key.toString().substring(0, 2));
	}

	@Test
	void confinementRejectsTraversalAndAbsolutePaths() throws Exception {
		Path realRoot = root.toRealPath();

		assertThatThrownBy(() -> FilesystemStorage.confine(realRoot, "../outside"))
				.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> FilesystemStorage.confine(realRoot, "ab/../../outside"))
				.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> FilesystemStorage.confine(realRoot, temp.resolve("other").toString()))
				.isInstanceOf(IllegalArgumentException.class);
		assertThat(FilesystemStorage.confine(realRoot, "ab/cd").startsWith(realRoot)).isTrue();
	}

	@Test
	void aFailingWriteLeavesNothingBehind() throws Exception {
		UUID key = UUID.randomUUID();
		InputStream failing = new InputStream() {
			private int sent;

			@Override
			public int read() throws IOException {
				if (sent++ < 10) {
					return 'x';
				}
				throw new IOException("simulated failure");
			}
		};

		assertThatThrownBy(() -> storage.write(key, failing)).isInstanceOf(IOException.class);

		assertThat(regularFiles()).isEmpty();
		assertThatThrownBy(() -> storage.open(key)).isInstanceOf(NoSuchFileException.class);
	}

	@Test
	void doesNotOverwriteAnExistingKey() throws Exception {
		UUID key = UUID.randomUUID();
		storage.write(key, stream("first"));

		assertThatThrownBy(() -> storage.write(key, stream("second"))).isInstanceOf(IOException.class);

		try (InputStream in = storage.open(key)) {
			assertThat(new String(in.readAllBytes(), StandardCharsets.UTF_8)).isEqualTo("first");
		}
	}

	@Test
	void deleteRemovesTheBytesAndIgnoresMissingKeys() throws Exception {
		UUID key = UUID.randomUUID();
		storage.write(key, stream("x"));

		storage.delete(key);
		storage.delete(UUID.randomUUID());

		assertThat(regularFiles()).isEmpty();
	}

	@Test
	void refusesAFileSymlinkPointingOutsideTheRoot() throws Exception {
		Path secret = Files.writeString(temp.resolve("secret.txt"), "outside");
		UUID key = UUID.randomUUID();
		Path link = root.toRealPath().resolve(key.toString().substring(0, 2)).resolve(key.toString());
		Files.createDirectories(link.getParent());
		assumeSymlinks(link, secret);

		assertThatThrownBy(() -> storage.open(key)).isInstanceOf(IOException.class);
		storage.delete(key);
		assertThat(Files.exists(secret)).isTrue();
	}

	@Test
	void refusesADirectorySymlinkPointingOutsideTheRoot() throws Exception {
		Path outside = Files.createDirectories(temp.resolve("outside-dir"));
		UUID key = UUID.randomUUID();
		Files.writeString(outside.resolve(key.toString()), "outside");
		Path prefixDir = root.toRealPath().resolve(key.toString().substring(0, 2));
		assumeSymlinks(prefixDir, outside);

		assertThatThrownBy(() -> storage.open(key)).isInstanceOf(IOException.class);
		assertThatThrownBy(() -> storage.write(key, stream("x"))).isInstanceOf(IOException.class);
		assertThat(Files.readString(outside.resolve(key.toString()))).isEqualTo("outside");
	}

	@Test
	void rejectsARootInsideApplicationResources() {
		assertThatThrownBy(() -> new FilesystemStorage(temp.resolve("src/main/resources/files")))
				.isInstanceOf(IllegalStateException.class);
		assertThatThrownBy(() -> new FilesystemStorage(temp.resolve("target/classes/files")))
				.isInstanceOf(IllegalStateException.class);
	}

	private static void assumeSymlinks(Path link, Path target) throws IOException {
		try {
			Files.createSymbolicLink(link, target);
		}
		catch (UnsupportedOperationException | IOException | SecurityException ex) {
			assumeTrue(false, "Symbolic links are not available in this environment");
		}
	}
}
