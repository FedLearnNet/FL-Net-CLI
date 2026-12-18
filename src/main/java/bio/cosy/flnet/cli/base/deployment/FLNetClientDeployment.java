package bio.cosy.flnet.cli.base.deployment;

import bio.cosy.flnet.cli.base.env.ClientEnv;
import bio.cosy.flnet.cli.base.env.EnvVariable;
import bio.cosy.flnet.cli.base.env.SecretEnv;
import bio.cosy.flnet.cli.helper.WebAddress;
import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Min;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.validator.constraints.Range;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Getter
@Setter
public class FLNetClientDeployment extends BaseFLNetDeployableInstance {

    public static final String LEARNING_SECRETS = "local-learning-secrets.env";
    public static final String NO_AUTH_CREDENTIAL = "dummy";
    private static final String NO_CERTIFICATE = "dummyfile";
    private static final String NO_FEDERATION_HOST = "federated-learning.invalid";

    // network
    private String networkKey;
    @Valid
    @Getter(AccessLevel.NONE)
    private final PlatformKeycloakConfig platformKeycloak = new PlatformKeycloakConfig();
    @Range(min = 1, max = 65535, message = "The platform relay port must be between 1 and 65535.")
    private int platformRelayPort;
    private boolean federation = true;

    // platform login, the outbound credential of local-learning-api
    private String platformUsername;
    private String platformPassword;

    // data access permissions
    private boolean allowAutoStatistics;
    private boolean allowAutoLearning;
    private boolean allowAutoMetrics;
    private boolean defaultPermission;
    private String permissionUser = "";
    private AutoAccess autoStatistics = AutoAccess.NONE;
    private AutoAccess autoMetrics = AutoAccess.NONE;
    private AutoAccess autoLearning = AutoAccess.NONE;
    private boolean allowQueries = true;
    @Min(value = 0, message = "The query retry time cannot be negative.")
    private int queryRetryTime;
    @Min(value = 0, message = "The query sample threshold cannot be negative.")
    private int querySampleThreshold;

    // web access
    @Range(min = 1, max = 65535, message = "Ports must be between 1 and 65535.")
    private int port;
    private WebAddress domain;
    @Setter(AccessLevel.NONE)
    private SslSource sslSource = SslSource.NONE;

    @Override
    public DeploymentKind getKind() {
        return DeploymentKind.CLIENT;
    }

    @Override
    public List<Integer> getPorts() {
        return List.of(port);
    }

    @Override
    public Map<Integer, String> getPublishedPorts() {
        return Map.of(port, getBindIp());
    }

    @Override
    public Map<String, String> getAllInterfacesEnv() {
        return Map.of(ClientEnv.EXPOSED_IP_ADDRESS.key(), ALL_INTERFACES);
    }

    @Override
    public String getAddress() {
        return getDeployedOnAddress();
    }


    public WebAddress getPlatformAddress() {
        return platformKeycloak.getPlatformAddress();
    }

    public void setPlatformAddress(WebAddress platformAddress) {
        platformKeycloak.setPlatformAddress(platformAddress);
    }

    public void setKeycloakRealmPath(String keycloakRealmPath) {
        platformKeycloak.setKeycloakRealmPath(keycloakRealmPath);
    }

    public String getPlatformKeycloakUrl() {
        return federation ? platformKeycloak.getKeycloakUrl() : "";
    }

    public String getServerName() {
        return domain != null ? domain.host() : getBindHost();
    }

    public String getDeployedOnAddress() {
        return domain != null ? domain.toString() : "http://" + getBindHost() + (port == 80 ? "" : ":" + port);
    }

    public boolean isCustomNetwork() {
        return networkKey == null || "custom".equals(networkKey);
    }

    public boolean hasPlatformLogin() {
        return platformUsername != null && !platformUsername.isBlank() && !NO_AUTH_CREDENTIAL.equals(platformUsername);
    }

    public Path getSelfSignedDirectory() {
        return resolve("self_signed_certs");
    }

