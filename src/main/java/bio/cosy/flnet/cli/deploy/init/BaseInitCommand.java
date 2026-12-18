package bio.cosy.flnet.cli.deploy.init;

import bio.cosy.flnet.cli.base.deployment.BaseFLNetDeployableInstance;
import bio.cosy.flnet.cli.base.deployment.DeploymentRuntime;
import bio.cosy.flnet.cli.deploy.compose.ComposeBO;
import bio.cosy.flnet.cli.deploy.instance.bo.BaseFLNetDeploymentBO;
import bio.cosy.flnet.cli.deploy.instance.InstanceOptions;
import bio.cosy.flnet.cli.deploy.instance.helper.InstanceReportHelper;
import bio.cosy.flnet.cli.deploy.instance.bo.InstanceSelectionBO;
import bio.cosy.flnet.cli.helper.CliException;
import bio.cosy.flnet.cli.helper.ConsoleHelper;
import bio.cosy.flnet.cli.helper.InteractionOptions;
import bio.cosy.flnet.cli.helper.Prompter;
import jakarta.inject.Inject;
import picocli.CommandLine.ArgGroup;
import picocli.CommandLine.Mixin;
import picocli.CommandLine.Option;

import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.Callable;

/**
 * prepare, ask, write and next steps of 'flnet client|platform init'; the kinds fill in the questions.
 */
public abstract class BaseInitCommand<T extends BaseFLNetDeployableInstance, C extends BaseDeploymentConfig> implements Callable<Integer> {

    @Mixin
    protected InstanceOptions instanceOptions;

    @Mixin
    protected InteractionOptions interaction;

    @Option(names = "--compose", paramLabel = "<file>", arity = "0..1",
            description = "Also generate one standalone docker compose file (secrets inlined), by default <dir>/"
                    + "${bundle:flnet.compose.generated-file}. Same as running the 'compose' command afterwards.")
    protected String compose;

    @Option(names = "--refresh-files",
            description = "Overwrite docker-compose.yml, nginx and keycloak files with the versions shipped in this CLI.")
    protected boolean refreshFiles;

    // null without any of them
    @ArgGroup
    protected RuntimeOptions runtimeOptions;

    @Option(names = "--bundle-dir", paramLabel = "<dir>", hidden = true,
            description = "Use deployment files from a local checkout of this deployment's bundle.")
    protected Path bundleDir;

    @Inject
    protected Prompter prompter;

    @Inject
    ComposeBO composeBO;

    @Inject
    InstanceSelectionBO selectionBO;

    protected abstract BaseFLNetDeploymentBO<T> bo();

    // the flags of the kind
    protected abstract C given();

    protected abstract void ask(T instance);

    protected abstract List<String> nextSteps(T instance);

    // after the next steps are shown
    protected void finish(T instance, List<String> nextSteps) {
    }

    @Override
    public Integer call() {
        T instance = prepare(bo(), given());
        ask(instance);
        write(bo(), instance, given());
        List<String> lines = nextSteps(instance);
        ConsoleHelper.heading("Next steps");
        ConsoleHelper.lines(lines);
        finish(instance, lines);
        if ("staging".equals(instance.getImageTag())) {
            ConsoleHelper.warn("This deployment uses the staging build (IMAGE_TAG=staging). It may be less stable than a release.");
        }
        return 0;
    }

    private T prepare(BaseFLNetDeploymentBO<T> bo, C given) {
        prompter.configure(interaction);
        ConsoleHelper.heading(bo.kind().displayName() + " setup");
        T instance = selectionBO.prepareForInit(bo, instanceOptions, prompter);
        if (given.getImageTag() != null) {
            instance.setImageTag(given.getImageTag());
        }
        if (runtimeOptions != null) {
            switchRuntime(bo, instance, runtimeOptions.requested());
        }
        ConsoleHelper.info("Instance '" + instance.getName() + "' in " + instance.getDirectory()
                + (instance.getRuntime() == DeploymentRuntime.DOCKER ? "" : ", runs in " + instance.getRuntime().cliName()));
        return instance;
    }

    // the data stays with the old runtime, so a running deployment is stopped first
    private void switchRuntime(BaseFLNetDeploymentBO<T> bo, T instance, DeploymentRuntime wanted) {
        if (wanted == instance.getRuntime()) {
            return;
        }
        if (instance.isInitialized()) {
            if (composeBO.isRunning(instance)) {
                throw CliException.usage(instance.getLabel() + " runs on " + instance.getRuntime().cliName()
                        + ". Stop it first with '" + bo.command(instance, "down") + "'.");
            }
            ConsoleHelper.warn("Switching from " + instance.getRuntime().cliName() + " to " + wanted.cliName()
                    + " starts with empty databases; the data of the old runtime is not moved. Use backup and restore to take it along.");
            prompter.requireConfirmation("Switch the runtime?");
        }
        instance.setRuntime(wanted);
    }

    private void write(BaseFLNetDeploymentBO<T> bo, T instance, C given) {
        if (given.getFrontendImage() != null) {
            instance.setFrontendImage(given.getFrontendImage());
        }
        ConsoleHelper.heading("Writing configuration");
        boolean generated = bo.ensureSecrets(instance);
        ConsoleHelper.success(bo.save(instance, refreshFiles, bundleDir).summary());
        ConsoleHelper.success(generated ? "Secrets: generated in " + instance.getSecretsDirectory() + " (readable by your user only)"
                : "Secrets: kept existing files in " + instance.getSecretsDirectory());
        ConsoleHelper.success("Configuration written to " + instance.getEnvFile());
        if (compose != null) {
            InstanceReportHelper.printExport(composeBO, instance, compose, false);
        }
    }
}
