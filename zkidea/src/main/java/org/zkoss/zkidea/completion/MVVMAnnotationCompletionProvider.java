/* MVVMAnnotationCompletionProvider.java

	Purpose:
		
	Description:
		
	History:
		12:46 PM 7/24/15, Created by jumperchen

Copyright (C) 2015 Potix Corporation. All Rights Reserved.
*/
package org.zkoss.zkidea.completion;

import java.util.Arrays;
import java.util.List;

import com.intellij.codeInsight.completion.CompletionContributor;
import com.intellij.codeInsight.completion.CompletionParameters;
import com.intellij.codeInsight.completion.CompletionResultSet;
import com.intellij.codeInsight.completion.CompletionUtilCore;
import com.intellij.codeInsight.lookup.LookupElementBuilder;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.xml.XmlAttribute;
import com.intellij.psi.xml.XmlAttributeValue;
import com.intellij.psi.xml.XmlFile;
import com.intellij.psi.xml.XmlTag;
import org.zkoss.zkidea.lang.ZulSchemaProvider;
import org.zkoss.zkidea.dom.ZulDomUtil;

/**
 * Provides code completion suggestions for MVVM annotations in ZK XML files.
 * This class detects the context of ZK MVVM attributes and offers relevant annotation completions
 * (such as @id, @init, @command, etc.)
 *
 * @author jumperchen
 */
public class MVVMAnnotationCompletionProvider extends CompletionContributor {
	@Override
	public void fillCompletionVariants(CompletionParameters parameters, CompletionResultSet result) {
		PsiFile psiFile = parameters.getOriginalFile();
		if(psiFile instanceof XmlFile) {
			if (ZulDomUtil.isZKFile(psiFile)) {
				PsiElement element = parameters.getPosition();
				if (ZulDomUtil.hasViewModel(element)) {
					String text = element.getText();
					PsiElement xmlText = element.getParent();
					if (xmlText instanceof XmlAttributeValue) {
						// result.stopHere();
						final XmlAttribute attribute = (XmlAttribute) xmlText.getParent();
						if (!isZulAttribute(attribute)) {
							return;
						}
						final String name = attribute.getName();
						final String value = element.getText();
						String query =  value.replace(CompletionUtilCore.DUMMY_IDENTIFIER, "");
						String[] strings = query.split(" ");
						if (strings.length > 0) {
							query = strings[strings.length - 1];
						}
						List<String> queryList = Arrays.asList(strings);
						CompletionResultSet completionResultSet = result.withPrefixMatcher(query);

						// TODO: support idspace resolver.
						// get annotation value
						String annotVal = "";
						int end = value.indexOf(CompletionUtilCore.DUMMY_IDENTIFIER);
						if (end > 0) {
							annotVal = value.substring(0, end);
						}
						String[] split = annotVal.split(" ");
						annotVal = split[split.length - 1];

						// Don't suggest annotation names when the cursor is already inside
						// an annotation's parentheses (e.g. inside @command(...)).
						if (isInsideAnnotationBody(annotVal)) {
							return;
						}

						if (ZulDomUtil.VIEW_MODEL.equals(name)) {
							for (String annot : new String[] {"@id", "@init"}) {
								addElement(completionResultSet, queryList, annot);
							}
						} else {

							// event type
							if (name != null && name.startsWith("on")) {
								addElement(completionResultSet, queryList, "@command");
								addElement(completionResultSet, queryList, "@global-command");
							} else {
								addElement(completionResultSet, queryList, "@init");
								addElement(completionResultSet, queryList, "@load");
								addElement(completionResultSet, queryList, "@bind");
								addElement(completionResultSet, queryList, "@save");
								addElement(completionResultSet, queryList, "@ref");
								addElement(completionResultSet, queryList, "@converter");
								addElement(completionResultSet, queryList, "@validator");
								addElement(completionResultSet, queryList, "@template");
							}
						}
					}
				}
			}
		}
	}
	/**
	 * Returns {@code true} when the attribute belongs to a ZUL tag and is itself not
	 * namespace-prefixed. MVVM annotations are meaningless on tags of other namespaces
	 * (e.g. native, foreign) and on prefixed attributes such as {@code w:} or {@code ca:}.
	 * A tag without any {@code xmlns} has an empty namespace, which is how most ZUL files look.
	 */
	private static boolean isZulAttribute(XmlAttribute attribute) {
		if (!attribute.getNamespacePrefix().isEmpty()) {
			return false;
		}
		XmlTag tag = attribute.getParent();
		String namespace = tag == null ? "" : tag.getNamespace();
		return namespace.isEmpty() || ZulSchemaProvider.ZUL_SCHEMA_URL.equals(namespace);
	}

	/**
	 * Returns {@code true} when {@code annotVal} (the attribute-value text before the
	 * cursor) has more open parentheses than close parentheses, i.e. the cursor is
	 * currently inside an annotation's argument list such as {@code @command(} or
	 * {@code @load(vm.}.  In that position annotation names are not valid completions.
	 */
	public static boolean isInsideAnnotationBody(String annotVal) {
		int depth = 0;
		for (int i = 0; i < annotVal.length(); i++) {
			char c = annotVal.charAt(i);
			if (c == '(') depth++;
			else if (c == ')') depth--;
		}
		return depth > 0;
	}

	private boolean addElement(CompletionResultSet resultSet, List<String> queryList, String annotation) {
		for (String query : queryList)
			if (query.startsWith(annotation))
				return false;

		resultSet.addElement(LookupElementBuilder.create(annotation + "()"));
		return true;
	}
}
