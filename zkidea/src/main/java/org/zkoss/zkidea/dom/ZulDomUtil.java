/* ZulDomUtil.java

	Purpose:

	Description:

	History:
		Jul 10 5:48 PM 2015, Created by jumperchen

Copyright (C) 2015 Potix Corporation. All Rights Reserved.

*/
package org.zkoss.zkidea.dom;

import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.TextRange;
import com.intellij.psi.JavaPsiFacade;
import com.intellij.psi.PsiArrayType;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiClassType;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.PsiModifier;
import com.intellij.psi.PsiSubstitutor;
import com.intellij.psi.PsiType;
import com.intellij.psi.search.GlobalSearchScope;
import com.intellij.psi.util.TypeConversionUtil;
import com.intellij.psi.xml.XmlAttribute;
import com.intellij.psi.xml.XmlComment;
import com.intellij.psi.xml.XmlFile;
import com.intellij.psi.xml.XmlTag;
import com.intellij.psi.xml.XmlTagChild;
import com.intellij.psi.xml.XmlText;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.zkoss.zkidea.lang.ZulFileType;
import org.zkoss.zkidea.lang.ZulSchemaProvider;

/**
 * @author by jumperchen
 */
public class ZulDomUtil {
	private static final Logger LOG = Logger.getInstance(ZulDomUtil.class);

	public static String VIEW_MODEL = "viewModel";

	/**
	 * Shared alternation of all recognized ZK binding annotation names.
	 * Used to build {@link #BINDING_CHAIN_EXTRACT_PATTERN} and
	 * {@code ZkBindingReferenceProvider.BINDING_ANNOTATION_PATTERN} from a
	 * single source of truth so the two cannot drift.
	 */
	public static final String BINDING_ANNOTATIONS =
			"load|bind|save|init|command|global-command|converter|validator";

	/**
	 * Extracts the inner content of any recognized ZK binding annotation.
	 * E.g., {@code @load(vm.items)} → group(1) = {@code vm.items}.
	 */
	public static final Pattern BINDING_CHAIN_EXTRACT_PATTERN =
			Pattern.compile("@(?:" + BINDING_ANNOTATIONS + ")\\s*\\(([^)]*)\\)");

	public static final Pattern IDENTIFIER_CHAIN_PATTERN =
			Pattern.compile("[a-zA-Z_]\\w*(?:\\.[a-zA-Z_]\\w*)*");

	private static final Pattern ID_PATTERN =
			Pattern.compile("@id\\s*\\(\\s*['\"]([^'\"]+)['\"]\\s*\\)");
	private static final Pattern INIT_PATTERN =
			Pattern.compile("@init\\s*\\(\\s*['\"]([^'\"]+)['\"]\\s*\\)");
	/** A whole comment {@code <!-- @init('fqcn') -->}; the quotes must match. */
	private static final Pattern HINT_COMMENT_PATTERN =
			Pattern.compile("<!--\\s*@init\\s*\\(\\s*(['\"])([^'\"]+)\\1\\s*\\)\\s*-->");
	private static final int HINT_CLASS_NAME_GROUP = 2;

	/** The namespaces of a ZUL tag; a tag without any {@code xmlns} has the empty one. */
	private static final Set<String> ZUL_NAMESPACES = Set.of(
			"", ZulSchemaProvider.ZUL_SCHEMA_URL, ZulSchemaProvider.ZUL_SHORTHAND_NAMESPACE);

	// -------------------------------------------------------------------------
	// File-type helpers
	// -------------------------------------------------------------------------

	public static boolean isZKFile(PsiFile file) {
		if (!(file instanceof XmlFile)) {
			return false;
		} else {
			String name = file.getName();
			return name.endsWith(ZulFileType.EXTENSION) || isZkConfigFile(file) || isLangAddonFile(file);
		}
	}

