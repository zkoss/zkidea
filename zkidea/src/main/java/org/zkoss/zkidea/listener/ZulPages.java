package org.zkoss.zkidea.listener;

import java.util.Set;

import com.intellij.openapi.util.io.FileUtilRt;
import com.intellij.psi.PsiFile;
import com.intellij.psi.xml.XmlFile;

/** Tells a ZUL page apart from the other ZK files. */
final class ZulPages {

    private static final Set<String> PAGE_EXTENSIONS = Set.of("zul", "zhtml");

    private ZulPages() {
    }

    /**
     * Returns whether {@code file} is a {@code .zul} or {@code .zhtml} XML file. Unlike
     * {@code ZulDomUtil.isZKFile}, this rejects {@code zk.xml} and {@code lang-addon.xml}.
     */
    static boolean isZulPage(PsiFile file) {
        return file instanceof XmlFile
                && PAGE_EXTENSIONS.contains(FileUtilRt.getExtension(file.getName()).toLowerCase());
    }
}
