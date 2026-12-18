package bio.cosy.flnet.cli.helper;

import bio.cosy.flnet.cli.system.FileBO;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;

import java.io.BufferedReader;
import java.io.Console;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

@Singleton
public class Prompter {

    @Inject
    FileBO fileBO;

    @Inject
    Validator validator;

    private boolean interactive = ConsoleHelper.isTerminal();
    private boolean assumeYes;
    private BufferedReader reader;

    public void configure(InteractionOptions options) {
        interactive = !options.noInput && ConsoleHelper.isTerminal();
        assumeYes = options.yes;
    }

    public boolean isInteractive() {
        return interactive;
    }

    public String text(String flag, String given, String question, String def, PromptValidator rule) {
        if (given != null) {
            return validated(flag, given.trim(), rule);
        }
        if (!interactive) {
            if (def == null) {
                throw CliException.usage("Missing value for " + flag + " (required when running without interactive input).");
            }
            return validated(flag, def, rule);
        }
        while (true) {
            String suffix = def == null || def.isEmpty() ? "" : " [" + def + "]";
            String answer = readLine(question + suffix + ": ").trim();
            if (answer.isEmpty() && def != null) {
                answer = def;
            }
            String error = rule.apply(answer);
            if (error == null) {
                return answer;
            }
            ConsoleHelper.error(error);
        }
    }

    // rule: one of a whole number property, which checks the number first
    public int integer(String flag, Integer given, String question, int def, PromptValidator rule) {
        return Integer.parseInt(text(flag, given == null ? null : String.valueOf(given), question, String.valueOf(def), rule));
    }

    /**
     * The constraints of a property of the model, e.g. @Range of a port; a whole number property first needs a number.
     */
    public PromptValidator rule(Object model, String property) {
        Class<?> type = validator.getConstraintsForClass(model.getClass()).getConstraintsForProperty(property).getElementClass();
        boolean number = type == int.class || type == Integer.class;
        return input -> {
            Object value = input;
            if (number) {
                try {
                    value = Integer.parseInt(input.strip());
                } catch (NumberFormatException e) {
                    return "'" + input + "' is not a whole number.";
                }
            }
            return validator.validateValue(model.getClass(), property, value).stream()
                    .map(ConstraintViolation::getMessage).sorted().findFirst().orElse(null);
        };
    }

    // given, else def without a terminal, else asked
    public boolean confirm(String flag, Boolean given, String question, boolean def) {
        if (given != null) {
            return given;
        }
        if (!interactive) {
            return def;
        }
        while (true) {
            String answer = readLine(question + "[y/n default " + (def ? "y" : "n") + "]: ").trim().toLowerCase(Locale.ROOT);
            switch (answer) {
                case "" -> {
                    return def;
                }
                case "y", "yes" -> {
                    return true;
                }
                case "n", "no" -> {
                    return false;
                }
                default -> ConsoleHelper.error("Please answer 'y' or 'n'.");
            }
        }
    }

    public void requireConfirmation(String question) {
        if (assumeYes) {
            return;
        }
        if (!interactive) {
            throw CliException.usage(question + " Re-run with --yes to confirm non-interactively.");
        }
        if (!confirm("--yes", null, question, false)) {
            throw CliException.aborted();
        }
    }

    public void acknowledge(String notice) {
        ConsoleHelper.warn(notice);
        if (interactive && !assumeYes) {
            readLine("Press Enter to continue...");
        }
    }

    public <T> T choice(String flag, String given, String question, Map<String, T> options, String defKey) {
        PromptValidator known = value -> options.containsKey(value.toLowerCase(Locale.ROOT)) ? null
                : "Choose one of: " + String.join(", ", options.keySet()) + ".";
        String choices = options.keySet().stream().collect(Collectors.joining("/"));
        String key = text(flag, given, question + " (" + choices + ")", defKey, known);
        return options.get(key.toLowerCase(Locale.ROOT));
    }

    public <T> T choice(String flag, String given, String question, List<T> options, Function<T, String> key, T def) {
        Map<String, T> byKey = new LinkedHashMap<>();
        options.forEach(option -> byKey.put(key.apply(option), option));
        return choice(flag, given, question, byKey, key.apply(def));
    }

    public String secret(String fileFlag, java.nio.file.Path file, String envVar, String question) {
        if (file != null) {
            if (!fileBO.isFile(file)) {
                throw CliException.usage("Cannot read " + fileFlag + " '" + file + "': no such file.");
            }
            return validated(fileFlag, fileBO.read(file).strip(), PromptValidator.NOT_EMPTY);
        }
        return secret(envVar, question, "pass " + fileFlag + " or set " + envVar);
    }

    public String secret(String envVar, String question) {
        return secret(envVar, question, "set " + envVar);
    }

    private String secret(String envVar, String question, String howToPass) {
        String fromEnv = System.getenv(envVar);
        if (fromEnv != null && !fromEnv.isBlank()) {
            return fromEnv;
        }
        if (!interactive) {
            throw CliException.usage("Missing secret: " + howToPass + ".");
        }
        Console console = System.console();
        while (true) {
            char[] chars = console.readPassword("%s: ", question);
            if (chars == null) {
                throw CliException.aborted();
            }
            String value = new String(chars);
            if (!value.isBlank()) {
                return value;
            }
            ConsoleHelper.error("A value is required.");
        }
    }

    // a value given as flag or read from a file
    public String validated(String flag, String value, PromptValidator rule) {
        String error = rule.apply(value);
        if (error != null) {
            throw CliException.usage("Invalid value for " + flag + ": " + error);
        }
        return value;
    }

    private String readLine(String prompt) {
        ConsoleHelper.prompt(prompt);
        try {
            if (reader == null) {
                reader = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8));
            }
            String line = reader.readLine();
            if (line == null) {
                // stdin closed (Ctrl+D)
                throw CliException.aborted();
            }
            return line;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
