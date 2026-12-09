package org.zkoss.zkidea.inspection;

import com.intellij.codeInspection.InspectionManager;
import com.intellij.codeInspection.LocalInspectionTool;
import com.intellij.codeInspection.ProblemDescriptor;
import com.intellij.codeInspection.ProblemHighlightType;
import com.intellij.lang.injection.InjectedLanguageManager;
import com.intellij.openapi.util.TextRange;
import com.intellij.openapi.util.io.FileUtilRt;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.util.PsiTreeUtil;
import com.intellij.psi.xml.XmlAttribute;
import com.intellij.psi.xml.XmlAttributeValue;
import com.intellij.psi.xml.XmlFile;
import com.intellij.psi.xml.XmlTag;
import com.intellij.psi.xml.XmlText;
import org.jetbrains.annotations.NotNull;
import org.zkoss.zkidea.dom.ZkVersionDetector;
import org.zkoss.zkidea.lang.ZulFileType;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Flags CSS variables that ZK 11 renamed, in a ZK 11 module only (issue #93): anywhere in a
 * {@code .css} file, and in the {@code style} attributes and {@code <style>} content of a ZUL
 * file.
 *
 * <p>Works on text, not on CSS PSI, which IntelliJ Community does not have: a {@code .css} file
 * may be plain text, TextMate or CSS PSI depending on the IDE, so it is told by its extension.
 */
public final class ZkRenamedCssVariableInspection extends LocalInspectionTool {

	private static final String CSS_EXTENSION = "css";
	private static final String STYLE = "style";

	/**
	 * A whole variable name. An old name is often a prefix of its new one, as
	 * {@code --zk-menu-background} is of {@code --zk-menu-background-color}, so no substring match.
	 */
	static final Pattern ZK_VARIABLE = Pattern.compile("(?<![\\w-])--zk-[\\w-]+");

	@Override
	public ProblemDescriptor @NotNull [] checkFile(@NotNull PsiFile file,
			@NotNull InspectionManager manager, boolean isOnTheFly) {
		// Where an IDE injects CSS into a ZUL style attribute, the host file already covers it.
		if (InjectedLanguageManager.getInstance(file.getProject()).isInjectedFragment(file)) {
			return ProblemDescriptor.EMPTY_ARRAY;
		}
		boolean holdsCss = isCssFile(file) || isZulFile(file);
		if (!holdsCss || !ZkVersionDetector.isZk11(file)) {
			return ProblemDescriptor.EMPTY_ARRAY;
		}
		return findStyleSources(file).stream()
				.flatMap(source -> findRenamedVariables(source, manager, isOnTheFly).stream())
				.toArray(ProblemDescriptor[]::new);
	}

	private static boolean isCssFile(@NotNull PsiFile file) {
		return CSS_EXTENSION.equalsIgnoreCase(FileUtilRt.getExtension(file.getName()));
	}

	/** A {@code .zul} page; not {@code zk.xml} or {@code lang-addon.xml}, which hold no styles. */
	private static boolean isZulFile(@NotNull PsiFile file) {
		return file instanceof XmlFile
				&& ZulFileType.EXTENSION.equalsIgnoreCase(FileUtilRt.getExtension(file.getName()));
	}

	/** The elements whose text is CSS: a whole {@code .css} file, or the style parts of a ZUL. */
	@NotNull
	private static List<PsiElement> findStyleSources(@NotNull PsiFile file) {
		if (isCssFile(file)) {
			return List.of(file);
		}
		List<PsiElement> sources = new ArrayList<>(findStyleAttributeValues(file));
		sources.addAll(findStyleElementTexts(file));
		return sources;
	}

	@NotNull
	private static List<XmlAttributeValue> findStyleAttributeValues(@NotNull PsiFile file) {
		List<XmlAttributeValue> styleValues = new ArrayList<>();
		for (XmlAttribute attribute : PsiTreeUtil.findChildrenOfType(file, XmlAttribute.class)) {
			XmlAttributeValue styleValue = attribute.getValueElement();
			if (STYLE.equals(attribute.getLocalName()) && styleValue != null) {
				styleValues.add(styleValue);
			}
		}
		return styleValues;
	}

	@NotNull
	private static List<XmlText> findStyleElementTexts(@NotNull PsiFile file) {
		List<XmlText> styleTexts = new ArrayList<>();
		for (XmlTag tag : PsiTreeUtil.findChildrenOfType(file, XmlTag.class)) {
			if (STYLE.equals(tag.getLocalName())) {
				styleTexts.addAll(Arrays.asList(tag.getValue().getTextElements()));
			}
		}
		return styleTexts;
	}

	@NotNull
	private static List<ProblemDescriptor> findRenamedVariables(@NotNull PsiElement source,
			@NotNull InspectionManager manager, boolean isOnTheFly) {
		List<ProblemDescriptor> problems = new ArrayList<>();
		Matcher variable = ZK_VARIABLE.matcher(source.getText());
		while (variable.find()) {
			Optional<String> newName = RenamedCssVariables.newNameOf(variable.group());
			if (newName.isEmpty()) {
				continue;
			}
			TextRange oldName = new TextRange(variable.start(), variable.end());
			problems.add(manager.createProblemDescriptor(source, oldName,
					"Renamed in ZK 11 to '" + newName.get() + "'",
					ProblemHighlightType.GENERIC_ERROR_OR_WARNING, isOnTheFly,
					new ReplaceRenamedCssVariableFix(variable.group(), newName.get())));
		}
		return problems;
	}
}
