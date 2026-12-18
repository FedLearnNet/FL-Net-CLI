package bio.cosy.flnet.cli.deploy.runtime.kubernetes;

import bio.cosy.flnet.cli.base.deployment.BaseFLNetDeployableInstance;
import bio.cosy.flnet.cli.config.FLNetCliConfig;
import bio.cosy.flnet.cli.helper.CliException;
import bio.cosy.flnet.cli.helper.ConsoleHelper;
import bio.cosy.flnet.cli.system.ProcessBO;
import io.quarkus.qute.Engine;
import io.quarkus.qute.Template;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.stream.Collectors;

@ApplicationScoped
public class KubernetesBO {
    // on every object of kubernetes/, the pods included; tool pods of orch-api do not have it
    static final String PART_OF = "app.kubernetes.io/part-of=fl-net";
    static final String SERVICE_LABEL = "app.kubernetes.io/name";
    private static final String WORKLOADS = "deployment,statefulset";
    private static final int READY_SECONDS = 600;
    private static final List<String> PRUNED = List.of("core/v1/Service", "core/v1/Secret", "core/v1/ConfigMap", "core/v1/ServiceAccount",
            "apps/v1/Deployment", "apps/v1/StatefulSet", "rbac.authorization.k8s.io/v1/Role", "rbac.authorization.k8s.io/v1/RoleBinding");

    @Inject
    FLNetCliConfig config;

    @Inject
    ProcessBO processBO;

    @Inject
    KubernetesHelper helper;

    @Inject
    Engine qute;

    /**
     * kubernetes/ with the current .env and included files, then applied; fl-net objects no longer in it go away, others in the
     * namespace stay. A changed Secret restarts the pods, which read them at start only.
     */
    public void up(BaseFLNetDeployableInstance instance, Integer waitSeconds) {
        helper.update(instance);
        String files = instance.getDirectory().resolve(KubernetesHelper.DIRECTORY).toString();
        ConsoleHelper.info("Applying " + KubernetesHelper.DIRECTORY + "/ to " + describe(instance));
        processBO.capture(null, kubectl(instance, "apply", "--filename", "-"), namespace(instance));
        String applied = processBO.capture(null, kubectl(instance, "apply", "--filename", files));
        List<String> prune = kubectl(instance, "apply", "--prune", "--selector", PART_OF);
        PRUNED.forEach(kind -> prune.add("--prune-allowlist=" + kind));
        prune.addAll(List.of("--filename", files));
        processBO.capture(null, prune);
        if (applied.lines().anyMatch(line -> line.startsWith("secret/") && line.endsWith(" configured"))) {
            ConsoleHelper.info("Secrets changed, restarting the pods.");
            processBO.require(null, kubectl(instance, "rollout", "restart", WORKLOADS, "--selector", PART_OF));
        }
        if (waitSeconds != null) {
            processBO.require(null, kubectl(instance, "rollout", "status", WORKLOADS, "--selector", PART_OF, "--timeout=" + waitSeconds + "s"));
        }
    }

    // with volumes the namespace and its claims; otherwise the claims stay
    public void down(BaseFLNetDeployableInstance instance, boolean volumes) {
        if (volumes) {
            processBO.require(null, kubectl(instance, "delete", "namespace", instance.getProjectName(), "--ignore-not-found", "--wait=true"));
        } else {
            String kinds = PRUNED.stream().map(kind -> kind.substring(kind.lastIndexOf('/') + 1).toLowerCase(Locale.ROOT))
                    .collect(Collectors.joining(","));
            processBO.require(null, kubectl(instance, "delete", kinds, "--selector", PART_OF, "--ignore-not-found", "--wait=true"));
        }
    }

    public List<String> stop(BaseFLNetDeployableInstance instance, List<String> services) {
        return kubectl(instance, "scale", WORKLOADS, "--selector", selector(services), "--replicas=0");
    }

