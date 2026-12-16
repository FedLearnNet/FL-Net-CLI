package bio.cosy.flnet.cli.helper;

import java.util.function.Function;

// checks an answer: the error message, null if valid
public interface PromptValidator extends Function<String, String> {

    PromptValidator ANY = value -> null;

    PromptValidator NOT_EMPTY = value -> value.isBlank() ? "A value is required." : null;

    // the first error of both
    default PromptValidator and(PromptValidator other) {
        return value -> {
            String error = apply(value);
            return error != null ? error : other.apply(value);
        };
    }
}