	public static boolean isZkConfigFile(PsiFile file) {
		if (!(file instanceof XmlFile)) {
			return false;
		} else {
			String name = file.getName();
			return "zk.xml".equals(name);
		}
	}

	public static boolean isLangAddonFile(PsiFile file) {
		if (!(file instanceof XmlFile)) {
			return false;
		} else {
			String name = file.getName();
			return "lang-addon.xml".equals(name);
		}
	}

	public static boolean isZKFile(String ext) {
		return ZulFileType.EXTENSION.equalsIgnoreCase(ext) || "zhtml".equalsIgnoreCase(ext);
	}

	/**
	 * Whether {@code tag} is in the ZUL namespace: no {@code xmlns},
	 * {@code http://www.zkoss.org/2005/zul}, or its {@code zul} shorthand. Only the namespace
	 * counts; callers that must skip directive elements such as {@code custom-attributes} do so
	 * themselves.
	 */
	public static boolean isZulTag(@Nullable XmlTag tag) {
		return tag != null && ZUL_NAMESPACES.contains(tag.getNamespace());
	}

	public static boolean hasViewModel(PsiElement element) {
		do {
			if (element instanceof XmlTag) {
				if (hasAttribute((XmlTag) element, VIEW_MODEL)) {
					return true;
				}
			}
			element = element.getParent();
		} while (element != null);
		return false;
	}

	public static boolean hasAttribute(XmlTag tag, String key) {
		return tag.getAttribute(key) != null;
	}

	/**
	 * Finds the nearest ancestor XmlTag that has a viewModel attribute.
	 *
	 * @return the XmlTag with the viewModel attribute, or null if not found
	 */
	@Nullable
	public static XmlTag findViewModelTag(PsiElement element) {
		while (element != null) {
			if (element instanceof XmlTag) {
				if (hasAttribute((XmlTag) element, VIEW_MODEL)) {
					return (XmlTag) element;
				}
			}
			element = element.getParent();
		}
		return null;
	}

	/**
	 * Extracts the @id value from a viewModel attribute string.
	 * E.g., "@id('vm') @init('com.example.VM')" returns "vm".
	 */
	@Nullable
	public static String extractViewModelId(String viewModelAttrValue) {
		if (viewModelAttrValue == null) return null;
		Matcher matcher = ID_PATTERN.matcher(viewModelAttrValue);
		if (matcher.find()) {
			return matcher.group(1);
		}
		return null;
	}

	/**
	 * Extracts the class name from @init in a viewModel attribute string.
	 * E.g., "@id('vm') @init('com.example.VM')" returns "com.example.VM".
	 */
	@Nullable
	public static String extractViewModelClassName(String viewModelAttrValue) {
		if (viewModelAttrValue == null) return null;
		Matcher matcher = INIT_PATTERN.matcher(viewModelAttrValue);
		if (matcher.find()) {
			return matcher.group(1);
		}
		return null;
	}

	/**
	 * Resolves the ViewModel class of a tag that has a {@code viewModel} attribute.
	 * <p>
	 * The class named by an {@code @init('...')} literal in the attribute wins. When the
	 * literal is absent (e.g. {@code @init(arg.viewModel)}) or names a missing class, the
	 * ViewModel hint comment is used instead (#57).
	 *
	 * @return the ViewModel class, or {@code null} if neither source names an existing class
	 */
	@Nullable
	public static PsiClass resolveViewModelClass(XmlTag viewModelTag) {
		Project project = viewModelTag.getProject();
		String viewModelAttrValue = viewModelTag.getAttributeValue(VIEW_MODEL);
		PsiClass initClass = findClass(project, extractViewModelClassName(viewModelAttrValue));
		if (initClass != null) return initClass;
		return findClass(project, extractHintClassName(viewModelTag));
	}

