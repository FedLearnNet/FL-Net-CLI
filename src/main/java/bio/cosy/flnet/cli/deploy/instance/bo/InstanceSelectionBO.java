package bio.cosy.flnet.cli.deploy.instance.bo;

import bio.cosy.flnet.cli.base.deployment.BaseFLNetDeployableInstance;
import bio.cosy.flnet.cli.deploy.instance.InstanceOptions;
import bio.cosy.flnet.cli.deploy.instance.helper.InstanceReportHelper;
import bio.cosy.flnet.cli.helper.CliException;
import bio.cosy.flnet.cli.helper.ConsoleHelper;
import bio.cosy.flnet.cli.helper.PromptValidator;
import bio.cosy.flnet.cli.helper.Prompter;
import bio.cosy.flnet.cli.system.FileBO;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

/**
 * Picks the instance of a kind a command works on, by --dir, --name, the only one or a question, and names a new one on init.
 */
@ApplicationScoped
public class InstanceSelectionBO {

    @Inject
    FileBO fileBO;

    public <T extends BaseFLNetDeployableInstance> T select(BaseFLNetDeploymentBO<T> bo, InstanceOptions options, Prompter prompter) {
        if (options.dir != null) {
            Path dir = options.dir.toAbsolutePath().normalize();
            T instance = bo.load(dir, options.name != null ? options.name : dir.getFileName().toString());
            instance.requireInitialized();
            return instance;
        }
        List<T> all = bo.list();
        if (options.name != null) {
            return all.stream().filter(i -> i.getName().equals(options.name)).findFirst()
                    .orElseThrow(() -> CliException.usage("No " + bo.kind().displayName() + " named '" + options.name + "'. "
                            + (all.isEmpty() ? "None is set up yet: run '" + bo.kind().command("init") + "'."
                            : "Existing: " + InstanceReportHelper.names(all) + ".")));
        }
        if (all.isEmpty()) {
            throw new CliException("No " + bo.kind().displayName() + " is set up on this machine (" + bo.instancesDir()
                    + "). Run '" + bo.kind().command("init") + "' first.", CliException.ENVIRONMENT);
        }
        if (all.size() == 1) {
            return all.getFirst();
        }
        if (prompter != null && prompter.isInteractive()) {
            return prompter.choice("--name", null, "Which " + bo.kind().bundle() + "?", all, T::getName, all.getFirst());
        }
        throw CliException.usage(all.size() + " " + bo.kind().displayName() + " instances exist (" + InstanceReportHelper.names(all)
                + "). Choose one with --name.");
    }

    // the instance init configures: an existing one by name or directory, else a new one
    public <T extends BaseFLNetDeployableInstance> T prepareForInit(BaseFLNetDeploymentBO<T> bo, InstanceOptions options, Prompter prompter) {
        List<T> all = bo.list();
        String name = options.name;
        if (name == null && options.dir != null) {
            // an existing deployment outside the instances home keeps its name
            name = fileBO.readEnv(options.dir.resolve(".env")).get(BaseFLNetDeployableInstance.NAME_VARIABLE);
        }
        name = name == null ? askName(bo, all, prompter) : prompter.validated("--name", name, nameRule(bo, prompter));
        String finalName = name;
        Optional<T> existing = all.stream().filter(i -> i.getName().equals(finalName)).findFirst();
        Path dir;
        if (options.dir != null) {
            dir = options.dir.toAbsolutePath().normalize();
            if (existing.isPresent() && !existing.get().getDirectory().equals(fileBO.realPath(dir))) {
                throw CliException.usage("The name '" + name + "' is already used by " + existing.get().getDirectory() + ".");
            }
        } else {
            dir = existing.map(T::getDirectory).orElse(bo.instancesDir().resolve(name));
        }
        if (existing.isEmpty() && !all.isEmpty()) {
            ConsoleHelper.info("Setting up an additional " + bo.kind().displayName() + " named '" + name + "'.");
        }
        if (fileBO.isFile(dir.resolve(".env"))) {
            T instance = bo.load(dir, name);
            instance.setName(name);
            return instance;
        }
        return bo.newInstance(name, dir);
    }

    private <T extends BaseFLNetDeployableInstance> String askName(BaseFLNetDeploymentBO<T> bo, List<T> all, Prompter prompter) {
        String kind = bo.kind().bundle();
        if (all.isEmpty()) {
            return prompter.text("--name", null, "Name of this " + kind + " (several can run on one server)",
                    BaseFLNetDeployableInstance.DEFAULT_NAME, nameRule(bo, prompter));
        }
        ConsoleHelper.info("This machine already has " + all.size() + " " + bo.kind().displayName() + " instance" + (all.size() == 1 ? "" : "s") + ":");
        all.forEach(i -> ConsoleHelper.info("  " + InstanceReportHelper.summary(i)));
        if (!prompter.isInteractive()) {
            throw CliException.usage("Pass --name: an existing name (" + InstanceReportHelper.names(all) + ") reconfigures that "
                    + kind + ", a new name sets up another one.");
        }
        ConsoleHelper.info("Enter an existing name to reconfigure it, or a new name to set up another " + kind + ".");
        return prompter.text("--name", null, "Name", null, nameRule(bo, prompter));
    }

    private PromptValidator nameRule(BaseFLNetDeploymentBO<?> bo, Prompter prompter) {
        return prompter.rule(bo.create(), "name");
    }
}
