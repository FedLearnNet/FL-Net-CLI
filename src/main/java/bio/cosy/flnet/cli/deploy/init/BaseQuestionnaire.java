package bio.cosy.flnet.cli.deploy.init;

import bio.cosy.flnet.cli.base.deployment.SmtpConfig;
import bio.cosy.flnet.cli.base.deployment.SmtpTls;
import bio.cosy.flnet.cli.config.FLNetCliConfig;
import bio.cosy.flnet.cli.helper.ConsoleHelper;
import bio.cosy.flnet.cli.helper.PromptValidator;
import bio.cosy.flnet.cli.helper.Prompter;
import bio.cosy.flnet.cli.system.FileBO;
import jakarta.inject.Inject;

import java.nio.file.Path;
import java.util.List;

public abstract class BaseQuestionnaire {

    private static final String NO_SMTP_AUTH = "-";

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

    /**
     * Asks for the SMTP server of the deployment's Keycloak. Off unless --smtp-host is given or it was configured before.
     * Every setting but the host and the password has a default.
     *
     * @param domainHost host of the deployment's domain for the default sender noreply@host, null for no default
     */
    protected void smtp(BaseDeploymentConfig given, SmtpConfig smtp, String domainHost, String question) {
        Boolean wanted = given.getSmtpHost() != null ? Boolean.TRUE : given.isNoSmtp() ? Boolean.FALSE : null;
        boolean wasEnabled = smtp.isEnabled();
        if (!prompter.confirm("--smtp-host", wanted, question, wasEnabled)) {
            if (wasEnabled) {
                ConsoleHelper.info("SMTP settings removed. Keycloak keeps the SMTP settings of an already imported realm: "
                        + "remove them in the admin console (Realm settings > Email).");
            }
            smtp.disable();
            return;
        }
        smtp.setHost(prompter.text("--smtp-host", given.getSmtpHost(), "SMTP server", smtp.getHost(), PromptValidator.NOT_EMPTY));
        smtp.setTls(prompter.choice("--smtp-tls", given.getSmtpTls(), "Encryption", List.of(SmtpTls.values()), SmtpTls::cliName,
                smtp.getTls()));
        int defaultPort = wasEnabled ? smtp.getPort() : smtp.getTls().getDefaultPort();
        smtp.setPort(prompter.integer("--smtp-port", given.getSmtpPort(), "SMTP port", defaultPort, prompter.rule(smtp, "port")));
        String defaultFrom = smtp.getFrom() == null && domainHost != null ? "noreply@" + domainHost : smtp.getFrom();
        smtp.setFrom(prompter.text("--smtp-from", given.getSmtpFrom(), "Sender address", defaultFrom, PromptValidator.NOT_EMPTY));
        smtpLogin(given, smtp, wasEnabled);
    }

    private void smtpLogin(BaseDeploymentConfig given, SmtpConfig smtp, boolean wasEnabled) {
        String defaultUser = smtp.getFrom();
        if (wasEnabled) {
            defaultUser = smtp.isAuth() ? smtp.getUser() : NO_SMTP_AUTH;
        }
        String user = prompter.text("--smtp-user", given.getSmtpUser(), "SMTP login ('" + NO_SMTP_AUTH + "' for no authentication)",
                defaultUser, PromptValidator.NOT_EMPTY);
        if (NO_SMTP_AUTH.equals(user)) {
            smtp.setUser(null);
            smtp.setPassword(null);
            return;
        }
        String newPassword = System.getenv(BaseDeploymentConfig.SMTP_PASSWORD_ENV);
        boolean keepPassword = user.equals(smtp.getUser()) && smtp.getPassword() != null
                && (newPassword == null || newPassword.isBlank())
                && !prompter.confirm("--smtp-user", null, "Replace the stored SMTP password?", false);
        smtp.setUser(user);
        if (!keepPassword) {
            smtp.setPassword(prompter.secret(BaseDeploymentConfig.SMTP_PASSWORD_ENV, "SMTP password"));
        }
    }

    protected static String text(Object value) {
        return value == null ? null : value.toString();
    }
}
