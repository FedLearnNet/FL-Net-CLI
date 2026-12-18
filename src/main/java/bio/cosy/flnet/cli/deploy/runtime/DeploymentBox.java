package bio.cosy.flnet.cli.deploy.runtime;

import bio.cosy.flnet.cli.base.deployment.BaseFLNetDeployableInstance;
import bio.cosy.flnet.cli.base.deployment.DeploymentRuntime;
import bio.cosy.flnet.cli.helper.CliException;
import bio.cosy.flnet.cli.network.FLNetNetworkBO;
import bio.cosy.flnet.cli.system.FileBO;
import bio.cosy.flnet.cli.system.ProcessBO;
import jakarta.inject.Inject;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * The own Docker daemon of an instance, in a container (DinD). Compose runs inside it.
 */
public abstract class DeploymentBox {

    // in the deployment directory: registry CAs of the box daemon (layout of /etc/docker/certs.d) and its extra hosts
    public static final String CERTS_DIR = "certs.d";
    public static final String HOSTS_FILE = "hosts";
    private static final int DAEMON_WAIT_SECONDS = 120;

    @Inject
    protected ProcessBO processBO;

    @Inject
    protected FileBO fileBO;

    @Inject
    FLNetNetworkBO networkBO;

    public abstract DeploymentRuntime runtime();

    // also the name of its daemon, so flnet knows when it runs inside
    public abstract String hostName(BaseFLNetDeployableInstance instance);

    public abstract boolean isRunning(BaseFLNetDeployableInstance instance);

    // starts or updates the box
    public abstract void start(BaseFLNetDeployableInstance instance);

    // with data also the volumes and images of its daemon
    public abstract void remove(BaseFLNetDeployableInstance instance, boolean data);

    public abstract List<String> exec(BaseFLNetDeployableInstance instance, List<String> command, boolean tty);

    public abstract String describe(BaseFLNetDeployableInstance instance);

    // directory of the deployment in the box
    protected abstract String projectDir(BaseFLNetDeployableInstance instance);

    // published by the box, so the services listen on all its interfaces
    protected Map<String, String> env(BaseFLNetDeployableInstance instance) {
        return instance.getAllInterfacesEnv();
    }

    // without a tag the one of the CLI, like the FL-Net images
    protected String image(String configured) {
        return configured.substring(configured.lastIndexOf('/') + 1).contains(":") ? configured : configured + ":" + networkBO.imageTag();
    }

    // ip -> host names of the hosts file, like /etc/hosts
    protected Map<String, List<String>> extraHosts(BaseFLNetDeployableInstance instance) {
        Map<String, List<String>> hosts = new LinkedHashMap<>();
        Path file = instance.getDirectory().resolve(HOSTS_FILE);
        if (!fileBO.isFile(file)) {
            return hosts;
        }
        for (String line : fileBO.readLines(file)) {
            List<String> fields = List.of(line.replaceAll("#.*", "").strip().split("\\s+"));
            if (fields.size() > 1) {
                hosts.computeIfAbsent(fields.getFirst(), ip -> new ArrayList<>()).addAll(fields.subList(1, fields.size()));
            }
        }
        return hosts;
    }

    // shell variables beat .env in compose
    public List<String> compose(BaseFLNetDeployableInstance instance, List<String> args, boolean tty) {
        List<String> command = new ArrayList<>(List.of("sh", "-c", "cd \"$0\" && exec env \"$@\"", projectDir(instance)));
        env(instance).forEach((key, value) -> command.add(key + "=" + value));
        command.addAll(List.of("docker", "compose"));
        command.addAll(args);
        return exec(instance, command, tty);
    }

    protected void waitForDaemon(BaseFLNetDeployableInstance instance) {
        String[] info = exec(instance, List.of("docker", "info", "--format", "{{.ServerVersion}}"), false).toArray(String[]::new);
        long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(DAEMON_WAIT_SECONDS);
        while (processBO.probe(info).isEmpty()) {
            if (System.nanoTime() > until) {
                throw new CliException("The Docker daemon in " + describe(instance) + " did not start within " + DAEMON_WAIT_SECONDS
                        + " seconds. Check its log.", CliException.ENVIRONMENT);
            }
            try {
                Thread.sleep(1000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw CliException.aborted();
            }
        }
    }

    static String hash(List<String> values) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(String.join("\n", values).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest, 0, 6);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
