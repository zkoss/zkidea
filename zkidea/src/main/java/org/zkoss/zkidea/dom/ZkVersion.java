package org.zkoss.zkidea.dom;

import org.jetbrains.annotations.NotNull;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A ZK version, as the leading dot-separated numbers of a {@code <version-uid>}. Whatever follows
 * them is dropped, so an FL, Beta or SNAPSHOT build counts as the release it is numbered after:
 * {@code 11.0.0.FL.20260812} and {@code 11.0.0-Beta} are both {@code 11.0.0}.
 *
 * @param numbers at least one; missing trailing numbers compare as 0
 */
public record ZkVersion(@NotNull List<Integer> numbers) {

	private static final Pattern LEADING_NUMBERS = Pattern.compile("^\\s*(\\d{1,9}(?:\\.\\d{1,9})*)");

	@NotNull
	public static Optional<ZkVersion> parse(@NotNull String text) {
		Matcher matcher = LEADING_NUMBERS.matcher(text);
		if (!matcher.find()) {
			return Optional.empty();
		}
		List<Integer> numbers = Arrays.stream(matcher.group(1).split("\\."))
				.map(Integer::valueOf)
				.toList();
		return Optional.of(new ZkVersion(numbers));
	}

	public int major() {
		return numbers.get(0);
	}

	public boolean isAtLeast(@NotNull ZkVersion other) {
		int length = Math.max(numbers.size(), other.numbers.size());
		for (int i = 0; i < length; i++) {
			int difference = numberAt(i) - other.numberAt(i);
			if (difference != 0) {
				return difference > 0;
			}
		}
		return true;
	}

	private int numberAt(int index) {
		return index < numbers.size() ? numbers.get(index) : 0;
	}
}
