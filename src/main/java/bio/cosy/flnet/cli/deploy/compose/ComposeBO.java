package bio.cosy.flnet.cli.deploy.compose;

import bio.cosy.flnet.cli.base.deployment.BaseFLNetDeployableInstance;
import bio.cosy.flnet.cli.base.deployment.DeploymentRuntime;
import bio.cosy.flnet.cli.config.FLNetCliConfig;
import bio.cosy.flnet.cli.deploy.runtime.DeploymentBox;
import bio.cosy.flnet.cli.deploy.runtime.kubernetes.KubernetesBO;
import bio.cosy.flnet.cli.helper.CliException;
import bio.cosy.flnet.cli.helper.ConsoleHelper;
import bio.cosy.flnet.cli.helper.ListHelper;
import bio.cosy.flnet.cli.helper.ProcessResult;
import bio.cosy.flnet.cli.system.FileBO;
import bio.cosy.flnet.cli.system.ProcessBO;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

@ApplicationScoped
public class ComposeBO {

    @Inject
    FileBO fileBO;

    @Inject
    ProcessBO processBO;

    @Inject
    FLNetCliConfig config;

    @Inject
    ComposeBoxBO composeBoxBO;

    @Inject
    KubernetesBO kubernetesBO;

    /**
     * Starts the deployment; with waitSeconds until every service runs and, where it has a health check, is healthy.
     * Containers of services no longer in the compose file are removed.
     */
    public void up(BaseFLNetDeployableInstance instance, boolean pull, Integer waitSeconds) {
        instance.requireInitialized();
        List<String> problems = instance.listStartProblems(fileBO::isFile);
        if (!problems.isEmpty()) {
            throw new CliException(String.join(" ", problems), CliException.ENVIRONMENT);
        }
        if (isKubernetes(instance)) {
            kubernetesBO.up(instance, waitSeconds);
            return;
        }
        composeBoxBO.getBox(instance).ifPresent(box -> box.start(instance));
        if (pull) {
            run(instance, List.of("pull"));
        }
        List<String> up = new ArrayList<>(List.of("up", "-d", "--remove-orphans"));
        if (waitSeconds != null) {
            up.addAll(List.of("--wait", "--wait-timeout", String.valueOf(waitSeconds)));
        }

        run(instance, up);
    }

    /**
     * A box goes away after its services; with volumes its daemon data with it.
     */
    public void down(BaseFLNetDeployableInstance instance, boolean volumes) {
        if (isKubernetes(instance)) {
            kubernetesBO.down(instance, volumes);
            return;
        }
        Optional<DeploymentBox> box = composeBoxBO.getBox(instance);
        if (box.isEmpty()) {
            run(instance, volumes ? List.of("down", "-v") : List.of("down"));
            return;
        }
        if (!volumes && box.get().isRunning(instance)) {
            run(instance, List.of("down"));
        }
        box.get().remove(instance, volumes);
    }

    public void pull(BaseFLNetDeployableInstance instance) {
        if (isKubernetes(instance)) {
            ConsoleHelper.info("The nodes pull the images when the pods start.");
            return;
        }
        run(instance, List.of("pull"));
    }

    public void stop(BaseFLNetDeployableInstance instance, List<String> services) {
        if (isKubernetes(instance)) {
            runKubernetes(instance, kubernetesBO.stop(instance, services));
        } else if (!isBoxStopped(instance)) {
            run(instance, ListHelper.concat(List.of("stop"), services));
        }
    }

    // these services running and the others stopped, e.g. the databases while they are replaced
    public void runOnly(BaseFLNetDeployableInstance instance, List<String> services) {
        if (isKubernetes(instance)) {
            instance.requireInitialized();
            kubernetesBO.runOnly(instance, services).forEach(command -> runKubernetes(instance, command));
            return;
        }
        startBox(instance);
        run(instance, List.of("stop"));
        run(instance, ListHelper.concat(List.of("up", "-d", "--wait"), services));
    }

