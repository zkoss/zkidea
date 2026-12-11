package org.zkoss.zkidea.completion;

import com.google.gson.Gson;
import com.google.gson.JsonParseException;
import org.jetbrains.annotations.NotNull;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * The attribute names {@code <custom-attributes>} accepts (issue #65), read once from the bundled
 * {@code custom-attributes.json}. That file is generated from the ZK documentation by
 * {@code tool/custom-attributes/generate_catalog.py}; edit the generator, not the file.
 */
final class CustomAttributesCatalog {

    private static final String CATALOG_FILE = "custom-attributes.json";

    private CustomAttributesCatalog() {
    }

    /** The element's own attributes: {@code scope}, {@code composite}, {@code if}, {@code unless}. */
    @NotNull
    static List<CustomAttribute> elementAttributes() {
        return Bundled.ELEMENT_ATTRIBUTES;
    }

    /** The library properties settable at page or component scope, by name. */
    @NotNull
    static List<CustomAttribute> libraryProperties() {
        return Bundled.LIBRARY_PROPERTIES;
    }

    @NotNull
    static Optional<CustomAttribute> find(@NotNull String name) {
        return Stream.concat(elementAttributes().stream(), libraryProperties().stream())
                .filter(attribute -> attribute.name().equals(name))
                .findFirst();
    }

    /** The bundled catalog, read on first use. */
    private static final class Bundled {

        private static final CatalogJson CATALOG = load();
        static final List<CustomAttribute> ELEMENT_ATTRIBUTES = toAttributes(CATALOG.elementAttributes());
        static final List<CustomAttribute> LIBRARY_PROPERTIES = toAttributes(CATALOG.libraryProperties());

        private static CatalogJson load() {
            try (InputStream stream = CustomAttributesCatalog.class.getResourceAsStream(CATALOG_FILE)) {
                if (stream == null) {
                    throw new IllegalStateException("The plugin has no " + CATALOG_FILE);
                }
                String json = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
                return new Gson().fromJson(json, CatalogJson.class);
            } catch (IOException | JsonParseException e) {
                throw new IllegalStateException("Cannot read the bundled " + CATALOG_FILE, e);
            }
        }

        private static List<CustomAttribute> toAttributes(List<EntryJson> entries) {
            return entries.stream().map(Bundled::toAttribute).toList();
        }

        private static CustomAttribute toAttribute(EntryJson entry) {
            return new CustomAttribute(entry.name(), CustomAttribute.ValueKind.valueOf(entry.kind()),
                    List.copyOf(entry.values()), Optional.ofNullable(entry.defaultValue()),
                    Optional.ofNullable(entry.since()), entry.ee(), Optional.ofNullable(entry.note()));
        }
    }

    /** The JSON shape; {@code source}, {@code generatedBy} and {@code docPath} are for people only. */
    private record CatalogJson(List<EntryJson> elementAttributes, List<EntryJson> libraryProperties) {
    }

    private record EntryJson(String name, String kind, List<String> values, String defaultValue,
                             String since, boolean ee, String note) {
    }
}