	/**
	 * Returns the range of the class name inside a ViewModel hint comment, such as
	 * {@code com.example.FooVM} in {@code <!-- @init('com.example.FooVM') -->}.
	 * <p>
	 * A comment is a hint only when it is the first non-whitespace child of a tag with a
	 * {@code viewModel} attribute and its whole text is the {@code @init('...')} call, so
	 * commented-out markup that happens to contain {@code @init} is not mistaken for one.
	 *
	 * @return the class name range relative to the comment, or {@code null} if the comment
	 *         is not a hint
	 */
	@Nullable
	public static TextRange findHintClassNameRange(XmlComment comment) {
		if (!isFirstChildOfViewModelTag(comment)) return null;
		Matcher matcher = HINT_COMMENT_PATTERN.matcher(comment.getText());
		if (!matcher.matches()) return null;
		return new TextRange(matcher.start(HINT_CLASS_NAME_GROUP),
				matcher.end(HINT_CLASS_NAME_GROUP));
	}

	private static boolean isFirstChildOfViewModelTag(XmlComment comment) {
		XmlTag tag = comment.getParentTag();
		return tag != null && hasAttribute(tag, VIEW_MODEL)
				&& findFirstContentChild(tag) == comment;
	}

	@Nullable
	private static String extractHintClassName(XmlTag viewModelTag) {
		XmlTagChild firstChild = findFirstContentChild(viewModelTag);
		if (!(firstChild instanceof XmlComment)) return null;
		TextRange range = findHintClassNameRange((XmlComment) firstChild);
		return range == null ? null : range.substring(firstChild.getText());
	}

	/** Leading whitespace is an {@link XmlText} child, so it is skipped explicitly. */
	@Nullable
	private static XmlTagChild findFirstContentChild(XmlTag tag) {
		for (XmlTagChild child : tag.getValue().getChildren()) {
			boolean isWhitespace = child instanceof XmlText && child.getText().isBlank();
			if (!isWhitespace) return child;
		}
		return null;
	}

	@Nullable
	private static PsiClass findClass(Project project, @Nullable String className) {
		if (className == null) return null;
		return JavaPsiFacade.getInstance(project)
				.findClass(className, GlobalSearchScope.allScope(project));
	}

	// -------------------------------------------------------------------------
	// Scope variable declaration lookup (internal — used by type resolution)
	// -------------------------------------------------------------------------

	@Nullable
	private static XmlAttribute findTemplateVarDeclaration(PsiElement context, String varName) {
		PsiElement el = context;
		while (el != null) {
			if (el instanceof XmlTag) {
				XmlTag tag = (XmlTag) el;
				if ("template".equals(tag.getLocalName())) {
					XmlAttribute varAttr = tag.getAttribute("var");
					if (varAttr != null && varName.equals(varAttr.getValue())) {
						LOG.debug("findTemplateVarDeclaration: found var='" + varName + "'");
						return varAttr;
					}
				}
			}
			el = el.getParent();
		}
		return null;
	}

	/**
	 * Walks up PSI ancestors to find an {@code <apply attrName="...">} attribute
	 * whose local name matches {@code varName}.
	 *
	 * @return the matching XmlAttribute, or null if not found
	 */
	@Nullable
	private static XmlAttribute findApplyAttributeDeclaration(PsiElement context, String varName) {
		PsiElement el = context;
		while (el != null) {
			if (el instanceof XmlTag) {
				XmlTag tag = (XmlTag) el;
				if ("apply".equals(tag.getLocalName())) {
					XmlAttribute attr = tag.getAttribute(varName);
					if (attr != null) {
						LOG.debug("findApplyAttributeDeclaration: found '" + varName + "' in apply tag");
						return attr;
					}
				}
			}
			el = el.getParent();
		}
		return null;
	}

