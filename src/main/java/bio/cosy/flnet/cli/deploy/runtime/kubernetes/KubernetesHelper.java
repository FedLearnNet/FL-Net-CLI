package bio.cosy.flnet.cli.deploy.runtime.kubernetes;

import bio.cosy.flnet.cli.base.deployment.BaseFLNetDeployableInstance;
import bio.cosy.flnet.cli.base.env.CommonEnv;
import bio.cosy.flnet.cli.config.FLNetCliConfig;
import bio.cosy.flnet.cli.deploy.bundle.DeploymentBundleBO;
import bio.cosy.flnet.cli.deploy.bundle.InstallResult;
import bio.cosy.flnet.cli.helper.CliException;
import bio.cosy.flnet.cli.system.FileBO;
import io.quarkus.qute.Engine;
import io.quarkus.qute.Template;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@ApplicationScoped
public class KubernetesHelper {
    // on every object of kubernetes/, the pods included; tool pods of orch-api do not have it
    static final String DIRECTORY = "kubernetes";
    // file=hash of what flnet wrote into kubernetes/
    static final String WRITTEN = ".written";
    static final String PART_OF = "app.kubernetes.io/part-of=fl-net";
    static final String SERVICE_LABEL = "app.kubernetes.io/name";
    private static final Pattern VARIABLE = Pattern.compile("\\$\\$|\\$\\{([A-Za-z_][A-Za-z0-9_]*)(?:(:?-)([^}]*))?}");
    // after the variables, so a path may be one
    private static final Pattern INCLUDE = Pattern.compile("\\$\\{(file|envfile):([^}]*)}");
    private static final String LOCAL_SERVICE = "ClusterIP";
    private static final String PUBLIC_SERVICE = "LoadBalancer";

    @Inject
    FLNetCliConfig config;

    @Inject
    FileBO fileBO;

    @Inject
    Engine qute;

    @Inject
    DeploymentBundleBO bundleBO;

    // .env, with the paths of this machine absolute and the values only the CLI knows
    public Map<String, String> variables(BaseFLNetDeployableInstance instance) {
        Map<String, String> variables = new LinkedHashMap<>(fileBO.readEnv(instance.getEnvFile()));
        variables.put(CommonEnv.FLNET_DEPLOYMENT_DIR.key(), instance.getDirectory().toAbsolutePath().toString());
        instance.getHostPaths().forEach((key, path) -> variables.put(key, instance.getDirectory().resolve(path).toAbsolutePath().toString()));
        variables.putAll(instance.getPortEnv());
        variables.put("FLNET_SERVICE_TYPE", serviceType(instance));
        return variables;
    }

    // LoadBalancer unless every port listens on this machine only
    public String serviceType(BaseFLNetDeployableInstance instance) {
        return config.kubernetes().serviceType().orElse(
                instance.getPublishedPorts().values().stream().allMatch(BaseFLNetDeployableInstance.LOCALHOST::equals)
                        ? LOCAL_SERVICE : PUBLIC_SERVICE);
    }

    /**
     * ${VAR}, ${VAR:-default} and ${VAR-default} as in compose, $$ for a $; $VAR and $(VAR) stay for shells and Kubernetes.
     */
    public String interpolate(String content, Map<String, String> variables, String file) {
        Matcher matcher = VARIABLE.matcher(content);
        StringBuilder result = new StringBuilder();
        while (matcher.find()) {
            String name = matcher.group(1);
            String value;
            if (name == null) {
                value = "$";
            } else if (matcher.group(2) == null) {
                value = variables.get(name);
                if (value == null) {
                    throw new CliException(file + " uses ${" + name + "}, which the .env does not set.", CliException.ENVIRONMENT);
                }
            } else {
                String set = variables.get(name);
                boolean empty = set == null || (":-".equals(matcher.group(2)) && set.isEmpty());
                value = empty ? matcher.group(3) : set;
            }
            matcher.appendReplacement(result, Matcher.quoteReplacement(value));
        }
        matcher.appendTail(result);
        return result.toString();
    }

