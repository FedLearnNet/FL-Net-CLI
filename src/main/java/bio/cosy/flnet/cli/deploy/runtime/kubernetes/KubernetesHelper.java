package bio.cosy.flnet.cli.deploy.runtime.kubernetes;

import bio.cosy.flnet.cli.base.deployment.BaseFLNetDeployableInstance;
import bio.cosy.flnet.cli.base.env.CommonEnv;
import bio.cosy.flnet.cli.config.FLNetCliConfig;
import bio.cosy.flnet.cli.deploy.bundle.DeploymentBundleBO;
import bio.cosy.flnet.cli.deploy.bundle.InstallResult;
import bio.cosy.flnet.cli.helper.CliException;
import bio.cosy.flnet.cli.system.FileBO;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.MatchResult;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@ApplicationScoped
public class KubernetesHelper {
    static final String DIRECTORY = "kubernetes";
    // file=hash of what flnet wrote into kubernetes/, and the bundle it came from
    static final String WRITTEN = ".written";
    // in WRITTEN: the --bundle-dir of init, empty for the bundle of the CLI
    private static final String BUNDLE = ".bundle";
    private static final Pattern VARIABLE = Pattern.compile("\\$\\$|\\$\\{([A-Za-z_][A-Za-z0-9_]*)(?:(:?-)([^}]*))?}");
    // after the variables, so a path may be one
    private static final Pattern INCLUDE = Pattern.compile("\\$\\{(file|envfile):([^}]*)}");

    @Inject
    FLNetCliConfig config;

    @Inject
    FileBO fileBO;

    @Inject
    DeploymentBundleBO bundleBO;

    // .env, with the paths of this machine absolute and the values only the CLI knows
    private Map<String, String> variables(BaseFLNetDeployableInstance instance) {
        Map<String, String> variables = new LinkedHashMap<>(fileBO.readEnv(instance.getEnvFile()));
        variables.put(CommonEnv.FLNET_DEPLOYMENT_DIR.key(), instance.getDirectory().toAbsolutePath().toString());
        instance.getHostPaths().forEach((key, path) -> variables.put(key, instance.getDirectory().resolve(path).toAbsolutePath().toString()));
        variables.putAll(instance.getPortEnv());
        variables.put("FLNET_SERVICE_TYPE", serviceType(instance));
        return variables;
    }

    // LoadBalancer unless every port listens on this machine only
    String serviceType(BaseFLNetDeployableInstance instance) {
        return config.kubernetes().serviceType().orElse(
                instance.getPublishedPorts().values().stream().allMatch(BaseFLNetDeployableInstance.LOCALHOST::equals)
                        ? "ClusterIP" : "LoadBalancer");
    }

    /**
     * ${VAR}, ${VAR:-default} and ${VAR-default} as in compose, $$ for a $; $VAR and $(VAR) stay for shells and Kubernetes.
     */
    String interpolate(String content, Map<String, String> variables, String file) {
        return VARIABLE.matcher(content).replaceAll(match -> Matcher.quoteReplacement(value(match, variables, file)));
    }

    private static String value(MatchResult match, Map<String, String> variables, String file) {
        String name = match.group(1);
        if (name == null) {
            return "$";
        }
        String set = variables.get(name);
        if (match.group(2) == null) {
            if (set == null) {
                throw new CliException(file + " uses ${" + name + "}, which the .env does not set.", CliException.ENVIRONMENT);
            }
            return set;
        }
        boolean empty = set == null || (":-".equals(match.group(2)) && set.isEmpty());
        return empty ? match.group(3) : set;
    }

    /**
     * ${file:path} the file base64-encoded, ${envfile:path} its variables as {"KEY": "base64"}; paths from the deployment directory.
     */
    String include(String content, Path directory, String file) {
        return INCLUDE.matcher(content).replaceAll(match -> Matcher.quoteReplacement(included(match, directory, file)));
    }

    private String included(MatchResult match, Path directory, String file) {
        String path = match.group(2).strip();
        Path source = directory.resolve(path);
        if (path.isEmpty() || !fileBO.isFile(source)) {
            throw new CliException(file + " includes '" + path + "', which is not a file.", CliException.ENVIRONMENT);
        }
        if ("file".equals(match.group(1))) {
            return Base64.getEncoder().encodeToString(fileBO.readBytes(source));
        }
        List<String> entries = new ArrayList<>();
        fileBO.readEnv(source).forEach((key, set) -> entries.add("\"" + key + "\": \"" + base64(set) + "\""));
        return "{" + String.join(", ", entries) + "}";
    }

    String hash(String content) {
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
        before.remove(BUNDLE);
        Map<String, String> after = new TreeMap<>();
        List<String> written = new ArrayList<>();
        List<String> kept = new ArrayList<>();
        for (String template : bundleBO.kubernetesTemplates(instance.getKind(), bundleDir)) {
            String[] parts = template.split("/");
            String name = parts[parts.length - 1];
            Path destination = target.resolve(name);
            if (parts.length > 2 && !profiles.contains(parts[1])) {
                fileBO.delete(destination);
            } else if (!refresh && isEdited(destination, before.get(name))) {
                kept.add(DIRECTORY + "/" + name);
                after.put(name, before.getOrDefault(name, ""));
            } else {
                String content = include(interpolate(bundleBO.read(instance.getKind(), bundleDir, template), variables, template),
                        instance.getDirectory(), template);
                after.put(name, hash(content));
                if (!fileBO.exists(destination) || !content.equals(fileBO.read(destination))) {
                    fileBO.write(destination, content, FileBO.OWNER_ONLY);
                    written.add(DIRECTORY + "/" + name);
                }
            }
        }
        // of an earlier bundle or the other profile, unless edited
        before.keySet().stream().filter(name -> !after.containsKey(name)).forEach(name -> {
            if (!refresh && isEdited(target.resolve(name), before.get(name))) {
                after.put(name, before.get(name));
            } else {
                fileBO.delete(target.resolve(name));
            }
        });
        if (bundleDir != null) {
            after.put(BUNDLE, bundleDir.toAbsolutePath().toString());
        }
        fileBO.writeEnv(target.resolve(WRITTEN), after);
        return new InstallResult(written, kept);
    }

    // write() from the bundle of the last init or upgrade, for 'up'
    public InstallResult update(BaseFLNetDeployableInstance instance) {
        String bundle = fileBO.readEnv(instance.getDirectory().resolve(DIRECTORY).resolve(WRITTEN)).get(BUNDLE);
        return write(instance, bundle == null ? null : Path.of(bundle), false);
    }

    // there and not what flnet wrote last
    private boolean isEdited(Path file, String recorded) {
        return fileBO.exists(file) && !hash(fileBO.read(file)).equals(recorded);
    }
}