	/**
	 * Walks up PSI ancestors to find a {@code forEachVar="varName"} attribute.
	 *
	 * @return the {@code forEachVar} XmlAttribute, or null if not found
	 */
	@Nullable
	private static XmlAttribute findForEachVarDeclaration(PsiElement context, String varName) {
		PsiElement el = context;
		while (el != null) {
			if (el instanceof XmlTag) {
				XmlTag tag = (XmlTag) el;
				XmlAttribute forEachVar = tag.getAttribute("forEachVar");
				if (forEachVar != null && varName.equals(forEachVar.getValue())) {
					LOG.debug("findForEachVarDeclaration: found forEachVar='" + varName + "'");
					return forEachVar;
				}
			}
			el = el.getParent();
		}
		return null;
	}

	/**
	 * Finds the scope variable declaration for {@code varName}.
	 * Tries template {@code var}, apply attribute, and {@code forEachVar} in order.
	 *
	 * @return the declaring XmlAttribute, or null if not found
	 */
	@Nullable
	private static XmlAttribute findScopeVariableDeclaration(PsiElement context, String varName) {
		XmlAttribute result = findTemplateVarDeclaration(context, varName);
		if (result != null) return result;
		result = findApplyAttributeDeclaration(context, varName);
		if (result != null) return result;
		return findForEachVarDeclaration(context, varName);
	}

	// -------------------------------------------------------------------------
	// Scope variable type resolution (internal — used by chain resolvers)
	// -------------------------------------------------------------------------

	@Nullable
	private static PsiClass resolveScopeVariableType(XmlAttribute declAttr, String vmId,
	                                                PsiClass vmClass, PsiElement context) {
		if (declAttr == null) return null;
		XmlTag ownerTag = declAttr.getParent();
		if (ownerTag == null) return null;
		String attrName = declAttr.getLocalName();
		String tagName = ownerTag.getLocalName();
		if ("template".equals(tagName) && "var".equals(attrName)) {
			return resolveTemplateVarType(declAttr, vmId, vmClass, context);
		} else if ("forEachVar".equals(attrName)) {
			return resolveForEachVarType(declAttr, vmId, vmClass, context);
		}
		return resolveApplyPassdownType(declAttr, vmId, vmClass, context);
	}

	/**
	 * Resolves the element type of a {@code <template var="...">} variable.
	 * <p>
	 * First checks for an explicit {@code type="..."} attribute on the template tag
	 * and resolves the class directly. Falls back to inferring the element type
	 * from a {@code model} attribute on an ancestor tag.
	 */
	@Nullable
	private static PsiClass resolveTemplateVarType(XmlAttribute varAttr, String vmId,
	                                              PsiClass vmClass, PsiElement context) {
		XmlTag templateTag = varAttr.getParent();
		if (templateTag == null) return null;

		// Check for explicit type attribute (Task 1.3)
		String explicitType = templateTag.getAttributeValue("type");
		if (explicitType != null && !explicitType.isEmpty()) {
			LOG.debug("resolveTemplateVarType: resolving explicit type=" + explicitType);
			PsiClass resolved = JavaPsiFacade.getInstance(context.getProject())
					.findClass(explicitType, GlobalSearchScope.allScope(context.getProject()));
			if (resolved != null) return resolved;
			LOG.warn("resolveTemplateVarType: could not find class '" + explicitType + "'");
		}

		// Fallback: look for model attribute on ancestor tags
		XmlTag ancestor = templateTag.getParentTag();
		while (ancestor != null) {
			String modelAttrValue = ancestor.getAttributeValue("model");
			if (modelAttrValue != null) {
				LOG.debug("resolveTemplateVarType: inferring from model=" + modelAttrValue);
				return resolveCollectionElementType(modelAttrValue, vmId, vmClass, context);
			}
			ancestor = ancestor.getParentTag();
		}
		LOG.debug("resolveTemplateVarType: no type or model found for template var");
		return null;
	}