    // the others scaled to 0, these to 1 and ready; 'up' scales all back
    public List<List<String>> runOnly(BaseFLNetDeployableInstance instance, List<String> services) {
        String these = selector(services);
        String others = PART_OF + "," + SERVICE_LABEL + " notin (" + String.join(",", services) + ")";
        return List.of(kubectl(instance, "scale", WORKLOADS, "--selector", others, "--replicas=0"),
                kubectl(instance, "scale", WORKLOADS, "--selector", these, "--replicas=1"),
                kubectl(instance, "rollout", "status", WORKLOADS, "--selector", these, "--timeout=" + READY_SECONDS + "s"));
    }

    public List<String> restart(BaseFLNetDeployableInstance instance, List<String> services) {
        return kubectl(instance, "rollout", "restart", WORKLOADS, "--selector", selector(services));
    }

    public List<String> status(BaseFLNetDeployableInstance instance) {
        return kubectl(instance, "get", "pods", "--selector", PART_OF, "--output", "wide");
    }

    public List<String> logs(BaseFLNetDeployableInstance instance, String tail, boolean follow, List<String> services) {
        List<String> logs = kubectl(instance, "logs", "--selector", selector(services), "--prefix", "--all-containers",
                "--max-log-requests", "20", "--tail", "all".equals(tail) ? "-1" : tail);
        if (follow) {
            logs.add("--follow");
        }
        return logs;
    }

    /**
     * 'exec [-T] service command...' of compose in the pod of the service.
     */
    public List<String> exec(BaseFLNetDeployableInstance instance, List<String> args, boolean tty) {
        int at = 1;
        while (at < args.size() && args.get(at).startsWith("-")) {
            at++;
        }
        if (at >= args.size()) {
            throw new IllegalArgumentException("No service in " + args);
        }
        String service = args.get(at);
        String workload = processBO.capture(null, kubectl(instance, "get", WORKLOADS, "--selector", selector(List.of(service)), "--output", "name"))
                .lines().findFirst()
                .orElseThrow(() -> new CliException("Service " + service + " does not run in " + describe(instance) + ".", CliException.ENVIRONMENT));
        List<String> exec = kubectl(instance, "exec", "--stdin");
        if (tty) {
            exec.add("--tty");
        }
        exec.addAll(List.of(workload, "--container", service, "--"));
        exec.addAll(args.subList(at + 1, args.size()));
        return exec;
    }

    // like 'docker ps': running, pending, ...; empty without access to the cluster
    public Optional<List<String>> podStates(BaseFLNetDeployableInstance instance) {
        return processBO.output(kubectl(instance, "get", "pods", "--selector", PART_OF, "--output",
                        "jsonpath={range .items[*]}{.status.phase}{\"\\n\"}{end}").toArray(String[]::new))
                .map(out -> out.lines().map(String::strip).filter(state -> !state.isEmpty()).map(state -> state.toLowerCase(Locale.ROOT)).toList());
    }

    public String describe(BaseFLNetDeployableInstance instance) {
        return "namespace " + instance.getProjectName() + config.kubernetes().context().map(context -> " (context " + context + ")").orElse("");
    }

    List<String> kubectl(BaseFLNetDeployableInstance instance, String... args) {
        List<String> command = new ArrayList<>(List.of("kubectl"));
        config.kubernetes().context().ifPresent(context -> command.addAll(List.of("--context", context)));
        command.addAll(List.of("--namespace", instance.getProjectName()));
        command.addAll(List.of(args));
        return command;
    }

    // templates/kubernetes/namespace.json for the instance
    String namespace(BaseFLNetDeployableInstance instance) {
        Template template = qute.getTemplate("kubernetes/namespace.json");
        if (template == null) {
            throw new IllegalStateException("Template kubernetes/namespace.json is missing, the CLI was built incorrectly.");
        }
        return template.data("name", instance.getProjectName()).render();
    }

    private static String selector(List<String> services) {
        return services.isEmpty() ? PART_OF : SERVICE_LABEL + " in (" + String.join(",", services) + ")";
    }
}
