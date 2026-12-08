package org.brlog.fuzzyfind.exclusion;

import java.util.Optional;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/** Validation of one exclusion regular expression when the user types it. */
public final class ExclusionValidator {
	public static final int MAX_LENGTH = 500;

	private ExclusionValidator() {
	}

	/** @return the (inline) error message, or empty if the text is an acceptable pattern */
	public static Optional<String> validate(String text) {
		if (text == null || text.isBlank()) {
			return Optional.of("The pattern must not be blank."); //$NON-NLS-1$
		}
		if (text.length() > MAX_LENGTH) {
			return Optional.of("The pattern is longer than " + MAX_LENGTH + " characters."); //$NON-NLS-1$ //$NON-NLS-2$
		}
		for (int i = 0; i < text.length(); i++) {
			if (Character.isISOControl(text.charAt(i))) {
				return Optional.of("The pattern must not contain control characters or line breaks (write \\n in the regex instead)."); //$NON-NLS-1$
			}
		}
		try {
			Pattern.compile(text);
		} catch (PatternSyntaxException e) {
			StringBuilder sb = new StringBuilder("Invalid regular expression: ").append(e.getDescription()); //$NON-NLS-1$
			if (e.getIndex() >= 0) {
				sb.append(" (at position ").append(e.getIndex()).append(')'); //$NON-NLS-1$
			}
			return Optional.of(sb.toString());
		} catch (RuntimeException | StackOverflowError e) {
			return Optional.of("The pattern cannot be compiled."); //$NON-NLS-1$
		}
		return Optional.empty();
	}
}