	/**
	 * Resolves the type of an {@code <apply>} pass-down attribute by parsing
	 * the binding chain from the attribute value.
	 */
	@Nullable
	private static PsiClass resolveApplyPassdownType(XmlAttribute applyAttr, String vmId,
	                                                PsiClass vmClass, PsiElement context) {
		if (applyAttr == null) return null;
		String attrValue = applyAttr.getValue();
		if (attrValue == null) return null;

		String chain = extractChainFromBinding(attrValue);
		if (chain == null) return null;
		LOG.debug("resolveApplyPassdownType: resolving chain=" + chain);
		return resolveChainFinalType(chain, vmId, vmClass, context);
	}

	/**
	 * Resolves the element type of a {@code forEachVar} variable by reading the
	 * {@code forEach} attribute from the owning tag and unwrapping its collection type.
	 */
	@Nullable
	private static PsiClass resolveForEachVarType(XmlAttribute forEachVarAttr, String vmId,
	                                             PsiClass vmClass, PsiElement context) {
		XmlTag ownerTag = forEachVarAttr.getParent();
		if (ownerTag == null) return null;
		String forEachValue = ownerTag.getAttributeValue("forEach");
		if (forEachValue == null) return null;
		LOG.debug("resolveForEachVarType: forEach=" + forEachValue);
		return resolveCollectionElementType(forEachValue, vmId, vmClass, context);
	}

	// -------------------------------------------------------------------------
	// Private chain-resolution helpers
	// -------------------------------------------------------------------------

	/**
	 * Extracts the first identifier chain from a binding expression.
	 * Tries to unwrap an annotation wrapper first (e.g., {@code @load(vm.items)} → {@code vm.items}),
	 * falling back to a plain identifier chain match.
	 *
	 * @return the extracted chain string, or {@code null} if no chain found
	 */
	@Nullable
	private static String extractChainFromBinding(String bindingExpr) {
		Matcher m = BINDING_CHAIN_EXTRACT_PATTERN.matcher(bindingExpr);
		if (m.find()) {
			String inner = m.group(1).trim();
			Matcher cm = IDENTIFIER_CHAIN_PATTERN.matcher(inner);
			if (!cm.find()) return null;
			return cm.group();
		}
		Matcher cm = IDENTIFIER_CHAIN_PATTERN.matcher(bindingExpr.trim());
		if (!cm.find()) return null;
		return cm.group();
	}

	/**
	 * Resolves the collection element type from a binding expression that contains
	 * a collection-typed chain (e.g., {@code @load(vm.items)} → element type of items).
	 */
	@Nullable
	private static PsiClass resolveCollectionElementType(String bindingExpr, String vmId,
	                                                     PsiClass vmClass, PsiElement context) {
		String chain = extractChainFromBinding(bindingExpr);
		if (chain == null) return null;
		return resolveChainElementType(chain, vmId, vmClass, context);
	}

	/**
	 * Resolves a dotted chain to its final element type, unwrapping generic
	 * collection parameters ({@code List<T>} → {@code T}) or array component
	 * types ({@code T[]} → {@code T}) for the last segment.
	 */
	@Nullable
	private static PsiClass resolveChainElementType(String chain, String vmId,
	                                                PsiClass vmClass, PsiElement context) {
		String[] segments = chain.split("\\.");
		if (segments.length < 2 || !segments[0].equals(vmId) || vmClass == null) return null;

		PsiClass currentClass = vmClass;
		PsiSubstitutor currentSubst = PsiSubstitutor.EMPTY;
		PsiType lastType = null;
		for (int i = 1; i < segments.length; i++) {
			PsiMethod getter = findGetter(currentClass, segments[i]);
			if (getter == null) return null;
			// Resolve the getter's return type through the receiver's type arguments so
			// that a generic type inherited from a generic base (e.g. List<T> declared in
			// GenericVM<T>) is seen with T bound to the concrete type argument.
			lastType = substituteReturnType(currentClass, currentSubst, getter);
			if (lastType == null) return null;
			if (i < segments.length - 1) {
				currentSubst = substitutorOf(lastType);
				currentClass = resolveTypeToClass(lastType, context);
				if (currentClass == null) return null;
			}
		}
		if (lastType == null) return null;

		// Unwrap generic parameter: List<T> → T
		if (lastType instanceof PsiClassType) {
			PsiType[] params = ((PsiClassType) lastType).getParameters();
			if (params.length > 0 && params[0] instanceof PsiClassType) {
				return ((PsiClassType) params[0]).resolve();
			}
		}
		// Unwrap array: T[] → T
		if (lastType instanceof PsiArrayType) {
			PsiType component = ((PsiArrayType) lastType).getComponentType();
			if (component instanceof PsiClassType) {
				return ((PsiClassType) component).resolve();
			}
		}
		return resolveTypeToClass(lastType, context);
	}

