package bio.cosy.flnet.cli.deploy.runtime;

import bio.cosy.flnet.cli.base.deployment.BaseFLNetDeployableInstance;
import bio.cosy.flnet.cli.base.deployment.DeploymentRuntime;
import bio.cosy.flnet.cli.helper.CliException;
import bio.cosy.flnet.cli.system.ProcessBO;
import jakarta.inject.Inject;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * The own Docker daemon of an instance, in a container (DinD) or a pod (Kubernetes). Compose runs inside it.
 */
public abstract class DeploymentBox {

    @Inject
    protected ProcessBO processBO;
    /**
     * Daemon on the socket only; inner networks apart from those of the host, and with the MTU of the box,
     * which is lower in many clusters.
     */
    static final String DAEMON_SCRIPT = "mtu=$(cat /sys/class/net/eth0/mtu 2>/dev/null || echo 1500); "
            + "exec dockerd-entrypoint.sh dockerd --host=unix:///var/run/docker.sock --bip=172.31.0.1/24 "
            + "--default-address-pool=base=172.30.0.0/16,size=24 --mtu=$mtu "
            + "--default-network-opt=bridge=com.docker.network.driver.mtu=$mtu";
    private static final int DAEMON_WAIT_SECONDS = 120;

    public abstract DeploymentRuntime runtime();

    // also the name of its daemon, so flnet knows when it runs inside
    public abstract String hostName(BaseFLNetDeployableInstance instance);

    public abstract boolean isRunning(BaseFLNetDeployableInstance instance);

    // starts or updates the box; Kubernetes also copies the deployment files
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
