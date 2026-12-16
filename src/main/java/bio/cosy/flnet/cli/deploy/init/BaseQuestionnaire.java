package bio.cosy.flnet.cli.deploy.init;

import bio.cosy.flnet.cli.config.FLNetCliConfig;
import bio.cosy.flnet.cli.helper.ConsoleHelper;
import bio.cosy.flnet.cli.helper.Prompter;
import bio.cosy.flnet.cli.system.FileBO;
import jakarta.inject.Inject;

import java.nio.file.Path;
import java.util.List;

public abstract class BaseQuestionnaire {

    @Inject
    protected FileBO fileBO;

    @Inject
    protected Prompter prompter;

    @Inject
    protected FLNetCliConfig config;

    protected static void section(String title, String... explanation) {
        ConsoleHelper.heading(title);
        for (String line : explanation) {
            ConsoleHelper.info(line);
        }
    }

    // property: the port of the model, for its range
    protected int port(PortPlanner ports, Object model, String property, String flag, Integer given, String question, int current, int base) {
        int suggested = ports.suggest(current, base);
        if (given == null && suggested != current) {
            ConsoleHelper.info("Port " + current + " is taken on this machine, suggesting " + suggested + ".");
        }
        int chosen = prompter.integer(flag, given, question, suggested, prompter.rule(model, property).and(ports::validate));
        ports.warnIfBusy(chosen);
        return chosen;
    }

    protected Path file(String flag, Path given, String question, Path previous, boolean mustExist) {
        String value = prompter.text(flag, text(given), question, text(previous), input -> {
            if (input.isBlank()) {
                return "A file is required.";
            }
            return mustExist && !fileBO.isFile(Path.of(input)) ? "'" + input + "' does not exist." : null;
        });
        Path path = Path.of(value).toAbsolutePath().normalize();
        if (!fileBO.isFile(path)) {
            ConsoleHelper.warn("'" + path + "' does not exist (yet). It must exist before 'up'.");
        }
        return path;
    }

    // a folder that must already contain all required files
    protected Path directory(String flag, Path given, String question, Path previous, List<String> requiredFiles) {
        String value = prompter.text(flag, text(given), question, text(previous), input -> {
            if (input.isBlank()) {
                return "A folder is required.";
            }
            Path dir = Path.of(input);
            if (!fileBO.isDirectory(dir)) {
                return "'" + input + "' is not a folder.";
            }
            List<String> missing = requiredFiles.stream().filter(file -> !fileBO.isFile(dir.resolve(file))).toList();
            return missing.isEmpty() ? null : "'" + input + "' does not contain " + String.join(", ", missing) + ".";
        });
        return Path.of(value).toAbsolutePath().normalize();
    }

    protected static String text(Object value) {
        return value == null ? null : value.toString();
    }
}