	/**
	 * Resolves a dotted chain to the {@link PsiClass} of its final segment
	 * (no generic unwrapping — used when the chain value IS the desired type).
	 */
	@Nullable
	private static PsiClass resolveChainFinalType(String chain, String vmId,
	                                              PsiClass vmClass, PsiElement context) {
		String[] segments = chain.split("\\.");
		if (segments.length < 2 || !segments[0].equals(vmId) || vmClass == null) return null;

		PsiClass currentClass = vmClass;
		PsiSubstitutor currentSubst = PsiSubstitutor.EMPTY;
		for (int i = 1; i < segments.length; i++) {
			PsiMethod getter = findGetter(currentClass, segments[i]);
			if (getter == null) return null;
			PsiType returnType = substituteReturnType(currentClass, currentSubst, getter);
			if (returnType == null) return null;
			currentSubst = substitutorOf(returnType);
			currentClass = resolveTypeToClass(returnType, context);
			if (currentClass == null) return null;
		}
		return currentClass;
	}

	/**
	 * Resolves a {@link PsiType} to its raw {@link PsiClass}, unwrapping arrays
	 * via {@code getDeepComponentType()} and stripping generic parameters.
	 */
	@Nullable
	public static PsiClass resolveTypeToClass(PsiType type, PsiElement context) {
		if (type == null) return null;
		PsiType deepType = type.getDeepComponentType();
		String canonicalText = deepType.getCanonicalText();
		int genericIndex = canonicalText.indexOf('<');
		if (genericIndex > 0) {
			canonicalText = canonicalText.substring(0, genericIndex);
		}
		return JavaPsiFacade.getInstance(context.getProject())
				.findClass(canonicalText, GlobalSearchScope.allScope(context.getProject()));
	}

	/**
	 * Returns the return type of {@code method} as seen through {@code owner}, i.e.
	 * with the type parameters declared on {@code method}'s class replaced by the type
	 * arguments that {@code owner} (parameterised by {@code ownerSubstitutor}) binds for
	 * them.
	 * <p>
	 * This is what makes an inherited generic getter resolve to a concrete type. For a
	 * ViewModel {@code FooVM extends GenericVM<Entity>} where {@code GenericVM<T>}
	 * declares {@code T getModel()}, calling this with {@code owner = FooVM} yields
	 * {@code Entity} instead of the bare type variable {@code T} — so a chained binding
	 * such as {@code vm.model.someProperty} can keep resolving past {@code model}.
	 * <p>
	 * Falls back to the raw (unsubstituted) return type when the hierarchy cannot be
	 * analysed, so behaviour never regresses below the previous text-based resolution.
	 *
	 * @return the (possibly substituted) return type, or {@code null} if the method has
	 *         no return type
	 */
	@Nullable
	public static PsiType substituteReturnType(@Nullable PsiClass owner,
	                                           @Nullable PsiSubstitutor ownerSubstitutor,
	                                           @Nullable PsiMethod method) {
		if (method == null) return null;
		PsiType raw = method.getReturnType();
		if (raw == null) return null;
		PsiClass declaring = method.getContainingClass();
		if (owner == null || declaring == null) return raw;
		PsiSubstitutor base = ownerSubstitutor != null ? ownerSubstitutor : PsiSubstitutor.EMPTY;
		try {
			PsiSubstitutor substitutor = declaring.equals(owner)
					? base
					: TypeConversionUtil.getSuperClassSubstitutor(declaring, owner, base);
			PsiType substituted = substitutor.substitute(raw);
			return substituted != null ? substituted : raw;
		} catch (RuntimeException e) {
			// Hierarchy not analysable (e.g. unrelated classes or test mocks) — be
			// conservative and keep the raw type rather than dropping resolution.
			return raw;
		}
	}