    /**
     * ${file:path} the file base64-encoded, ${envfile:path} its variables as {"KEY": "base64"}; paths from the deployment directory.
     */
    public String include(String content, Path directory, String file) {
        Matcher matcher = INCLUDE.matcher(content);
        StringBuilder result = new StringBuilder();
        while (matcher.find()) {
            String path = matcher.group(2).strip();
            Path source = directory.resolve(path);
            if (path.isEmpty() || !fileBO.isFile(source)) {
                throw new CliException(file + " includes '" + path + "', which is not a file.", CliException.ENVIRONMENT);
            }
            String value;
            if ("file".equals(matcher.group(1))) {
                value = Base64.getEncoder().encodeToString(fileBO.readBytes(source));
            } else {
                List<String> entries = new ArrayList<>();
                fileBO.readEnv(source).forEach((key, set) -> entries.add("\"" + key + "\": \"" + base64(set) + "\""));
                value = "{" + String.join(", ", entries) + "}";
            }
            matcher.appendReplacement(result, Matcher.quoteReplacement(value));
        }
        matcher.appendTail(result);
        return result.toString();
    }

    public String hash(String content) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String base64(String value) {
        return Base64.getEncoder().encodeToString(value.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * The Kubernetes files of the bundle with the .env filled in, into kubernetes/: the reverse proxy of the profile only. A file
     * edited there stays unless refreshed; the others follow the .env and the included files, and those no longer in the bundle go.
     */
    public InstallResult write(BaseFLNetDeployableInstance instance, Path bundleDir, boolean refresh) {
        Path target = instance.getDirectory().resolve(DIRECTORY);
        fileBO.createOwnerOnlyDirectory(target);
        Map<String, String> variables = variables(instance);
        List<String> profiles = List.of(variables.getOrDefault(CommonEnv.COMPOSE_PROFILES.key(), "").split(","));
        // file -> hash of what flnet wrote, to tell edited files
        Map<String, String> before = fileBO.readEnv(target.resolve(WRITTEN));
        Map<String, String> after = new TreeMap<>();
        List<String> written = new ArrayList<>();
        List<String> kept = new ArrayList<>();
        Set<String> templates = new HashSet<>();
        for (String template : bundleBO.kubernetesTemplates(instance.getKind(), bundleDir)) {
            String[] parts = template.split("/");
            String name = parts[parts.length - 1];
            templates.add(name);
            Path destination = target.resolve(name);
            if (parts.length > 2 && !profiles.contains(parts[1])) {
                fileBO.delete(destination);
                continue;
            }
            String current = fileBO.exists(destination) ? fileBO.read(destination) : null;
            if (current != null && !refresh && !hash(current).equals(before.get(name))) {
                kept.add(DIRECTORY + "/" + name);
                after.put(name, before.getOrDefault(name, ""));
                continue;
            }
            String content = include(interpolate(bundleBO.read(instance.getKind(), bundleDir, template), variables, template),
                    instance.getDirectory(), template);
            after.put(name, hash(content));
            if (!content.equals(current)) {
                fileBO.write(destination, content, FileBO.OWNER_ONLY);
                written.add(DIRECTORY + "/" + name);
            }
        }
        // of an earlier bundle, unless edited
        before.keySet().stream().filter(name -> !templates.contains(name)).forEach(name -> {
            Path old = target.resolve(name);
            if (refresh || !fileBO.exists(old) || hash(fileBO.read(old)).equals(before.get(name))) {
                fileBO.delete(old);
            } else {
                after.put(name, before.get(name));
            }
        });
        fileBO.writeEnv(target.resolve(WRITTEN), after);
        return new InstallResult(written, kept);
    }
    public List<String> kubectl(BaseFLNetDeployableInstance instance, String... args) {
        List<String> command = new ArrayList<>(List.of("kubectl"));
        config.kubernetes().context().ifPresent(context -> command.addAll(List.of("--context", context)));
        command.addAll(List.of("--namespace", instance.getProjectName()));
        command.addAll(List.of(args));
        return command;
    }

    // templates/kubernetes/namespace.json for the instance
    public String namespace(BaseFLNetDeployableInstance instance) {
        Template template = qute.getTemplate("kubernetes/namespace.json");
        if (template == null) {
            throw new IllegalStateException("Template kubernetes/namespace.json is missing, the CLI was built incorrectly.");
        }
        return template.data("name", instance.getProjectName()).render();
    }

    public String selector(List<String> services) {
        return services.isEmpty() ? PART_OF : SERVICE_LABEL + " in (" + String.join(",", services) + ")";
    }
}