    public void restart(BaseFLNetDeployableInstance instance, List<String> services) {
        if (isKubernetes(instance)) {
            runKubernetes(instance, kubernetesBO.restart(instance, services));
            return;
        }
        run(instance, ListHelper.concat(List.of("restart"), services));
    }

    // images of a box are in its daemon data
    public void clean(BaseFLNetDeployableInstance instance, boolean images) {
        Optional<DeploymentBox> box = composeBoxBO.getBox(instance);
        if (isKubernetes(instance)) {
            kubernetesBO.down(instance, true);
        } else if (box.isPresent()) {
            box.get().remove(instance, true);
        } else if (images) {
            run(instance, List.of("down", "--volumes", "--remove-orphans", "--rmi", "all"));
        } else {
            run(instance, List.of("down", "--volumes", "--remove-orphans"));
        }
    }

    public void status(BaseFLNetDeployableInstance instance) {
        if (isKubernetes(instance)) {
            runKubernetes(instance, kubernetesBO.status(instance));
        } else if (isBoxStopped(instance)) {
            ConsoleHelper.info(describe(instance) + " is not running.");
        } else {
            run(instance, List.of("ps", "--all"));
        }
    }

    public void logs(BaseFLNetDeployableInstance instance, String tail, boolean follow, List<String> services) {
        if (isKubernetes(instance)) {
            runKubernetes(instance, kubernetesBO.logs(instance, tail, follow, services));
            return;
        }
        List<String> logs = follow ? List.of("logs", "--tail", tail, "--follow") : List.of("logs", "--tail", tail);
        run(instance, ListHelper.concat(logs, services));
    }

    /**
     * Docker compose with these arguments, on the console; a failure ends the command with its exit code.
     */
    public void run(BaseFLNetDeployableInstance instance, List<String> args) {
        instance.requireInitialized();
        int code = processBO.runInteractive(instance.getDirectory(), command(instance, args, ConsoleHelper.isTerminal()));
        if (code != 0) {
            throw ProcessBO.failed(List.of("docker compose " + String.join(" ", args)), code);
        }
    }

    // a box that exists but does not run; false without a box
    public boolean isBoxStopped(BaseFLNetDeployableInstance instance) {
        return composeBoxBO.getBox(instance).filter(box -> !box.isRunning(instance)).isPresent();
    }

    /**
     * The docker compose command line where the services run, for output that is redirected.
     */
    public List<String> command(BaseFLNetDeployableInstance instance, List<String> args) {
        return command(instance, args, false);
    }

    // the output of a command in a running service; input, if given, on its stdin
    public String exec(BaseFLNetDeployableInstance instance, String service, List<String> command, String input) {
        List<String> args = ListHelper.concat(List.of("exec", "-T", service), command);
        return processBO.capture(instance.getDirectory(), command(instance, args), input);
    }

    // a stopped box starts with its services
    public void startBox(BaseFLNetDeployableInstance instance) {
        if (isBoxStopped(instance)) {
            composeBoxBO.getBox(instance).orElseThrow().start(instance);
        }
    }

    /**
     * Images the compose files in directory use, read on this machine.
     */
    public List<String> images(Path directory) {
        return processBO.capture(directory, List.of("docker", "compose", "config", "--images")).lines()
                .map(String::strip).filter(line -> !line.isEmpty()).distinct().toList();
    }

    // into the daemon the instance runs on
    public void pullImages(BaseFLNetDeployableInstance instance, List<String> images) {
        for (String image : images) {
            processBO.require(instance.getDirectory(), docker(instance, List.of("pull", image)));
        }
    }


    public String describe(BaseFLNetDeployableInstance instance) {
        if (isKubernetes(instance)) {
            return kubernetesBO.describe(instance);
        }
        return composeBoxBO.getBox(instance).map(box -> box.describe(instance)).orElse("Docker of this machine");
    }

