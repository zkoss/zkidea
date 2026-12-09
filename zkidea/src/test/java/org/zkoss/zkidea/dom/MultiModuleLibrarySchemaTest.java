package org.zkoss.zkidea.dom;

import com.intellij.codeInsight.daemon.impl.HighlightInfo;
import com.intellij.lang.annotation.HighlightSeverity;
import com.intellij.openapi.module.Module;
import com.intellij.openapi.module.ModuleUtilCore;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.testFramework.PsiTestUtil;
import com.intellij.testFramework.UsefulTestCase;
import com.intellij.testFramework.builders.EmptyModuleFixtureBuilder;
import com.intellij.testFramework.fixtures.CodeInsightTestFixture;
import com.intellij.testFramework.fixtures.IdeaProjectTestFixture;
import com.intellij.testFramework.fixtures.IdeaTestFixtureFactory;
import com.intellij.testFramework.fixtures.ModuleFixture;
import com.intellij.testFramework.fixtures.TestFixtureBuilder;

import java.io.File;
import java.util.List;
import java.util.stream.Collectors;

import static org.zkoss.zkidea.dom.ZkSchemaLibraries.NEW;
import static org.zkoss.zkidea.dom.ZkSchemaLibraries.OLD;

/**
 * Issue #96 AC-5: two modules of one project on different ZK versions. The same tag is checked
 * against each file's own module library, with both files open. Needs a heavy project, since a
 * light one has a single module.
 */
public class MultiModuleLibrarySchemaTest extends UsefulTestCase {

    // A declared namespace: without one no unknown tag is reported (see LibrarySchemaCompletionTest).
    private static final String ZK_WITH_CODEEDITOR =
            "<zk xmlns=\"http://www.zkoss.org/2005/zul\">\n  <codeeditor/>\n</zk>\n";

    private CodeInsightTestFixture myFixture;
    private ModuleFixture myOldModule;
    private ModuleFixture myNewModule;

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        TestFixtureBuilder<IdeaProjectTestFixture> projectBuilder =
                IdeaTestFixtureFactory.getFixtureFactory().createFixtureBuilder(getName());
        myFixture = IdeaTestFixtureFactory.getFixtureFactory().createCodeInsightFixture(projectBuilder.getFixture());
        myOldModule = addModule(projectBuilder, "old");
        myNewModule = addModule(projectBuilder, "new");
        myFixture.setUp();

        ZkSchemaLibraries.allowAccess(getTestRootDisposable());
        // The project is created for this test alone, so the libraries leave with it.
        PsiTestUtil.addLibrary(myOldModule.getModule(), "zul-" + OLD, ZkSchemaLibraries.dir(), OLD);
        PsiTestUtil.addLibrary(myNewModule.getModule(), "zul-" + NEW, ZkSchemaLibraries.dir(), NEW);
    }

    @Override
    protected void tearDown() throws Exception {
        try {
            myFixture.tearDown();
        } catch (Throwable e) {
            addSuppressedException(e);
        } finally {
            myFixture = null;
            myOldModule = null;
            myNewModule = null;
            super.tearDown();
        }
    }

    public void testSameTag_followsEachFilesModule() {
        VirtualFile oldPage = myFixture.addFileToProject("old/index.zul", ZK_WITH_CODEEDITOR).getVirtualFile();
        VirtualFile newPage = myFixture.addFileToProject("new/index.zul", ZK_WITH_CODEEDITOR).getVirtualFile();
        assertModule(myOldModule.getModule(), oldPage);
        assertModule(myNewModule.getModule(), newPage);

        myFixture.configureFromExistingVirtualFile(oldPage);
        assertCodeeditorReported();

        myFixture.configureFromExistingVirtualFile(newPage);
        assertEquals(List.of(), errorDescriptions());

        myFixture.openFileInEditor(oldPage);
        assertCodeeditorReported();
    }

    public void testZk11Detection_followsEachModule() {
        assertFalse(ZkVersionDetector.isZk11(myOldModule.getModule()));
        assertTrue(ZkVersionDetector.isZk11(myNewModule.getModule()));
    }

    private ModuleFixture addModule(TestFixtureBuilder<IdeaProjectTestFixture> projectBuilder, String name) {
        String root = myFixture.getTempDirPath() + "/" + name;
        assertTrue(new File(root).mkdirs());
        EmptyModuleFixtureBuilder<?> moduleBuilder = projectBuilder.addModule(EmptyModuleFixtureBuilder.class);
        moduleBuilder.addContentRoot(root);
        return moduleBuilder.getFixture();
    }

    private void assertModule(Module expected, VirtualFile file) {
        assertEquals(expected, ModuleUtilCore.findModuleForFile(file, myFixture.getProject()));
    }

    private void assertCodeeditorReported() {
        List<String> errors = errorDescriptions();
        assertTrue("expected an error naming codeeditor, got " + errors,
                errors.stream().anyMatch(error -> error.contains("codeeditor")));
    }

    private List<String> errorDescriptions() {
        return myFixture.doHighlighting().stream()
                .filter(info -> info.getSeverity() == HighlightSeverity.ERROR)
                .map(HighlightInfo::getDescription)
                .collect(Collectors.toList());
    }
}
