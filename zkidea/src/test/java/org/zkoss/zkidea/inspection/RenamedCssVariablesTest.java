package org.zkoss.zkidea.inspection;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.io.InputStream;
import java.util.Optional;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The bundled "Direct Renames" table of the ZK 10.3 to 11 CSS variable migration guide (issue #93).
 */
class RenamedCssVariablesTest {

    private static final String DATA_FILE = "zk11-renamed-css-variables.properties";
    private static final int DIRECT_RENAMES_ROW_COUNT = 49;

    @Test
    void oldName_mapsToItsNewName() {
        assertEquals(Optional.of("--zk-input-disabled-color"),
                RenamedCssVariables.newNameOf("--zk-input-disable-color"));
        assertEquals(Optional.of("--zk-menu-popup-separator-border-color"),
                RenamedCssVariables.newNameOf("--zk-menu-popup-separator-border"));
        assertEquals(Optional.of("--zk-text-color-inverse"),
                RenamedCssVariables.newNameOf("--zk-text-color-default3"));
    }

    @Test
    void dataFile_holdsEveryDirectRenameRow() throws IOException {
        Properties renames = loadDataFile();

        assertEquals(DIRECT_RENAMES_ROW_COUNT, renames.size());
        for (String oldName : renames.stringPropertyNames()) {
            assertEquals(Optional.of(renames.getProperty(oldName)),
                    RenamedCssVariables.newNameOf(oldName));
        }
    }

    @Test
    void noNewName_isAlsoAnOldName() throws IOException {
        Properties renames = loadDataFile();

        for (String oldName : renames.stringPropertyNames()) {
            String newName = renames.getProperty(oldName);
            assertEquals(Optional.empty(), RenamedCssVariables.newNameOf(newName), newName);
        }
    }

    /** Variables the "New Component-Specific Variables" table only borrows from; they still exist. */
    @ParameterizedTest
    @ValueSource(strings = {"--zk-button-border-radius", "--zk-button-border-width", "--zk-button-hover-color",
            "--zk-checkbox-size", "--zk-input-border-radius"})
    void componentSpecificSource_isNotRenamed(String stillValidName) {
        assertEquals(Optional.empty(), RenamedCssVariables.newNameOf(stillValidName));
    }

    @Test
    void unknownName_isNotRenamed() {
        assertTrue(RenamedCssVariables.newNameOf("--zk-not-a-variable").isEmpty());
    }

    private static Properties loadDataFile() throws IOException {
        Properties renames = new Properties();
        try (InputStream in = RenamedCssVariables.class.getResourceAsStream(DATA_FILE)) {
            renames.load(in);
        }
        return renames;
    }
}
