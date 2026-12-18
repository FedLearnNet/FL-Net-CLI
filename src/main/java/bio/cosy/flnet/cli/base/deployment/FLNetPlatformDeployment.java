package bio.cosy.flnet.cli.base.deployment;

import bio.cosy.flnet.cli.base.env.EnvVariable;
import bio.cosy.flnet.cli.base.env.PlatformEnv;
import bio.cosy.flnet.cli.base.env.SecretEnv;
import bio.cosy.flnet.cli.helper.WebAddress;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.validator.constraints.Range;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

@Getter
@Setter
public class FLNetPlatformDeployment extends BaseFLNetDeployableInstance {

    public static final String DATAMODELER_SECRETS = "datamodeler-secrets.env";
    public static final String GLOBAL_LEARNING_SECRETS = "global-learning-secrets.env";
    public static final String REGISTRY_SECRETS = "registry-secrets.env";
    public static final String REGISTRY_PUSH_USER = "pipeline";
    // the empty sapbert folder of the bundle, mounted when SapBERT is disabled
    public static final String BUNDLE_SAPBERT_DIR = "./sapbert";
    public static final int RECOMMENDED_MIN_CLIENTS = 3;
    // the file names the datamodeler expects in /data/sapbert
    public static final List<String> SAPBERT_FILES = List.of("sapbert.onnx", "tokenizer.json");

    @NotNull(message = "The domain is required.")
    private WebAddress domain;
    @Range(min = 1, max = 65535, message = "Ports must be between 1 and 65535.")
    private int nginxPort;
    @Range(min = 1, max = 65535, message = "Ports must be between 1 and 65535.")
    private int relayPort;
    @Range(min = 1, max = 65535, message = "Ports must be between 1 and 65535.")
    private int flowerPort;
    @Min(value = 1, message = "At least one client is required to start a learning.")
    private int minClients;
    private boolean platformAggregatorEnabled;
    private boolean sapbertEnabled;
    private Path sapbertDir;

    @Override
    public DeploymentKind getKind() {
        return DeploymentKind.PLATFORM;
    }

    @Override
    public List<Integer> getPorts() {
        return List.of(nginxPort, relayPort, flowerPort);
    }

    @Override
    public Map<Integer, String> getPublishedPorts() {
        Map<Integer, String> ports = new LinkedHashMap<>();
        ports.put(nginxPort, getBindIp());
        ports.put(relayPort, ALL_INTERFACES);
        // the relay's Flower proxy, which clients' controllers pass their Flower SuperNodes' requests to
        ports.put(flowerPort, ALL_INTERFACES);
        return ports;
    }

    @Override
    public Map<String, String> getAllInterfacesEnv() {
        return Map.of(PlatformEnv.NGINX_PORT.key(), ALL_INTERFACES + ":" + nginxPort);
    }

    @Override
    public Map<String, String> getPortEnv() {
        return Map.of("NGINX_PUBLISHED_PORT", String.valueOf(nginxPort), "RELAY_PUBLISHED_PORT", String.valueOf(relayPort),
                "RELAY_FLOWER_PUBLISHED_PORT", String.valueOf(flowerPort));
    }

    @Override
    public Map<String, Path> getHostPaths() {
        Map<String, Path> paths = super.getHostPaths();
        if (sapbertEnabled && sapbertDir != null) {
            paths.put(PlatformEnv.SAPBERT_DIR.key(), sapbertDir);
        }
        return paths;
    }

    @Override
    public String getAddress() {
        return domain == null ? "?" : domain.toString();
    }

    public boolean isLocalOnly() {
        return domain != null && "localhost".equals(domain.host());
    }

    public boolean isBehindReverseProxy() {
        return isBoundToLocalhost();
    }

    public boolean isBelowRecommendedMinClients() {
        return minClients < RECOMMENDED_MIN_CLIENTS;
    }

    @Override
    public List<String> listStartProblems(Predicate<Path> exists) {
        List<String> problems = super.listStartProblems(exists);
        if (sapbertEnabled && sapbertDir != null) {
            List<Path> missing = missing(exists, SAPBERT_FILES.stream().map(sapbertDir::resolve).toArray(Path[]::new));
            if (!missing.isEmpty()) {
                problems.add("SapBERT is enabled but " + joined(missing) + " does not exist. Provide the files, or run "
                        + "'flnet platform init --no-sapbert'.");
            }
        }
        return problems;
    }

