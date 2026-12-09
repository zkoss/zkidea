package org.zkoss.zkidea.inspection;

import org.jetbrains.annotations.NotNull;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.stream.Collectors;

/**
 * The CSS variables ZK 11 renamed, old name to new name, as bundled in
 * {@code zk11-renamed-css-variables.properties} (issue #93).
 */
public final class RenamedCssVariables {

	private static final String DATA_FILE = "zk11-renamed-css-variables.properties";
	private static final Map<String, String> NEW_NAMES = load();

	private RenamedCssVariables() {
	}

	/** The ZK 11 name of a whole variable name such as {@code --zk-input-disable-color}. */
	@NotNull
	public static Optional<String> newNameOf(@NotNull String oldName) {
		return Optional.ofNullable(NEW_NAMES.get(oldName));
	}

	@NotNull
	private static Map<String, String> load() {
		Properties renames = new Properties();
		try (InputStream in = RenamedCssVariables.class.getResourceAsStream(DATA_FILE)) {
			if (in == null) {
				throw new IllegalStateException("Missing bundled resource " + DATA_FILE);
			}
			renames.load(in);
		} catch (IOException e) {
			throw new UncheckedIOException("Cannot read bundled resource " + DATA_FILE, e);
		}
		return renames.stringPropertyNames().stream()
				.collect(Collectors.toUnmodifiableMap(name -> name, renames::getProperty));
	}
}
