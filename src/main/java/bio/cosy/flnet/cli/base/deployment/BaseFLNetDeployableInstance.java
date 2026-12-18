package bio.cosy.flnet.cli.base.deployment;

import bio.cosy.flnet.cli.base.BaseFLNet;
import bio.cosy.flnet.cli.base.env.CommonEnv;
import bio.cosy.flnet.cli.base.env.EnvVariable;
import bio.cosy.flnet.cli.base.env.SecretEnv;
import bio.cosy.flnet.cli.helper.CliException;
import bio.cosy.flnet.cli.helper.ListHelper;
import bio.cosy.flnet.cli.helper.NetworkHelper;
import bio.cosy.flnet.cli.helper.SecretHelper;
import bio.cosy.flnet.cli.helper.WebAddress;
import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.Setter;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;

@Getter
@Setter
public abstract class BaseFLNetDeployableInstance extends BaseFLNet {

    public static final String DEFAULT_NAME = "default-deployment";
    public static final String ORCH_SECRETS = "orch-secrets.env";
    public static final String KEYCLOAK_SECRETS = "keycloak-secrets.env";
    public static final String LOCALHOST = "127.0.0.1";
    public static final String ALL_INTERFACES = "0.0.0.0";

    public static final String NAME_VARIABLE = CommonEnv.FLNET_INSTANCE_NAME.key();

    private static final String NAME_REGEX = "[a-z0-9]([a-z0-9-]{0,30}[a-z0-9])?";

    @NotBlank(message = "The compose project name is required.")
    private String projectName;
    private String imageTag;
    // release of the last migration, null for a deployment from before migrations
    private String flnetVersion;
    @NotBlank(message = "The frontend image is required.")
    private String frontendImage;
    private String toolRegistry;
    private boolean sslEnabled;
    private Path sslCertificate;
    private Path sslPrivateKey;
    private String keycloakAdminUsername;
    // the IP the web port binds to; 'localhost' is kept as 127.0.0.1
    @NotNull(message = "The bind IP is required.")
    @Pattern(regexp = "localhost|" + NetworkHelper.IPV4, message = "The bind address must be 'localhost' or an IPv4 address (e.g. 127.0.0.1 or 0.0.0.0).")
    private String bindIp = LOCALHOST;
    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    private final Map<GeneratedSecret, String> secrets = new EnumMap<>(GeneratedSecret.class);

    // .env and docker-compose.yml exist
    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    private boolean initialized;
    private DeploymentRuntime runtime = DeploymentRuntime.DOCKER;
    @Valid
    private final SmtpConfig smtp = new SmtpConfig();

    public abstract DeploymentKind getKind();

    public void setBindIp(String bindIp) {
        this.bindIp = "localhost".equals(bindIp) ? LOCALHOST : bindIp;
    }

    public boolean isBoundToLocalhost() {
        return LOCALHOST.equals(bindIp);
    }

    // localhost for 127.0.0.1, e.g. for addresses and nginx server_name
    public String getBindHost() {
        return isBoundToLocalhost() ? "localhost" : bindIp;
    }

    /**
     * Images of another version. A frontend image on the old tag follows; a custom one stays.
     */
    public void useImageTag(String tag) {
        if (frontendImage != null && imageTag != null && frontendImage.endsWith(":" + imageTag)) {
            frontendImage = frontendImage.substring(0, frontendImage.length() - imageTag.length()) + tag;
        }
        imageTag = tag;
    }

    @Override
    public String getTypeLabel() {
        return getKind().bundle();
    }

    public abstract List<Integer> getPorts();

    public abstract String getAddress();

    // host port -> bind IP
    public abstract Map<Integer, String> getPublishedPorts();

    // .env values that make the services listen on every interface of a DinD box, which publishes them itself
    public abstract Map<String, String> getAllInterfacesEnv();

    // published ports without their address, for the kubernetes/ files where the .env has address:port
    public Map<String, String> getPortEnv() {
        return Map.of();
    }

    // .env variable -> file or folder on the host that compose mounts
    public Map<String, Path> getHostPaths() {
        Map<String, Path> paths = new LinkedHashMap<>();
        if (sslCertificate != null) {
            paths.put(CommonEnv.SSL_CERT_PUBLIC_KEY.key(), sslCertificate);
        }
        if (sslPrivateKey != null) {
            paths.put(CommonEnv.SSL_CERT_PRIVATE_KEY.key(), sslPrivateKey);
        }
        return paths;
    }


    public Path getEnvFile() {
        return resolve(".env");
    }

    public Path getComposeFile() {
        return resolve("docker-compose.yml");
    }