    public void setSapbertDir(Path sapbertDir) {
        this.sapbertDir = sapbertDir == null ? null : sapbertDir.toAbsolutePath().normalize();
    }


    @AssertTrue(message = "A certificate and private key are required: the relay uses TLS with a CA-signed certificate.")
    boolean isCertificateSet() {
        return getSslCertificate() != null && getSslPrivateKey() != null;
    }

    @AssertTrue(message = "nginx is exposed beyond localhost, so it must terminate SSL itself.")
    boolean isSslWhenExposed() {
        return isSslEnabled() || isBehindReverseProxy();
    }

    @AssertTrue(message = "SapBERT is enabled, so a folder with sapbert.onnx and tokenizer.json is required.")
    boolean isSapbertDirSet() {
        return !sapbertEnabled || sapbertDir != null;
    }


    @Override
    public List<GeneratedSecret> getGeneratedSecrets() {
        return List.of(GeneratedSecret.ORCH_DB_PASSWORD, GeneratedSecret.KEYCLOAK_DB_PASSWORD, GeneratedSecret.KEYCLOAK_ADMIN_PASSWORD,
                GeneratedSecret.NEO4J_PASSWORD, GeneratedSecret.DATAMODELER_CLIENT_SECRET, GeneratedSecret.GLOBAL_LEARNING_CLIENT_SECRET,
                GeneratedSecret.GLOBAL_LEARNING_DB_PASSWORD, GeneratedSecret.REGISTRY_PUSH_PASSWORD);
    }

    @Override
    public Map<String, Map<String, String>> toSecretFiles() {
        String neo4jPassword = secret(GeneratedSecret.NEO4J_PASSWORD);
        String datamodelerClientSecret = secret(GeneratedSecret.DATAMODELER_CLIENT_SECRET);
        String globalLearningClientSecret = secret(GeneratedSecret.GLOBAL_LEARNING_CLIENT_SECRET);
        String globalLearningDbPassword = secret(GeneratedSecret.GLOBAL_LEARNING_DB_PASSWORD);
        String registryPushPassword = secret(GeneratedSecret.REGISTRY_PUSH_PASSWORD);
        String orchDb = secret(GeneratedSecret.ORCH_DB_PASSWORD);
        String keycloakDb = secret(GeneratedSecret.KEYCLOAK_DB_PASSWORD);
        Map<String, Map<String, String>> files = new LinkedHashMap<>();
        files.put(DATAMODELER_SECRETS, ordered(
                SecretEnv.QUARKUS_NEO4J_AUTHENTICATION_PASSWORD, neo4jPassword,
                SecretEnv.NEO4J_AUTH, "neo4j/" + neo4jPassword,
                SecretEnv.QUARKUS_OIDC_CREDENTIALS_SECRET, datamodelerClientSecret,
                SecretEnv.QUARKUS_KEYCLOAK_ADMIN_CLIENT_CLIENT_SECRET, datamodelerClientSecret));
        files.put(GLOBAL_LEARNING_SECRETS, ordered(
                SecretEnv.QUARKUS_OIDC_CREDENTIALS_SECRET, globalLearningClientSecret,
                SecretEnv.QUARKUS_KEYCLOAK_ADMIN_CLIENT_CLIENT_SECRET, globalLearningClientSecret,
                SecretEnv.QUARKUS_DATASOURCE_PASSWORD, globalLearningDbPassword,
                SecretEnv.POSTGRES_PASSWORD, globalLearningDbPassword));
        files.put(ORCH_SECRETS, ordered(
                SecretEnv.QUARKUS_DATASOURCE_PASSWORD, orchDb,
                SecretEnv.POSTGRES_PASSWORD, orchDb,
                SecretEnv.PIPELINE_DOCKER_USERNAME, REGISTRY_PUSH_USER,
                SecretEnv.PIPELINE_DOCKER_PASSWORD, registryPushPassword));
        files.put(REGISTRY_SECRETS, ordered(
                SecretEnv.REGISTRY_PUSH_BASIC_AUTH, registryPushPassword == null ? null
                        : Base64.getEncoder().encodeToString((REGISTRY_PUSH_USER + ":" + registryPushPassword).getBytes(StandardCharsets.UTF_8))));
        files.put(KEYCLOAK_SECRETS, ordered(
                SecretEnv.KC_BOOTSTRAP_ADMIN_USERNAME, getKeycloakAdminUsername(),
                SecretEnv.KC_BOOTSTRAP_ADMIN_PASSWORD, secret(GeneratedSecret.KEYCLOAK_ADMIN_PASSWORD),
                SecretEnv.KC_DB_PASSWORD, keycloakDb,
                SecretEnv.POSTGRES_PASSWORD, keycloakDb,
                // cross references: Keycloak registers the API clients with their secrets
                SecretEnv.DATABASE_API_SECRET, globalLearningClientSecret,
                SecretEnv.DATAMODELER_API_SECRET, datamodelerClientSecret));
        return addSmtpToKeycloakSecrets(files);
    }


