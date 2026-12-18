package bio.cosy.flnet.cli.deploy.runtime.kubernetes;

import bio.cosy.flnet.cli.base.deployment.BaseFLNetDeployableInstance;
import bio.cosy.flnet.cli.config.FLNetCliConfig;
import bio.cosy.flnet.cli.helper.CliException;
import bio.cosy.flnet.cli.helper.ConsoleHelper;
import bio.cosy.flnet.cli.system.ProcessBO;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import java.util.List;
import java.util.Locale;
import java.util.Optional;

@ApplicationScoped
public class KubernetesBO {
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


    /**
     * kubernetes/ with the current .env and included files, then applied; fl-net objects no longer in it go away, others in the
     * namespace stay. A changed Secret restarts the pods, which read them at start only.
     */
    public void up(BaseFLNetDeployableInstance instance, Integer waitSeconds) {
        helper.write(instance, null, false);
        String files = instance.getDirectory().resolve(KubernetesHelper.DIRECTORY).toString();
        ConsoleHelper.info("Applying " + KubernetesHelper.DIRECTORY + "/ to " + describe(instance));
        processBO.capture(null, helper.kubectl(instance, "apply", "--filename", "-"), helper.namespace(instance));
        String applied = processBO.capture(null, helper.kubectl(instance, "apply", "--filename", files));
        List<String> prune = helper.kubectl(instance, "apply", "--prune", "--selector", KubernetesHelper.PART_OF);
        PRUNED.forEach(kind -> prune.add("--prune-allowlist=" + kind));
        prune.addAll(List.of("--filename", files));
        processBO.capture(null, prune);
        if (applied.lines().anyMatch(line -> line.startsWith("secret/") && line.endsWith(" configured"))) {
            ConsoleHelper.info("Secrets changed, restarting the pods.");
            processBO.require(null, helper.kubectl(instance, "rollout", "restart", WORKLOADS, "--selector", KubernetesHelper.PART_OF));
        }
        if (waitSeconds != null) {
            processBO.require(null, helper.kubectl(instance, "rollout", "status", WORKLOADS, "--selector", KubernetesHelper.PART_OF, "--timeout=" + waitSeconds + "s"));
        }
    }

    // with volumes the namespace and its claims; otherwise the claims stay
    public void down(BaseFLNetDeployableInstance instance, boolean volumes) {
        if (volumes) {
            processBO.require(null, helper.kubectl(instance, "delete", "namespace", instance.getProjectName(), "--ignore-not-found", "--wait=true"));
        } else {
            processBO.require(null, helper.kubectl(instance, "delete", WORKLOADS + ",service,secret,configmap,serviceaccount,role,rolebinding",
                    "--selector", KubernetesHelper.PART_OF, "--ignore-not-found", "--wait=true"));
        }
    }

    public List<String> stop(BaseFLNetDeployableInstance instance, List<String> services) {
        return helper.kubectl(instance, "scale", WORKLOADS, "--selector", helper.selector(services), "--replicas=0");
    }

    // the others scaled to 0, these to 1 and ready; 'up' scales all back
    public List<List<String>> runOnly(BaseFLNetDeployableInstance instance, List<String> services) {
        String these = helper.selector(services);
        String others = KubernetesHelper.PART_OF + "," + KubernetesHelper.SERVICE_LABEL + " notin (" + String.join(",", services) + ")";
        return List.of(helper.kubectl(instance, "scale", WORKLOADS, "--selector", others, "--replicas=0"),
                helper.kubectl(instance, "scale", WORKLOADS, "--selector", these, "--replicas=1"),
                helper.kubectl(instance, "rollout", "status", WORKLOADS, "--selector", these, "--timeout=" + READY_SECONDS + "s"));
    }

    public List<String> restart(BaseFLNetDeployableInstance instance, List<String> services) {
        return helper.kubectl(instance, "rollout", "restart", WORKLOADS, "--selector", helper.selector(services));
    }

    public List<String> status(BaseFLNetDeployableInstance instance) {
        return helper.kubectl(instance, "get", "pods", "--selector", KubernetesHelper.PART_OF, "--output", "wide");
    }

    public List<String> logs(BaseFLNetDeployableInstance instance, String tail, boolean follow, List<String> services) {
        List<String> logs = helper.kubectl(instance, "logs", "--selector", helper.selector(services), "--prefix", "--all-containers",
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
        String workload = processBO.capture(null, helper.kubectl(instance, "get", WORKLOADS, "--selector", helper.selector(List.of(service)), "--output", "name"))
                .lines().findFirst()
                .orElseThrow(() -> new CliException("Service " + service + " does not run in " + describe(instance) + ".", CliException.ENVIRONMENT));
        List<String> exec = helper.kubectl(instance, "exec", "--stdin");
        if (tty) {
            exec.add("--tty");
        }
        exec.addAll(List.of(workload, "--container", service, "--"));
        exec.addAll(args.subList(at + 1, args.size()));
        return exec;
    }

    // like 'docker ps': running, pending, ...; empty without access to the cluster
    public Optional<List<String>> podStates(BaseFLNetDeployableInstance instance) {
        return processBO.output(helper.kubectl(instance, "get", "pods", "--selector", KubernetesHelper.PART_OF, "--output",
                        "jsonpath={range .items[*]}{.status.phase}{\"\\n\"}{end}").toArray(String[]::new))
                .map(out -> out.lines().map(String::strip).filter(state -> !state.isEmpty()).map(state -> state.toLowerCase(Locale.ROOT)).toList());
    }

    public String describe(BaseFLNetDeployableInstance instance) {
        return "namespace " + instance.getProjectName() + config.kubernetes().context().map(context -> " (context " + context + ")").orElse("");
    }
}
