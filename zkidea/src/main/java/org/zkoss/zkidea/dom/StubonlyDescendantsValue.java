package org.zkoss.zkidea.dom;

import com.intellij.openapi.util.TextRange;
import com.intellij.psi.PsiElement;
import com.intellij.psi.xml.XmlAttribute;
import com.intellij.psi.xml.XmlAttributeValue;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * The value of the ZK 11 {@code stubonlyDescendants} attribute: a list of component names
 * separated by commas or whitespace (issue #94). The only owner of how that value is split.
 */
public final class StubonlyDescendantsValue {
	public static final String ATTRIBUTE_NAME = "stubonlyDescendants";
	/** Makes every descendant stub-only; not a component name. */
	public static final String ALL_DESCENDANTS = "*";
	/** Children their parent manages itself, so they must not become stubs. */
	public static final Set<String> MANAGED_CHILDREN =
			Set.of("row", "listitem", "treeitem", "tab", "comboitem");

	private static final Pattern NAME_PATTERN = Pattern.compile("[^,\\s]+");
	private static final Pattern NAME_BEFORE_END_PATTERN = Pattern.compile("[^,\\s]*$");
	private static final String NULL_VALUE = "null";
	private static final String ANNOTATION_START = "@";
	private static final String EL_START = "${";

	/** One name in the value; {@code range} is relative to the start of the value text. */
	public record Token(String name, TextRange range) {
	}

	private StubonlyDescendantsValue() {
	}

	/**
	 * Whether {@code element} is the value of a {@code stubonlyDescendants} attribute in a
	 * ZK file.
	 */
	public static boolean isValueOfAttribute(@Nullable PsiElement element) {
		if (!(element instanceof XmlAttributeValue)
				|| !ZulDomUtil.isZKFile(element.getContainingFile())) {
			return false;
		}
		return element.getParent() instanceof XmlAttribute attribute
				&& ATTRIBUTE_NAME.equals(attribute.getName());
	}

	/**
	 * The names in {@code value}; none when it is empty, {@code null}, a binding or an EL
	 * expression.
	 */
	@NotNull
	public static List<Token> parse(@NotNull String value) {
		if (!isNameList(value)) {
			return List.of();
		}
		List<Token> tokens = new ArrayList<>();
		Matcher matcher = NAME_PATTERN.matcher(value);
		while (matcher.find()) {
			tokens.add(new Token(matcher.group(), new TextRange(matcher.start(), matcher.end())));
		}
		return tokens;
	}

	/** The part of the name being typed that lies before {@code caretOffset}. */
	@NotNull
	public static String prefixBefore(@NotNull String value, int caretOffset) {
		Matcher matcher = NAME_BEFORE_END_PATTERN.matcher(value.substring(0, caretOffset));
		return matcher.find() ? matcher.group() : "";
	}

	/** The names in {@code value} except the one being typed at {@code caretOffset}. */
	@NotNull
	public static Set<String> namesOtherThanAt(@NotNull String value, int caretOffset) {
		int typedNameStart = caretOffset - prefixBefore(value, caretOffset).length();
		return parse(value).stream()
				.filter(token -> token.range().getStartOffset() != typedNameStart)
				.map(Token::name)
				.collect(Collectors.toSet());
	}

	private static boolean isNameList(String value) {
		String trimmed = value.trim();
		return !trimmed.isEmpty()
				&& !NULL_VALUE.equals(trimmed)
				&& !trimmed.startsWith(ANNOTATION_START)
				&& !trimmed.contains(EL_START);
	}
}
