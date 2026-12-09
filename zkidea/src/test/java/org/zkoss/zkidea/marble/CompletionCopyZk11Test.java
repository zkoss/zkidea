package org.zkoss.zkidea.marble;

import com.intellij.codeInsight.completion.CompletionContributor;
import com.intellij.codeInsight.completion.CompletionContributorEP;
import com.intellij.codeInsight.completion.CompletionParameters;
import com.intellij.codeInsight.completion.CompletionResultSet;
import com.intellij.openapi.extensions.DefaultPluginDescriptor;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import org.jetbrains.annotations.NotNull;
import org.zkoss.zkidea.dom.ZkVersionDetector;

import java.util.ArrayList;
import java.util.List;

/**
 * Issue #89: completion runs on a copy of the file, so the ZK version must be found from the
 * copy's element too, or the utility-class completion could never turn on.
 */
public class CompletionCopyZk11Test extends BasePlatformTestCase {

    private static final List<String> OBSERVED = new ArrayList<>();

    /** Records what the real completion pipeline hands a contributor. */
    public static final class ProbeContributor extends CompletionContributor {
        @Override
        public void fillCompletionVariants(@NotNull CompletionParameters parameters,
                                           @NotNull CompletionResultSet result) {
            boolean isCopy = parameters.getPosition().getContainingFile() != parameters.getOriginalFile();
            OBSERVED.add("copy=" + isCopy + " zk11=" + ZkVersionDetector.isZk11(parameters.getPosition()));
        }
    }

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        OBSERVED.clear();
        CompletionContributor.EP.getPoint().registerExtension(new CompletionContributorEP("XML",
                ProbeContributor.class.getName(), new DefaultPluginDescriptor("zkidea-test-probe")),
                getTestRootDisposable());
    }

    public void testPositionInCompletionCopy_isZk11ForZk11Module() throws Exception {
        ZulLibraries.attachZk11(getTestRootDisposable(), getModule(), ZulLibraries.MANIFEST);
        myFixture.configureByText("test.zul", "<div sclass=\"<caret>\"/>");

        myFixture.completeBasic();

        assertEquals(List.of("copy=true zk11=true"), OBSERVED);
    }
}
