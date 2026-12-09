package org.zkoss.zkidea.marble;

import com.google.gson.Gson;
import com.google.gson.JsonParseException;
import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.util.Key;
import com.intellij.openapi.vfs.VfsUtilCore;
import com.intellij.openapi.vfs.VirtualFile;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Reads utility-class manifests ({@code web/zul/css/utility-classes.json}): the one in a project
 * jar, cached on that file, and the copy bundled in the plugin (taken from {@code zul-11.0.0-Beta}).
 */
final class UtilityClassManifests {

    private static final Logger LOG = Logger.getInstance(UtilityClassManifests.class);

    private static final int SUPPORTED_SCHEMA_VERSION = 1;

    private static final String BUNDLED_MANIFEST = "utility-classes.json";

    private static final Key<ParsedManifest> PARSED_KEY = Key.create("zkidea.parsedUtilityClassManifest");

    private UtilityClassManifests() {
    }

    /**
     * The catalog of a project jar's manifest, parsed once per file content and shared by every
     * module using that jar. An invalid manifest gives none and is logged once; the bundled list
     * does not stand in for it, since the project jar is there and says something else. A manifest
     * that cannot be read gives none too, but is read again next time: the jar may still be downloading.
     */
    @NotNull
    static synchronized Optional<UtilityClassCatalog> load(@NotNull VirtualFile manifest) {
        // Kept as plain user data: the platform forbids a CachedValue on a VirtualFile.
        ParsedManifest parsed = manifest.getUserData(PARSED_KEY);
        if (parsed != null && parsed.modificationStamp() == manifest.getModificationStamp()) {
            return parsed.catalog();
        }
        // The stamp before the read, so content changed during the read is not cached as current.
        long stamp = manifest.getModificationStamp();
        String text;
        try {
            text = VfsUtilCore.loadText(manifest);
        } catch (IOException e) {
            LOG.warn("Cannot read the utility-class manifest " + manifest.getPath() + ": " + e.getMessage());
            return Optional.empty();
        }
        parsed = new ParsedManifest(stamp, parseCatalog(manifest, text));
        manifest.putUserData(PARSED_KEY, parsed);
        return parsed.catalog();
    }

    @NotNull
    static UtilityClassCatalog bundled() {
        return Bundled.CATALOG;
    }

    @NotNull
    private static Optional<UtilityClassCatalog> parseCatalog(@NotNull VirtualFile manifest, @NotNull String text) {
        try {
            return Optional.of(new UtilityClassCatalog(UtilityClassCatalog.Source.PROJECT_JAR, parse(text)));
        } catch (JsonParseException | ManifestFormatException e) {
            LOG.warn("Ignoring the utility-class manifest " + manifest.getPath() + ": " + e.getMessage());
            return Optional.empty();
        }
    }

    @NotNull
    private static Map<String, UtilityClass> parse(@NotNull String json) throws ManifestFormatException {
        ManifestJson manifest = new Gson().fromJson(json, ManifestJson.class);
        if (manifest == null || manifest.classes() == null) {
            throw new ManifestFormatException("no \"classes\" list");
        }
        if (manifest.schemaVersion() == null || manifest.schemaVersion() != SUPPORTED_SCHEMA_VERSION) {
            throw new ManifestFormatException("unsupported schemaVersion " + manifest.schemaVersion());
        }
        Map<String, UtilityClass> byName = new LinkedHashMap<>();
        for (EntryJson entry : manifest.classes()) {
            UtilityClass utilityClass = toUtilityClass(entry);
            byName.put(utilityClass.name(), utilityClass);
        }
        return byName;
    }

    @NotNull
    private static UtilityClass toUtilityClass(@Nullable EntryJson entry) throws ManifestFormatException {
        if (entry == null || entry.name() == null || entry.category() == null || entry.css() == null) {
            throw new ManifestFormatException("an entry lacks name, category or css: " + entry);
        }
        if (entry.inputs() != null && entry.inputs().contains(null)) {
            throw new ManifestFormatException("\"inputs\" of " + entry.name() + " holds null");
        }
        List<String> inputs = entry.inputs() == null ? List.of() : List.copyOf(entry.inputs());
        return new UtilityClass(entry.name(), entry.category(), entry.css(),
                Optional.ofNullable(entry.media()), Optional.ofNullable(entry.selector()), inputs);
    }

    /** The bundled list, read on first use. */
    private static final class Bundled {

        static final UtilityClassCatalog CATALOG = load();

        private static UtilityClassCatalog load() {
            try (InputStream stream = UtilityClassManifests.class.getResourceAsStream(BUNDLED_MANIFEST)) {
                if (stream == null) {
                    throw new IllegalStateException("The plugin has no " + BUNDLED_MANIFEST);
                }
                String json = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
                return new UtilityClassCatalog(UtilityClassCatalog.Source.BUNDLED, parse(json));
            } catch (IOException | JsonParseException | ManifestFormatException e) {
                throw new IllegalStateException("Cannot read the bundled " + BUNDLED_MANIFEST, e);
            }
        }
    }

    private record ParsedManifest(long modificationStamp, Optional<UtilityClassCatalog> catalog) {
    }

    /** The JSON shape; fields the plugin does not use are left out. */
    private record ManifestJson(Integer schemaVersion, List<EntryJson> classes) {
    }

    private record EntryJson(String name, String category, String css,
                             String media, String selector, List<String> inputs) {
    }

    private static final class ManifestFormatException extends Exception {
        ManifestFormatException(String message) {
            super(message);
        }
    }
}