	/**
	 * Returns the substitutor that resolves the type parameters of {@code type}'s class
	 * (for arrays, of the component type), so the next segment of a binding chain can be
	 * resolved with the correct type arguments. Returns {@link PsiSubstitutor#EMPTY} when
	 * {@code type} is not a class type or cannot be resolved.
	 */
	@NotNull
	public static PsiSubstitutor substitutorOf(@Nullable PsiType type) {
		PsiType deep = type != null ? type.getDeepComponentType() : null;
		if (deep instanceof PsiClassType) {
			try {
				PsiClassType.ClassResolveResult result = ((PsiClassType) deep).resolveGenerics();
				if (result != null && result.getSubstitutor() != null) {
					return result.getSubstitutor();
				}
			} catch (RuntimeException ignored) {
				// fall through to EMPTY
			}
		}
		return PsiSubstitutor.EMPTY;
	}

	/**
	 * Finds a getter for the property first ({@code getXxx}/{@code isXxx}), and
	 * if none exists falls back to a direct public method match by name.
	 * This is the canonical "resolve a binding segment to a method" entry point.
	 *
	 * @return the resolved method, or {@code null} if nothing matches
	 */
	@Nullable
	public static PsiMethod findGetterOrMethod(PsiClass psiClass, String name) {
		PsiMethod getter = findGetter(psiClass, name);
		if (getter != null) return getter;
		return findMethod(psiClass, name);
	}

	/**
	 * Finds the first public method with the given name on the class, regardless
	 * of parameter count. Used as a fallback when no getter is found, so that
	 * direct method calls like {@code vm.hasPermission('X')} can resolve.
	 *
	 * @return the first matching public method, or {@code null} if none found
	 */
	@Nullable
	public static PsiMethod findMethod(PsiClass psiClass, String methodName) {
		if (psiClass == null || methodName == null || methodName.isEmpty()) return null;
		for (PsiMethod method : psiClass.getAllMethods()) {
			if (!method.hasModifierProperty(PsiModifier.PUBLIC)) continue;
			if (method.getName().equals(methodName)) {
				LOG.debug("findMethod: found '" + methodName + "' on " + psiClass.getName());
				return method;
			}
		}
		LOG.debug("findMethod: no method '" + methodName + "' on "
				+ (psiClass.getName() != null ? psiClass.getName() : "unknown"));
		return null;
	}

	/**
	 * Finds the getter method for a property name on the given class.
	 * Looks for {@code getXxx()} first, then {@code isXxx()}.
	 */
	@Nullable
	public static PsiMethod findGetter(PsiClass psiClass, String property) {
		if (psiClass == null || property == null || property.isEmpty()) return null;
		String capitalized = Character.toUpperCase(property.charAt(0)) + property.substring(1);
		String getterName = "get" + capitalized;
		String boolGetterName = "is" + capitalized;
		for (PsiMethod method : psiClass.getAllMethods()) {
			if (!method.hasModifierProperty(PsiModifier.PUBLIC)) continue;
			if (method.getParameterList().getParametersCount() != 0) continue;
			String name = method.getName();
			if (name.equals(getterName) || name.equals(boolGetterName)) {
				return method;
			}
		}
		return null;
	}
}
