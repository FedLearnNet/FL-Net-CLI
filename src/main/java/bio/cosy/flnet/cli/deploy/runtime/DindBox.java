package bio.cosy.flnet.cli.deploy.runtime;

import bio.cosy.flnet.cli.base.deployment.BaseFLNetDeployableInstance;
import bio.cosy.flnet.cli.base.deployment.DeploymentRuntime;
import bio.cosy.flnet.cli.config.FLNetCliConfig;
import bio.cosy.flnet.cli.helper.ConsoleHelper;
import bio.cosy.flnet.cli.helper.ListHelper;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.TreeMap;

/**
 * A privileged FL-Net DinD container per instance. The deployment directory and outside files compose mounts keep their
 * paths in it; its daemon data is the volume of the same name.
 */
@ApplicationScoped
public class DindBox extends DeploymentBox {
    private static final String SPEC_LABEL = "flnet.spec";

    @Inject
    FLNetCliConfig config;

    @Override
    public DeploymentRuntime runtime() {
        return DeploymentRuntime.DIND;
    }

    @Override
    public String hostName(BaseFLNetDeployableInstance instance) {
        return instance.getProjectName() + "-dind";
    }

    @Override
    public boolean isRunning(BaseFLNetDeployableInstance instance) {
        return inspect(instance).map(state -> state.startsWith("true ")).orElse(false);
    }

    @Override
    public void start(BaseFLNetDeployableInstance instance) {
        String name = hostName(instance);
        List<String> run = runArguments(instance);
        String spec = hash(run);
        Optional<String> state = inspect(instance);
        if (state.isPresent() && !state.get().endsWith(" " + spec)) {
            ConsoleHelper.info("Recreating " + describe(instance) + " for changed ports or mounts; its data stays.");
            processBO.capture(null, List.of("docker", "rm", "--force", name));
            state = Optional.empty();
        }
        if (state.isEmpty()) {
            ConsoleHelper.info("Starting " + describe(instance));
            processBO.capture(null, ListHelper.concat(List.of("docker", "run", "--detach", "--name", name, "--label", SPEC_LABEL + "=" + spec), run));
        } else if (!state.get().startsWith("true ")) {
            processBO.capture(null, List.of("docker", "start", name));
        }
        waitForDaemon(instance);
    }

    @Override
    public void remove(BaseFLNetDeployableInstance instance, boolean data) {
        String name = hostName(instance);
        if (inspect(instance).isPresent()) {
            processBO.capture(null, List.of("docker", "rm", "--force", name));
        }
        if (data && processBO.probe("docker", "volume", "inspect", name).isPresent()) {
            processBO.capture(null, List.of("docker", "volume", "rm", name));
        }
    }

    @Override
    public List<String> exec(BaseFLNetDeployableInstance instance, List<String> command, boolean tty) {
        List<String> exec = new ArrayList<>(List.of("docker", "exec", "--interactive"));
        if (tty) {
            exec.add("--tty");
        }
        exec.add(hostName(instance));
        exec.addAll(command);
        return exec;
    }

    @Override
    public String describe(BaseFLNetDeployableInstance instance) {
        return "DinD container " + hostName(instance);
    }

    @Override
    protected String projectDir(BaseFLNetDeployableInstance instance) {
        return instance.getDirectory().toString();
    }

    List<String> runArguments(BaseFLNetDeployableInstance instance) {
        String name = hostName(instance);
        Path directory = instance.getDirectory();
        List<String> args = new ArrayList<>(List.of("--privileged", "--restart", "unless-stopped", "--hostname", name,
                "--volume", name + ":/var/lib/docker", "--volume", directory + ":" + directory, "--add-host", "host.docker.internal:host-gateway"));
        extraHosts(instance).forEach((ip, names) -> names.forEach(host -> args.addAll(List.of("--add-host", host + ":" + ip))));
        if (fileBO.isDirectory(directory.resolve(CERTS_DIR))) {
            args.addAll(List.of("--volume", directory.resolve(CERTS_DIR) + ":/etc/docker/certs.d:ro"));
        }
        instance.getHostPaths().values().stream().filter(path -> !path.startsWith(directory))
                .forEach(path -> args.addAll(List.of("--volume", path + ":" + path + ":ro")));
        new TreeMap<>(instance.getPublishedPorts()).forEach((port, ip) -> args.addAll(List.of("--publish", ip + ":" + port + ":" + port)));
        args.add(image(config.dind().image()));
        return args;
    }

    // "<running> <spec>", empty without container
    private Optional<String> inspect(BaseFLNetDeployableInstance instance) {
        return processBO.probe("docker", "container", "inspect", "--format",
                "{{.State.Running}} {{index .Config.Labels \"" + SPEC_LABEL + "\"}}", hostName(instance));
    }
}
