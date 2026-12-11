package org.zkoss.zkpreview.mockcore;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/**
 * T12 (#116): a project file whose filtered copy cannot be written is left out. The failure must
 * not escape to ZK, which would then skip every classpath {@code zk.xml}, its own theme setup
 * included.
 */
class ClasspathZkXmlTest {

    @Test
    void fileWhoseCopyCannotBeWrittenIsLeftOut(@TempDir Path temp) throws Exception {
        Path zkXml = temp.resolve("zk.xml");
        Files.writeString(zkXml, "<zk><config-name>repro</config-name></zk>");
        URL source = zkXml.toUri().toURL();

        assertTrue(ClasspathZkXml.filteredCopy(source, ProjectZkXmlOverlay::filterClasspathFile, xml -> {
            throw new UncheckedIOException(new IOException("No space left on device"));
        }).isEmpty());
    }
}
