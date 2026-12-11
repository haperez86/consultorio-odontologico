package com.sonrisa.storage.persistence;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.channels.Channels;
import java.nio.channels.FileChannel;
import java.nio.channels.SeekableByteChannel;
import java.nio.file.DirectoryStream;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileAttribute;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.sonrisa.storage.domain.StoragePort;

/**
 * Stores bytes under a configurable private root. On disk a file is {@code <root>/<first 2 hex chars>/<uuid>}:
 * no extension and no user-supplied name. Writes go to a temporary file inside the root and are moved into
 * place atomically. Paths are confined to the root and symbolic links that lead elsewhere are refused.
 */
public final class FilesystemStorage implements StoragePort {

	private static final String TEMP_DIR = ".tmp";
	static final String QUARANTINE_DIR = ".quarantine";

	private final Path root;
	private final Path tempDir;
	private final Path quarantineDir;
	private final boolean posix;

	public FilesystemStorage(Path configuredRoot) {
		Path absolute = configuredRoot.toAbsolutePath().normalize();
		rejectWebLocation(absolute);
		this.posix = absolute.getFileSystem().supportedFileAttributeViews().contains("posix");
		try {
			Files.createDirectories(absolute, directoryAttributes());
			this.root = absolute.toRealPath();
			this.tempDir = root.resolve(TEMP_DIR);
			Files.createDirectories(tempDir, directoryAttributes());
			this.quarantineDir = root.resolve(QUARANTINE_DIR);
		}
		catch (IOException ex) {
			throw new IllegalStateException("Could not prepare the private storage directory", ex);
		}
	}

	/** Resolves {@code relative} under {@code root}, refusing anything that escapes it (e.g. {@code ../x}). */
	static Path confine(Path root, String relative) {
		Path resolved = root.resolve(relative).normalize();
		if (!resolved.startsWith(root)) {
			throw new IllegalArgumentException("Path escapes the storage root");
		}
		return resolved;
	}

	@Override
	public void write(UUID key, InputStream content) throws IOException {
		Path target = pathFor(key);
		Path directory = target.getParent();
		Files.createDirectories(directory, directoryAttributes());
		requireInsideRoot(directory);
		if (Files.exists(target, LinkOption.NOFOLLOW_LINKS)) {
			throw new FileAlreadyExistsException(key.toString());
		}
		Path temp = Files.createTempFile(tempDir, "upload-", ".part");
		try {
			try (FileChannel channel = FileChannel.open(temp, StandardOpenOption.WRITE,
					StandardOpenOption.TRUNCATE_EXISTING);
					OutputStream out = Channels.newOutputStream(channel)) {
				content.transferTo(out);
				channel.force(true);
			}
			restrictToOwner(temp);
			Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE);
		}
		catch (IOException | RuntimeException ex) {
			Files.deleteIfExists(temp);
			throw ex;
		}
	}

	@Override
	public InputStream open(UUID key) throws IOException {
		Path path = pathFor(key);
		if (Files.isSymbolicLink(path)) {
			throw new IOException("Symbolic links are not served");
		}
		// toRealPath throws NoSuchFileException when absent and resolves any link in the directory chain.
		requireInsideRoot(path.toRealPath());
		return Files.newInputStream(path, LinkOption.NOFOLLOW_LINKS);
	}

	@Override
	public SeekableByteChannel openChannel(UUID key) throws IOException {
		Path path = pathFor(key);
		if (Files.isSymbolicLink(path)) {
			throw new IOException("Symbolic links are not served");
		}
		requireInsideRoot(path.toRealPath());
		return Files.newByteChannel(path, StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS);
	}

	@Override
	public Optional<Long> sizeOf(UUID key) throws IOException {
		Path path = pathFor(key);
		try {
			BasicFileAttributes attributes = Files.readAttributes(path, BasicFileAttributes.class,
					LinkOption.NOFOLLOW_LINKS);
			return attributes.isRegularFile() ? Optional.of(attributes.size()) : Optional.empty();
		}
		catch (NoSuchFileException ex) {
			return Optional.empty();
		}
	}

	@Override
	public List<StoredObject> list() throws IOException {
		List<StoredObject> found = new ArrayList<>();
		try (DirectoryStream<Path> shards = Files.newDirectoryStream(root)) {
			for (Path shard : shards) {
				String shardName = shard.getFileName().toString();
				BasicFileAttributes shardAttributes = Files.readAttributes(shard, BasicFileAttributes.class,
						LinkOption.NOFOLLOW_LINKS);
				if (shardName.length() != 2 || !shardAttributes.isDirectory()) {
					continue; // .tmp, .quarantine, links and anything else that is not a shard
				}
				try (DirectoryStream<Path> entries = Files.newDirectoryStream(shard)) {
					for (Path entry : entries) {
						UUID key = parseKey(entry.getFileName().toString());
						if (key == null || !key.toString().startsWith(shardName)) {
							continue;
						}
						BasicFileAttributes attributes = Files.readAttributes(entry, BasicFileAttributes.class,
								LinkOption.NOFOLLOW_LINKS);
						if (attributes.isRegularFile()) {
							found.add(new StoredObject(key, attributes.size(), attributes.lastModifiedTime().toInstant()));
						}
					}
				}
			}
		}
		return found;
	}

	@Override
	public boolean quarantine(UUID key) throws IOException {
		Path source = pathFor(key);
		BasicFileAttributes attributes;
		try {
			attributes = Files.readAttributes(source, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
		}
		catch (NoSuchFileException ex) {
			return false;
		}
		if (!attributes.isRegularFile()) {
			return false;
		}
		requireInsideRoot(source.getParent());
		Files.createDirectories(quarantineDir, directoryAttributes());
		requireInsideRoot(quarantineDir);
		Path target = quarantineDir.resolve(key.toString());
		if (Files.exists(target, LinkOption.NOFOLLOW_LINKS)) {
			return false; // never overwrite an earlier quarantined file
		}
		Files.move(source, target, StandardCopyOption.ATOMIC_MOVE);
		return true;
	}

	private static UUID parseKey(String name) {
		try {
			UUID key = UUID.fromString(name);
			return key.toString().equals(name) ? key : null;
		}
		catch (IllegalArgumentException ex) {
			return null;
		}
	}

	@Override
	public void delete(UUID key) throws IOException {
		// Deleting a symbolic link removes the link itself, never its target.
		Files.deleteIfExists(pathFor(key));
	}

	private Path pathFor(UUID key) {
		String text = key.toString();
		return confine(root, text.substring(0, 2) + "/" + text);
	}

	private void requireInsideRoot(Path path) throws IOException {
		if (!path.toRealPath().startsWith(root)) {
			throw new IOException("Path resolves outside the storage root");
		}
	}

	private FileAttribute<?>[] directoryAttributes() {
		return posix
				? new FileAttribute<?>[] { PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------")) }
				: new FileAttribute<?>[0];
	}

	private void restrictToOwner(Path file) throws IOException {
		if (posix) {
			Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rw-------"));
		}
	}

	/** The root must never sit inside application resources, which could end up served statically. */
	private static void rejectWebLocation(Path absolute) {
		String normalized = absolute.toString().replace('\\', '/').toLowerCase(java.util.Locale.ROOT) + "/";
		if (normalized.contains("/src/main/resources/") || normalized.contains("/target/classes/")
				|| normalized.contains("/static/") || normalized.contains("/webapp/")) {
			throw new IllegalStateException("The storage root must be outside any static or resource directory");
		}
	}
}