    public Optional<Path> export(BaseFLNetDeployableInstance instance, String output, boolean keepVariables) {
        instance.requireInitialized();
        List<String> command = new ArrayList<>(List.of("docker", "compose", "config"));
        if (keepVariables) {
            command.add("--no-interpolate");
        }
        if ("-".equals(output)) {
            // stdout carries only the compose file, so it can be piped
            processBO.require(instance.getDirectory(), command);
            return Optional.empty();
        }
        Path target = output == null || output.isEmpty()
                ? instance.resolve(config.compose().generatedFile()) : Path.of(output).toAbsolutePath().normalize();
        // owner only, it holds the secrets unless the variables are kept
        fileBO.createOwnerOnlyFile(target);
        ProcessResult result = processBO.runToFile(instance.getDirectory(), command, target);
        if (result.failed()) {
            fileBO.delete(target);
            throw new CliException("'docker compose config' failed: " + result.reason() + ". Is docker compose installed? "
                    + "Run 'flnet doctor'.", CliException.ENVIRONMENT);
        }
        if (keepVariables) {
            fileBO.setPermissions(target, FileBO.READABLE);
        }
        return Optional.of(target);
    }

    public boolean isRunning(BaseFLNetDeployableInstance instance) {
        return containerStates(instance).map(all -> all.contains("running")).orElse(false);
    }

    public String containerState(BaseFLNetDeployableInstance instance) {
        Optional<List<String>> states = containerStates(instance);
        if (states.isEmpty()) {
            return "unknown (docker not reachable)";
        }
        List<String> all = states.get();
        if (all.isEmpty()) {
            return "not started";
        }
        long running = all.stream().filter("running"::equals).count();
        return running == 0 ? "stopped" : "running " + running + "/" + all.size();
    }

    private Optional<List<String>> containerStates(BaseFLNetDeployableInstance instance) {
        if (isKubernetes(instance)) {
            return kubernetesBO.podStates(instance);
        }
        if (isBoxStopped(instance)) {
            return Optional.of(List.of());
        }
        Optional<String> states = processBO.output(docker(instance, List.of("ps", "--all",
                "--filter", "label=com.docker.compose.project=" + instance.getProjectName(), "--format", "{{.State}}")).toArray(String[]::new));
        return states.map(out -> out.lines().map(String::strip).filter(s -> !s.isEmpty()).toList());
    }

    private List<String> command(BaseFLNetDeployableInstance instance, List<String> args, boolean tty) {
        // kubernetes: 'config' runs here, 'exec' in the pod of the service
        if (isKubernetes(instance) && !args.isEmpty() && "exec".equals(args.getFirst())) {
            return kubernetesBO.exec(instance, args, tty);
        }
        Optional<DeploymentBox> box = composeBoxBO.getBox(instance);
        if (box.isEmpty()) {
            return ListHelper.concat(List.of("docker", "compose"), args);
        }
        if (!box.get().isRunning(instance)) {
            throw new CliException(box.get().describe(instance) + " is not running. Start it with '"
                    + instance.getKind().command("up") + "'.", CliException.ENVIRONMENT);
        }
        return box.get().compose(instance, args, tty);
    }

    private boolean isKubernetes(BaseFLNetDeployableInstance instance) {
        return instance.getRuntime() == DeploymentRuntime.KUBERNETES;
    }

    private void runKubernetes(BaseFLNetDeployableInstance instance, List<String> command) {
        instance.requireInitialized();
        int code = processBO.runInteractive(instance.getDirectory(), command);
        if (code != 0) {
            throw ProcessBO.failed(command, code);
        }
    }

    // a docker command on the daemon of the instance
    private List<String> docker(BaseFLNetDeployableInstance instance, List<String> args) {
        List<String> command = ListHelper.concat(List.of("docker"), args);
        return composeBoxBO.getBox(instance).map(box -> box.exec(instance, command, false)).orElse(command);
    }

}
