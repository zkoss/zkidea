package org.zkoss.zkpreview;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * {@code --classpath-file} exists because a long inline {@code --classpath} overflows the Windows
 * command-line limit (issue #75). The file holds one entry per line, so paths with spaces or
 * backslashes need no quoting or escaping.
 */
class MainClasspathArgumentTest {

    @TempDir
    Path tempDir;

    @Test
    void readsOneEntryPerLineFromTheClasspathFile() throws IOException {
        Path file = tempDir.resolve("classpath.txt");
        Files.writeString(file, "C:\\Program Files\\zk\\zk.jar\n\n/opt/my libs/zul.jar\r\n  \n",
                StandardCharsets.UTF_8);

        List<File> entries = Main.classpathEntries(Map.of("classpath-file", file.toString()));

        assertEquals(List.of(new File("C:\\Program Files\\zk\\zk.jar"), new File("/opt/my libs/zul.jar")), entries);
    }

    @Test
    void stillAcceptsAnInlineClasspath() throws IOException {
        String inline = "a.jar" + File.pathSeparator + "b.jar";

        assertEquals(List.of(new File("a.jar"), new File("b.jar")),
                Main.classpathEntries(Map.of("classpath", inline)));
    }

    @Test
    void rejectsAMissingClasspathArgument() {
        assertThrows(IllegalArgumentException.class, () -> Main.classpathEntries(Map.of()));
    }
}
