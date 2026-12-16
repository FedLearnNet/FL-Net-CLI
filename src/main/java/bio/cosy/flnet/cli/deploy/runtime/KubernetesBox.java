package bio.cosy.flnet.cli.deploy.runtime;

import bio.cosy.flnet.cli.base.deployment.BaseFLNetDeployableInstance;
import bio.cosy.flnet.cli.base.deployment.DeploymentRuntime;
import bio.cosy.flnet.cli.base.env.CommonEnv;
import bio.cosy.flnet.cli.config.FLNetCliConfig;
import bio.cosy.flnet.cli.deploy.backup.BackupHelper;
import bio.cosy.flnet.cli.helper.ConsoleHelper;
import bio.cosy.flnet.cli.helper.ProcessResult;
import bio.cosy.flnet.cli.helper.TarHelper;
import bio.cosy.flnet.cli.system.FileBO;
import io.quarkus.qute.Engine;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

/**
 * A privileged docker:dind pod per instance: namespace, StatefulSet and Service named after the compose project.
 * One volume holds the daemon data and a copy of the deployment files, which 'up' refreshes.
 */
@ApplicationScoped
public class KubernetesBox extends DeploymentBox {
    static final String FILES = "/flnet/files";
    static final String MOUNTS = "/flnet/mounts";
    private static final String CONTAINER = "docker";
    private static final String LOCAL_SERVICE = "ClusterIP";
    private static final String PUBLIC_SERVICE = "LoadBalancer";

    @Inject
    FLNetCliConfig config;

    @Inject
    FileBO fileBO;

    @Inject
    Engine qute;

    @Override
    public DeploymentRuntime runtime() {
        return DeploymentRuntime.KUBERNETES;
    }

    @Override
    public String hostName(BaseFLNetDeployableInstance instance) {
        return instance.getProjectName() + "-0";
    }

    @Override
    public boolean isRunning(BaseFLNetDeployableInstance instance) {
        return processBO.probe(kubectl(instance, "get", "pod", hostName(instance), "--output", "jsonpath={.status.phase}")
                .toArray(String[]::new)).filter("Running"::equals).isPresent();
    }

    @Override
    public void start(BaseFLNetDeployableInstance instance) {
        String name = instance.getProjectName();
        ConsoleHelper.info("Applying " + describe(instance));
        processBO.capture(null, kubectl(instance, "apply", "--filename", "-"), manifest(instance));
        processBO.require(null, kubectl(instance, "rollout", "status", "statefulset/" + name, "--timeout=600s"));
        waitForDaemon(instance);
        copyFiles(instance);
        ConsoleHelper.info("Reached through service " + name + " (" + serviceType(instance) + "):");
        ConsoleHelper.command(String.join(" ", kubectl(instance, "get", "service", name)));
    }

    @Override
    public void remove(BaseFLNetDeployableInstance instance, boolean data) {
        String name = instance.getProjectName();
        if (data) {
            processBO.require(null, kubectl(instance, "delete", "namespace", name, "--ignore-not-found", "--wait=true"));
        } else {
            processBO.require(null, kubectl(instance, "delete", "statefulset,service", name, "--ignore-not-found",
                    "--cascade=foreground", "--wait=true"));
        }
    }

    @Override
    public List<String> exec(BaseFLNetDeployableInstance instance, List<String> command, boolean tty) {
        List<String> exec = kubectl(instance, "exec", "--stdin");
        if (tty) {
            exec.add("--tty");
        }
        exec.addAll(List.of(hostName(instance), "--container", CONTAINER, "--"));
        exec.addAll(command);
        return exec;
    }

    @Override
    public String describe(BaseFLNetDeployableInstance instance) {
        return "pod " + instance.getProjectName() + "/" + hostName(instance)
                + config.kubernetes().context().map(context -> " (context " + context + ")").orElse("");
    }

    @Override
    protected String projectDir(BaseFLNetDeployableInstance instance) {
        return FILES;
    }

    // the Admin Center updater needs the host, so it is off; paths of the host point to their copies
    @Override
    protected Map<String, String> env(BaseFLNetDeployableInstance instance) {
        Map<String, String> env = new LinkedHashMap<>(super.env(instance));
        env.put(CommonEnv.FLNET_DEPLOYMENT_DIR.key(), "");
        instance.getHostPaths().forEach((key, path) -> env.put(key, boxPath(instance, key, path)));
        return env;
    }

    // JSON, which kubectl reads like YAML
    String manifest(BaseFLNetDeployableInstance instance) {
        return qute.getTemplate("kubernetes/manifest.json")
                .data("name", instance.getProjectName())
                .data("serviceType", serviceType(instance))
                .data("ports", new TreeSet<>(instance.getPublishedPorts().keySet()))
                .data("container", CONTAINER)
                .data("image", config.dind().image())
                .data("script", DAEMON_SCRIPT)
                .data("storage", config.kubernetes().storage())
                .data("storageClass", config.kubernetes().storageClass().orElse(null))
                .render();
    }

    // LoadBalancer unless every port listens on this machine only
    String serviceType(BaseFLNetDeployableInstance instance) {
        return config.kubernetes().serviceType().orElse(
                instance.getPublishedPorts().values().stream().allMatch(BaseFLNetDeployableInstance.LOCALHOST::equals)
                        ? LOCAL_SERVICE : PUBLIC_SERVICE);
    }

    static String boxPath(BaseFLNetDeployableInstance instance, String key, Path path) {
        Path directory = instance.getDirectory();
        return path.startsWith(directory) ? FILES + "/" + directory.relativize(path) : MOUNTS + "/" + key + "/" + path.getFileName();
    }

    // backups stay on this machine; files deleted here stay in the pod
    private void copyFiles(BaseFLNetDeployableInstance instance) {
        Path directory = instance.getDirectory();
        ConsoleHelper.info("Copying " + directory + " into the pod");
        processBO.pipe(directory, TarHelper.pack(directory, BackupHelper.DIRECTORY), exec(instance, TarHelper.unpack(FILES), false));
        instance.getHostPaths().forEach((key, path) -> {
            if (path.startsWith(directory)) {
                return;
            }
            String target = boxPath(instance, key, path);
            if (fileBO.isDirectory(path)) {
                // large model files, copied once
                if (processBO.probe(exec(instance, List.of("test", "-d", target), false).toArray(String[]::new)).isEmpty()) {
                    ConsoleHelper.info("Copying " + path + " into the pod");
                    processBO.pipe(path, TarHelper.pack(path), exec(instance, TarHelper.unpack(target), false));
                }
            } else {
                ProcessResult result = processBO.runFromFile(null, exec(instance,
                        List.of("sh", "-c", "mkdir -p \"$(dirname \"$0\")\" && cat > \"$0\"", target), false), path);
                result.requireSuccess("Copying " + path + " into the pod");
            }
        });
    }

    private List<String> kubectl(BaseFLNetDeployableInstance instance, String... args) {
        List<String> command = new ArrayList<>(List.of("kubectl"));
        config.kubernetes().context().ifPresent(context -> command.addAll(List.of("--context", context)));
        command.addAll(List.of("--namespace", instance.getProjectName()));
        command.addAll(List.of(args));
        return command;
    }
}