    public Path getSecretsDirectory() {
        return resolve("env");
    }

    public boolean isInitialized() {
        return initialized;
    }

    // set by the BO, which sees the files
    public void setInitialized(boolean initialized) {
        this.initialized = initialized;
    }

    public void requireInitialized() {
        if (!isInitialized()) {
            throw new CliException("No initialized " + getKind().displayName() + " found in " + getDirectory()
                    + ". Run '" + getKind().command("init") + "' first.", CliException.ENVIRONMENT);
        }
    }

    /**
     * Files the services need that do not exist, as messages; empty if it can start.
     */
    public List<String> listStartProblems(Predicate<Path> exists) {
        List<String> problems = new ArrayList<>();
        List<Path> missing = sslEnabled ? missing(exists, sslCertificate, sslPrivateKey) : List.of();
        if (!missing.isEmpty()) {
            problems.add("SSL is enabled but " + joined(missing) + " does not exist. " + missingCertificateHint());
        }
        return problems;
    }

    protected String missingCertificateHint() {
        return "Fix the path in .env or provide the certificate.";
    }

    protected static List<Path> missing(Predicate<Path> exists, Path... files) {
        return Arrays.stream(files).filter(file -> file != null && !exists.test(file)).toList();
    }

    protected static String joined(List<Path> files) {
        return files.stream().map(Path::toString).collect(Collectors.joining(", "));
    }


    public abstract Map<String, Object> toEnv();

    public abstract void fromEnv(Map<String, String> env);

    public abstract Map<String, Map<String, String>> toSecretFiles();

    // the generated secrets of this kind
    public abstract List<GeneratedSecret> getGeneratedSecrets();

    public String secret(GeneratedSecret secret) {
        return secrets.get(secret);
    }

    public void setSecret(GeneratedSecret secret, String value) {
        if (value == null || value.isBlank()) {
            secrets.remove(secret);
        } else {
            secrets.put(secret, value);
        }
    }

    public List<GeneratedSecret> getMissingSecrets() {
        return getGeneratedSecrets().stream().filter(secret -> !secrets.containsKey(secret)).toList();
    }

    public void fromSecretFiles(Map<String, Map<String, String>> files) {
        getGeneratedSecrets().forEach(secret -> setSecret(secret, secretOrNull(files, secret.file(), secret.key())));
        String admin = secretOrNull(files, KEYCLOAK_SECRETS, SecretEnv.KC_BOOTSTRAP_ADMIN_USERNAME);
        if (admin != null) {
            keycloakAdminUsername = admin;
        }
        smtp.fromEnv(files.getOrDefault(KEYCLOAK_SECRETS, Map.of()));
    }

    // the realm export reads the SMTP settings from the Keycloak env
    protected Map<String, Map<String, String>> addSmtpToKeycloakSecrets(Map<String, Map<String, String>> files) {
        files.get(KEYCLOAK_SECRETS).putAll(smtp.toEnv());
        return files;
    }

    // only the missing ones, the others stay
    public void generateSecrets(int length, int adminPasswordLength) {
        getMissingSecrets().forEach(secret -> setSecret(secret, SecretHelper.generate(secret.adminPassword() ? adminPasswordLength : length)));
    }

    @AssertTrue(message = "Secrets are missing; generate them before saving.")
    public boolean hasSecrets() {
        return getMissingSecrets().isEmpty();
    }

    public void clearSecrets() {
        secrets.clear();
    }

    public abstract List<EnvVariable> getEnvVariables();

    public Map<String, String> envComments() {
        Map<String, String> comments = new LinkedHashMap<>();
        getEnvVariables().forEach(variable -> comments.put(variable.key(), variable.description()));
        return comments;
    }

    public Set<String> getSecretFileNames() {
        return toSecretFiles().keySet();
    }

    protected void putCommonEnv(Map<String, Object> env) {
        put(env, CommonEnv.COMPOSE_PROJECT_NAME, projectName);
        put(env, CommonEnv.FLNET_INSTANCE_NAME, getName());
        // derived, never read back: a moved deployment gets its new path on the next init
        put(env, CommonEnv.FLNET_DEPLOYMENT_KIND, getKind().bundle());
        put(env, CommonEnv.FLNET_DEPLOYMENT_DIR, getDirectory());
        put(env, CommonEnv.FLNET_RUNTIME, runtime.cliName());
        put(env, CommonEnv.FLNET_VERSION, flnetVersion);
        put(env, CommonEnv.IMAGE_TAG, imageTag == null ? "latest" : imageTag);
        put(env, CommonEnv.FRONTEND_IMAGE, frontendImage);
        put(env, CommonEnv.TOOL_REGISTRY, toolRegistry);
    }