    public Path getSelfSignedCertificate() {
        return getSelfSignedDirectory().resolve("fullchain.pem");
    }

    public Path getSelfSignedPrivateKey() {
        return getSelfSignedDirectory().resolve("privkey.pem");
    }

    public Path getNginxConf() {
        return resolve("nginx.conf");
    }

    @Override
    protected String missingCertificateHint() {
        return "Generate self-signed certificates with 'flnet client certs' or fix the path in .env.";
    }

    public void useSsl(SslSource source, Path certificate, Path privateKey) {
        sslSource = source;
        setSslEnabled(source != SslSource.NONE);
        setSslCertificate(source == SslSource.SELF_SIGNED ? getSelfSignedCertificate() : certificate);
        setSslPrivateKey(source == SslSource.SELF_SIGNED ? getSelfSignedPrivateKey() : privateKey);
    }

    public void disableDefaultPermission(int retryTime, int sampleThreshold) {
        defaultPermission = false;
        permissionUser = "";
        autoStatistics = AutoAccess.NONE;
        autoMetrics = AutoAccess.NONE;
        autoLearning = AutoAccess.NONE;
        allowQueries = true;
        queryRetryTime = retryTime;
        querySampleThreshold = sampleThreshold;
    }

    public void setPermissionUser(String permissionUser) {
        this.permissionUser = permissionUser == null ? "" : permissionUser;
    }


    @AssertTrue(message = "SSL termination in the client requires a domain.")
    boolean isDomainSetForSsl() {
        return sslSource == SslSource.NONE || domain != null;
    }

    @AssertTrue(message = "A platform username and password are required.")
    boolean isPlatformLoginComplete() {
        return hasPlatformLogin() && platformPassword != null && !platformPassword.isBlank();
    }

    @AssertTrue(message = "Automatic access in the default permission requires allowing automatic permissions for that resource.")
    boolean isAutoAccessAllowed() {
        return (allowAutoStatistics || autoStatistics == AutoAccess.NONE)
                && (allowAutoMetrics || autoMetrics == AutoAccess.NONE)
                && (allowAutoLearning || autoLearning == AutoAccess.NONE);
    }


    @Override
    public List<GeneratedSecret> getGeneratedSecrets() {
        return List.of(GeneratedSecret.ORCH_DB_PASSWORD, GeneratedSecret.KEYCLOAK_DB_PASSWORD, GeneratedSecret.KEYCLOAK_ADMIN_PASSWORD,
                GeneratedSecret.LEARNING_DB_PASSWORD, GeneratedSecret.LEARNING_CLIENT_SECRET);
    }

    @Override
    public Map<String, Map<String, String>> toSecretFiles() {
        String username = hasPlatformLogin() ? platformUsername : NO_AUTH_CREDENTIAL;
        String password = platformPassword != null ? platformPassword : NO_AUTH_CREDENTIAL;
        String orchDb = secret(GeneratedSecret.ORCH_DB_PASSWORD);
        String learningDb = secret(GeneratedSecret.LEARNING_DB_PASSWORD);
        String learningClient = secret(GeneratedSecret.LEARNING_CLIENT_SECRET);
        String keycloakDb = secret(GeneratedSecret.KEYCLOAK_DB_PASSWORD);
        Map<String, Map<String, String>> files = new LinkedHashMap<>();
        files.put(ORCH_SECRETS, ordered(
                SecretEnv.POSTGRES_PASSWORD, orchDb,
                SecretEnv.QUARKUS_DATASOURCE_PASSWORD, orchDb));
        files.put(LEARNING_SECRETS, ordered(
                SecretEnv.POSTGRES_PASSWORD, learningDb,
                SecretEnv.QUARKUS_DATASOURCE_PASSWORD, learningDb,
                SecretEnv.QUARKUS_OIDC_CREDENTIALS_SECRET, learningClient,
                SecretEnv.QUARKUS_KEYCLOAK_ADMIN_CLIENT_CLIENT_SECRET, learningClient,
                SecretEnv.FLNET_GLOBAL_AUTH_USERNAME, username,
                SecretEnv.FLNET_GLOBAL_AUTH_PASSWORD, password,
                SecretEnv.QUARKUS_OIDC_CLIENT_GLOBAL_WEBSOCKET_GRANT_OPTIONS_PASSWORD_USERNAME, username,
                SecretEnv.QUARKUS_OIDC_CLIENT_GLOBAL_WEBSOCKET_GRANT_OPTIONS_PASSWORD_PASSWORD, password));
        files.put(KEYCLOAK_SECRETS, ordered(
                SecretEnv.KC_BOOTSTRAP_ADMIN_USERNAME, getKeycloakAdminUsername(),
                SecretEnv.POSTGRES_PASSWORD, keycloakDb,
                SecretEnv.KC_DB_PASSWORD, keycloakDb,
                SecretEnv.KC_BOOTSTRAP_ADMIN_PASSWORD, secret(GeneratedSecret.KEYCLOAK_ADMIN_PASSWORD),
                SecretEnv.LOCAL_LEARNING_SECRET, learningClient));
        return addSmtpToKeycloakSecrets(files);
    }

