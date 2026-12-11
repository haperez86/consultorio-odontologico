package com.sonrisa.storage;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.stream.Stream;

import org.springframework.boot.test.util.TestPropertyValues;
import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.event.ContextClosedEvent;

/** Points the private storage at a unique temporary directory outside the repository and removes it afterwards. */
public class StorageRootInitializer implements ApplicationContextInitializer<ConfigurableApplicationContext> {

	@Override
	public void initialize(ConfigurableApplicationContext context) {
		Path root;
		try {
			root = Files.createTempDirectory("sonrisa-it-storage-");
		}
		catch (IOException ex) {
			throw new IllegalStateException("Could not create a temporary storage root");
		}
		TestPropertyValues.of("sonrisa.storage.root=" + root).applyTo(context);
		Runnable cleanup = () -> {
			try (Stream<Path> walk = Files.walk(root)) {
				walk.sorted(Comparator.reverseOrder()).forEach(path -> path.toFile().delete());
			}
			catch (IOException ex) {
				// Best effort: the directory only holds synthetic bytes.
			}
		};
		Runtime.getRuntime().addShutdownHook(new Thread(cleanup, "cleanup-storage-root"));
		context.addApplicationListener(event -> {
			if (event instanceof ContextClosedEvent closed && closed.getApplicationContext() == context) {
				cleanup.run();
			}
		});
	}
}