    protected void putSslEnv(Map<String, Object> env, Object placeholder) {
        put(env, CommonEnv.COMPOSE_PROFILES, sslEnabled ? "ssl" : "no-ssl");
        put(env, CommonEnv.SSL_CERT_PUBLIC_KEY, sslCertificate == null ? placeholder : sslCertificate);
        put(env, CommonEnv.SSL_CERT_PRIVATE_KEY, sslPrivateKey == null ? placeholder : sslPrivateKey);
    }

    protected void readCommonEnv(Map<String, String> env) {
        projectName = CommonEnv.COMPOSE_PROJECT_NAME.in(env, projectName);
        if (CommonEnv.FLNET_INSTANCE_NAME.in(env) != null) {
            setName(CommonEnv.FLNET_INSTANCE_NAME.in(env));
        }
        imageTag = CommonEnv.IMAGE_TAG.in(env, imageTag);
        String version = CommonEnv.FLNET_VERSION.in(env);
        flnetVersion = version == null || version.isBlank() ? null : version.strip();
        runtime = DeploymentRuntime.parse(CommonEnv.FLNET_RUNTIME.in(env));
        frontendImage = CommonEnv.FRONTEND_IMAGE.in(env, frontendImage);
        String registry = CommonEnv.TOOL_REGISTRY.in(env, toolRegistry);
        toolRegistry = registry == null || registry.isBlank() ? null : registry.strip();
        sslEnabled = "ssl".equals(CommonEnv.COMPOSE_PROFILES.in(env));
        sslCertificate = pathOrNull(CommonEnv.SSL_CERT_PUBLIC_KEY.in(env));
        sslPrivateKey = pathOrNull(CommonEnv.SSL_CERT_PRIVATE_KEY.in(env));
    }


    @Override
    @Pattern(regexp = NAME_REGEX, message = "The instance name must have 1-32 lowercase letters, digits and dashes, "
            + "starting and ending with a letter or digit (e.g. 'site-a').")
    public String getName() {
        return super.getName();
    }

    @AssertTrue(message = "Each port can only be used once.")
    boolean isPortsDistinct() {
        return new HashSet<>(getPorts()).size() == getPorts().size();
    }

    @AssertTrue(message = "SSL is enabled but the certificate or private key is not set.")
    boolean isSslFilesSet() {
        return !sslEnabled || (sslCertificate != null && sslPrivateKey != null);
    }


    protected static void put(Map<String, Object> env, EnvVariable variable, Object value) {
        env.put(variable.key(), value);
    }

    protected static List<EnvVariable> envVariables(EnvVariable[] own) {
        return ListHelper.concat(List.of(CommonEnv.values()), List.of(own));
    }

    protected static Path pathOrNull(String value) {
        return value == null || value.isBlank() || "dummyfile".equals(value) ? null : Path.of(value);
    }

    // null for a missing or hand edited value; init asks again
    protected static WebAddress addressOrNull(String value) {
        try {
            return value == null ? null : WebAddress.parse(value);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    protected static boolean bool(String value, boolean fallback) {
        return value == null ? fallback : value.strip().equalsIgnoreCase("true");
    }

    protected static int intOr(String value, int fallback) {
        try {
            return value == null ? fallback : Integer.parseInt(value.strip());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    protected static int portOf(String hostAndPort, int fallback) {
        return hostAndPort == null ? fallback : intOr(hostAndPort.substring(hostAndPort.lastIndexOf(':') + 1), fallback);
    }

    protected static String hostOf(String hostAndPort, String fallback) {
        return hostAndPort == null || !hostAndPort.contains(":") ? fallback : hostAndPort.substring(0, hostAndPort.lastIndexOf(':'));
    }

    // key, value, key, value, ...
    protected static Map<String, String> ordered(Object... keyValues) {
        Map<String, String> map = new LinkedHashMap<>();
        for (int i = 0; i < keyValues.length; i += 2) {
            map.put(keyValues[i].toString(), (String) keyValues[i + 1]);
        }
        return map;
    }

    protected static String secretOrNull(Map<String, Map<String, String>> files, String file, SecretEnv key) {
        String value = files.getOrDefault(file, Map.of()).get(key.name());
        return value == null || value.isBlank() ? null : value;
    }

    public void setSslCertificate(Path sslCertificate) {
        this.sslCertificate = sslCertificate == null ? null : sslCertificate.toAbsolutePath().normalize();
    }

    public void setSslPrivateKey(Path sslPrivateKey) {
        this.sslPrivateKey = sslPrivateKey == null ? null : sslPrivateKey.toAbsolutePath().normalize();
    }
}