    @Override
    public List<EnvVariable> getEnvVariables() {
        return envVariables(PlatformEnv.values());
    }

    @Override
    public Map<String, Object> toEnv() {
        Map<String, Object> env = new LinkedHashMap<>();
        put(env, PlatformEnv.DEPLOYED_ON_DOMAIN, domain);
        put(env, PlatformEnv.HOSTNAME, domain.host());
        put(env, PlatformEnv.NGINX_PORT, getBindIp() + ":" + nginxPort);
        put(env, PlatformEnv.EXPOSED_RELAY_TCP_PORT, ALL_INTERFACES + ":" + relayPort);
        // derived from domain and relay port, so fromEnv does not read it back
        put(env, PlatformEnv.PLATFORM_RELAY_ADDRESS, domain.host() + ":" + relayPort);
        put(env, PlatformEnv.EXPOSED_RELAY_FLOWER_PORT, ALL_INTERFACES + ":" + flowerPort);
        // derived from domain and Flower port, so fromEnv does not read it back
        put(env, PlatformEnv.FLOWER_RELAY_ADDRESS, domain.host() + ":" + flowerPort);
        put(env, PlatformEnv.MIN_CLIENTS_NEEDED_FOR_LEARNING, minClients);
        putSslEnv(env, null);
        put(env, PlatformEnv.PLATFORM_AGGREGATOR_ENABLED, platformAggregatorEnabled);
        put(env, PlatformEnv.EMBEDDING_ENABLED, sapbertEnabled);
        put(env, PlatformEnv.SAPBERT_DIR, sapbertEnabled ? sapbertDir : BUNDLE_SAPBERT_DIR);
        putCommonEnv(env);
        return env;
    }

    @Override
    public void fromEnv(Map<String, String> env) {
        readCommonEnv(env);
        WebAddress address = addressOrNull(PlatformEnv.DEPLOYED_ON_DOMAIN.in(env));
        if (address != null) {
            domain = address;
        }
        setBindIp(hostOf(PlatformEnv.NGINX_PORT.in(env), getBindIp()));
        nginxPort = portOf(PlatformEnv.NGINX_PORT.in(env), nginxPort);
        relayPort = portOf(PlatformEnv.EXPOSED_RELAY_TCP_PORT.in(env), relayPort);
        flowerPort = portOf(PlatformEnv.EXPOSED_RELAY_FLOWER_PORT.in(env), flowerPort);
        minClients = intOr(PlatformEnv.MIN_CLIENTS_NEEDED_FOR_LEARNING.in(env), minClients);
        platformAggregatorEnabled = bool(PlatformEnv.PLATFORM_AGGREGATOR_ENABLED.in(env), platformAggregatorEnabled);
        sapbertEnabled = bool(PlatformEnv.EMBEDDING_ENABLED.in(env), sapbertEnabled);
        String dir = PlatformEnv.SAPBERT_DIR.in(env);
        if (dir != null && !dir.isBlank() && !BUNDLE_SAPBERT_DIR.equals(dir)) {
            setSapbertDir(pathOrNull(dir));
        }
    }
}