    @Override
    public void fromSecretFiles(Map<String, Map<String, String>> files) {
        super.fromSecretFiles(files);
        // older clients have it only as POSTGRES_PASSWORD
        if (secret(GeneratedSecret.KEYCLOAK_DB_PASSWORD) == null) {
            setSecret(GeneratedSecret.KEYCLOAK_DB_PASSWORD, secretOrNull(files, KEYCLOAK_SECRETS, SecretEnv.POSTGRES_PASSWORD));
        }
        String username = secretOrNull(files, LEARNING_SECRETS, SecretEnv.FLNET_GLOBAL_AUTH_USERNAME);
        platformUsername = NO_AUTH_CREDENTIAL.equals(username) ? null : username;
        String password = secretOrNull(files, LEARNING_SECRETS, SecretEnv.FLNET_GLOBAL_AUTH_PASSWORD);
        platformPassword = NO_AUTH_CREDENTIAL.equals(password) ? null : password;
    }


    @Override
    public List<EnvVariable> getEnvVariables() {
        return envVariables(ClientEnv.values());
    }

    @Override
    public Map<String, Object> toEnv() {
        Map<String, Object> env = new LinkedHashMap<>();
        putCommonEnv(env);
        put(env, ClientEnv.EXPOSED_IP_ADDRESS, getBindIp());
        put(env, ClientEnv.EXPOSED_PORT, port);
        put(env, ClientEnv.DEPLOYED_ON_ADDRESS, getDeployedOnAddress());
        put(env, ClientEnv.DEPLOYED_ON_DOMAIN, getServerName());
        put(env, ClientEnv.HAS_CUSTOM_DOMAIN, domain != null);
        put(env, ClientEnv.GLOBAL_DOMAIN, getPlatformAddress().hostWithPort());
        put(env, ClientEnv.GLOBAL_HTTP_PROTOCOL, getPlatformAddress().protocol());
        put(env, ClientEnv.GLOBAL_WS_PROTOCOL, getPlatformAddress().isHttps() ? "wss" : "ws");
        put(env, ClientEnv.GLOBAL_TCP_PORT, platformRelayPort);
        put(env, ClientEnv.FEDERATED_LEARNING_ENABLED, federation);
        put(env, ClientEnv.GLOBAL_FEDERATION_HOST, federation ? getPlatformAddress().host() : NO_FEDERATION_HOST);
        putSslEnv(env, NO_CERTIFICATE);
        put(env, ClientEnv.DISABLE_AUTOMATIC_COHORT_PERMISSION_METRICS, !allowAutoMetrics);
        put(env, ClientEnv.DISABLE_AUTOMATIC_COHORT_PERMISSION_STATISTICS, !allowAutoStatistics);
        put(env, ClientEnv.DISABLE_AUTOMATIC_COHORT_PERMISSION_LEARNING, !allowAutoLearning);
        put(env, ClientEnv.COHORT_PERMISSION_ENABLED, defaultPermission);
        put(env, ClientEnv.COHORT_PERMISSION_QUERY_RETRY_TIME, queryRetryTime);
        put(env, ClientEnv.COHORT_PERMISSION_IS_ALLOWED_TO_QUERY, allowQueries);
        put(env, ClientEnv.COHORT_PERMISSION_QUERY_SAMPLE_THRESHOLD, querySampleThreshold);
        put(env, ClientEnv.COHORT_PERMISSION_GLOBAL_USER_ID, permissionUser);
        put(env, ClientEnv.COHORT_PERMISSION_AUTO_TRAINING_ACCESS, autoLearning);
        put(env, ClientEnv.COHORT_PERMISSION_AUTO_STATISTICS_ACCESS, autoStatistics);
        put(env, ClientEnv.COHORT_PERMISSION_AUTO_METRICS_ACCESS, autoMetrics);
        put(env, ClientEnv.GLOBAL_KEYCLOAK_URL, getPlatformKeycloakUrl());
        return env;
    }

    @Override
    public void fromEnv(Map<String, String> env) {
        readCommonEnv(env);
        setBindIp(ClientEnv.EXPOSED_IP_ADDRESS.in(env, LOCALHOST));
        port = intOr(ClientEnv.EXPOSED_PORT.in(env), port);
        domain = bool(ClientEnv.HAS_CUSTOM_DOMAIN.in(env), false) ? addressOrNull(ClientEnv.DEPLOYED_ON_ADDRESS.in(env)) : null;
        if (ClientEnv.GLOBAL_DOMAIN.in(env) != null) {
            setPlatformAddress(addressOrNull(ClientEnv.GLOBAL_HTTP_PROTOCOL.in(env, "https") + "://" + ClientEnv.GLOBAL_DOMAIN.in(env)));
        }
        platformRelayPort = intOr(ClientEnv.GLOBAL_TCP_PORT.in(env), platformRelayPort);
        federation = bool(ClientEnv.FEDERATED_LEARNING_ENABLED.in(env), federation);
        if (!isSslEnabled()) {
            sslSource = SslSource.NONE;
        } else if (getSelfSignedCertificate().equals(getSslCertificate())) {
            sslSource = SslSource.SELF_SIGNED;
        } else {
            sslSource = SslSource.PROVIDED;
        }
        allowAutoMetrics = !bool(ClientEnv.DISABLE_AUTOMATIC_COHORT_PERMISSION_METRICS.in(env), true);
        allowAutoStatistics = !bool(ClientEnv.DISABLE_AUTOMATIC_COHORT_PERMISSION_STATISTICS.in(env), true);
        allowAutoLearning = !bool(ClientEnv.DISABLE_AUTOMATIC_COHORT_PERMISSION_LEARNING.in(env), true);
        defaultPermission = bool(ClientEnv.COHORT_PERMISSION_ENABLED.in(env), false);
        queryRetryTime = intOr(ClientEnv.COHORT_PERMISSION_QUERY_RETRY_TIME.in(env), queryRetryTime);
        allowQueries = bool(ClientEnv.COHORT_PERMISSION_IS_ALLOWED_TO_QUERY.in(env), true);
        querySampleThreshold = intOr(ClientEnv.COHORT_PERMISSION_QUERY_SAMPLE_THRESHOLD.in(env), querySampleThreshold);
        setPermissionUser(ClientEnv.COHORT_PERMISSION_GLOBAL_USER_ID.in(env, ""));
        autoLearning = AutoAccess.parse(ClientEnv.COHORT_PERMISSION_AUTO_TRAINING_ACCESS.in(env), AutoAccess.NONE);
        autoStatistics = AutoAccess.parse(ClientEnv.COHORT_PERMISSION_AUTO_STATISTICS_ACCESS.in(env), AutoAccess.NONE);
        autoMetrics = AutoAccess.parse(ClientEnv.COHORT_PERMISSION_AUTO_METRICS_ACCESS.in(env), AutoAccess.NONE);
    }
}
