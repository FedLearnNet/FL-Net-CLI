package bio.cosy.flnet.cli.base;

import bio.cosy.flnet.cli.base.deployment.*;
import bio.cosy.flnet.cli.base.env.CommonEnv;
import bio.cosy.flnet.cli.helper.CliException;
import bio.cosy.flnet.cli.helper.NetworkHelper;
import bio.cosy.flnet.cli.helper.WebAddress;
import bio.cosy.flnet.cli.system.FileBO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static bio.cosy.flnet.cli.base.TestValidator.VALIDATOR;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FLNetDeploymentModelTest {

    private static final FileBO FILE_BO = new FileBO();

    @Test
    void modelAndPromptIpv4ValidationAgree() {
        FLNetClientDeployment client = new FLNetClientDeployment();
        FLNetPlatformDeployment platform = new FLNetPlatformDeployment();
        for (String ip : List.of("0.0.0.0", "127.0.0.1", "192.168.1.100", "255.255.255.255")) {
            assertTrue(NetworkHelper.isIpv4(ip), ip);
            assertTrue(VALIDATOR.validateValue(FLNetPlatformDeployment.class, "bindIp", ip).isEmpty(), ip);
            client.setBindIp(ip);
            assertTrue(VALIDATOR.validateProperty(client, "bindIp").isEmpty(), ip);
        }
        for (String ip : List.of("1.2.3", "8250", "010.0.0.1", "256.1.1.1", "::1", "1.2.3.4.", "", "１.2.3.4")) {
            assertFalse(NetworkHelper.isIpv4(ip), ip);
            assertFalse(VALIDATOR.validateValue(FLNetPlatformDeployment.class, "bindIp", ip).isEmpty(), ip);
            client.setBindIp(ip);
            assertFalse(VALIDATOR.validateProperty(client, "bindIp").isEmpty(), ip);
        }
        client.setBindIp("localhost");
        platform.setBindIp("localhost");
        assertTrue(VALIDATOR.validateProperty(client, "bindIp").isEmpty());
        assertTrue(VALIDATOR.validateProperty(platform, "bindIp").isEmpty());
    }

    @Test
    void portConstraintsKeepTheirBoundsAndMessages() {
        FLNetClientDeployment client = new FLNetClientDeployment();
        for (int port : new int[]{1, 65535}) {
            client.setPort(port);
            client.setPlatformRelayPort(port);
            assertTrue(VALIDATOR.validateProperty(client, "port").isEmpty());
            assertTrue(VALIDATOR.validateProperty(client, "platformRelayPort").isEmpty());
        }
        for (int port : new int[]{0, 65536}) {
            client.setPort(port);
            client.setPlatformRelayPort(port);
            assertEquals("Ports must be between 1 and 65535.",
                    VALIDATOR.validateProperty(client, "port").iterator().next().getMessage());
            assertEquals("The platform relay port must be between 1 and 65535.",
                    VALIDATOR.validateProperty(client, "platformRelayPort").iterator().next().getMessage());
        }
    }

    @Test
    void clientRoundTripsThroughItsFiles() {
        FLNetClientDeployment client = client();
        client.setDomain(WebAddress.parse("https://flnet.hospital.org"));
        client.useSsl(SslSource.SELF_SIGNED, null, null);
        client.setDefaultPermission(true);
        client.setAllowAutoLearning(true);
        client.setAutoLearning(AutoAccess.CERTIFIED_APPS);
        client.setFederation(false);
        assertTrue(client.problems(VALIDATOR).isEmpty(), client.problems(VALIDATOR).toString());

        FLNetClientDeployment loaded = new FLNetClientDeployment();
        loaded.setDirectory(client.getDirectory());
        loaded.fromEnv(asStrings(client.toEnv()));
        loaded.fromSecretFiles(client.toSecretFiles());

        assertEquals("site-a", loaded.getName());
        assertEquals("fl-net-client-site-a", loaded.getProjectName());
        assertEquals(client.getDomain(), loaded.getDomain());
        assertEquals(SslSource.SELF_SIGNED, loaded.getSslSource());
        assertEquals(AutoAccess.CERTIFIED_APPS, loaded.getAutoLearning());
        assertFalse(loaded.isFederation());
        assertEquals("", asStrings(loaded.toEnv()).get("GLOBAL_KEYCLOAK_URL"));
        assertEquals("federated-learning.invalid", asStrings(loaded.toEnv()).get("GLOBAL_FEDERATION_HOST"));
        assertEquals("alice", loaded.getPlatformUsername());
        assertEquals(client.toEnv().toString(), loaded.toEnv().toString());
        assertEquals(client.toSecretFiles(), loaded.toSecretFiles());
        assertDescribesExactlyItsEnv(client);
    }

    @Test
    void clientValidationCollectsAllProblems() {
        FLNetClientDeployment client = client();
        client.setName("Site_A");
        client.setBindIp("example.org");
        client.useSsl(SslSource.PROVIDED, Path.of("c.pem"), Path.of("k.pem"));
        client.setPlatformUsername(null);
        client.setAutoMetrics(AutoAccess.ALL);
        List<String> errors = client.problems(VALIDATOR);
        assertEquals(5, errors.size(), errors.toString());
    }

    @Test
    void legacyKeycloakPasswordFallbackIsClientOnly() {
        FLNetClientDeployment client = client();
        Map<String, Map<String, String>> files = client.toSecretFiles();
        Map<String, String> keycloak = files.get(BaseFLNetDeployableInstance.KEYCLOAK_SECRETS);
        String password = keycloak.remove("KC_DB_PASSWORD");
        keycloak.put("KC_BOOTSTRAP_ADMIN_USERNAME", " ");
        client.fromSecretFiles(files);
        assertEquals(password, client.secret(GeneratedSecret.KEYCLOAK_DB_PASSWORD));
        assertEquals("keycloak-admin", client.getKeycloakAdminUsername());
        assertTrue(client.hasSecrets());

        FLNetPlatformDeployment platform = new FLNetPlatformDeployment();
        platform.setKeycloakAdminUsername("platform-admin");
        platform.fromSecretFiles(files);
        assertNull(platform.secret(GeneratedSecret.KEYCLOAK_DB_PASSWORD));
        assertEquals("platform-admin", platform.getKeycloakAdminUsername());
        assertFalse(platform.hasSecrets());

        keycloak.put("KC_DB_PASSWORD", "current-password");
        client.fromSecretFiles(files);
        assertEquals("current-password", client.secret(GeneratedSecret.KEYCLOAK_DB_PASSWORD));
        client.clearSecrets();
        assertFalse(client.hasSecrets());
        assertNull(client.secret(GeneratedSecret.ORCH_DB_PASSWORD));
        assertNull(client.secret(GeneratedSecret.KEYCLOAK_DB_PASSWORD));
        assertNull(client.secret(GeneratedSecret.KEYCLOAK_ADMIN_PASSWORD));
    }

    @Test
    void platformRoundTripsAndChecksPorts() {
        FLNetPlatformDeployment platform = new FLNetPlatformDeployment();
        platform.setName("default");
        platform.setDirectory(Path.of("/tmp/flnet/platforms/default"));
        platform.setProjectName("fl-net-platform");
        platform.setImageTag("latest");
        platform.setFrontendImage("ghcr.io/fedlearnnet/frontends/global-fl-net:latest");
        platform.setKeycloakAdminUsername("admin");
        platform.setDomain(WebAddress.parse("https://fl.example.org"));
        platform.setBindIp("0.0.0.0");
        platform.setNginxPort(8250);
        platform.setRelayPort(9150);
        platform.setFlowerPort(9300);
        platform.setMinClients(3);
        platform.setSslEnabled(true);
        platform.setSslCertificate(Path.of("/etc/ssl/fullchain.pem"));
        platform.setSslPrivateKey(Path.of("/etc/ssl/privkey.pem"));
        platform.generateSecrets(64, 16);
        assertTrue(platform.problems(VALIDATOR).isEmpty(), platform.problems(VALIDATOR).toString());
        Map<String, String> keycloak = platform.toSecretFiles().get(FLNetPlatformDeployment.KEYCLOAK_SECRETS);
        assertEquals(platform.toSecretFiles().get(FLNetPlatformDeployment.GLOBAL_LEARNING_SECRETS).get("QUARKUS_OIDC_CREDENTIALS_SECRET"),
                keycloak.get("DATABASE_API_SECRET"));

        FLNetPlatformDeployment loaded = new FLNetPlatformDeployment();
        loaded.setDirectory(platform.getDirectory());
        loaded.fromEnv(asStrings(platform.toEnv()));
        loaded.fromSecretFiles(platform.toSecretFiles());
        assertEquals(platform.toEnv().toString(), loaded.toEnv().toString());
        assertEquals("platform", asStrings(platform.toEnv()).get(CommonEnv.FLNET_DEPLOYMENT_KIND.key()));
        assertEquals(platform.toSecretFiles(), loaded.toSecretFiles());
        assertDescribesExactlyItsEnv(platform);

        platform.setRelayPort(8250);
        platform.setSslEnabled(false);
        assertEquals("0.0.0.0:9300", asStrings(loaded.toEnv()).get("EXPOSED_RELAY_FLOWER_PORT"));
        assertEquals("fl.example.org:9300", asStrings(loaded.toEnv()).get("FLOWER_RELAY_ADDRESS"));
        List<String> errors = platform.problems(VALIDATOR);
        assertTrue(errors.stream().anyMatch(e -> e.contains("only be used once")), errors.toString());
        assertTrue(errors.stream().anyMatch(e -> e.contains("must terminate SSL")), errors.toString());
    }

    @Test
    void anotherVersionMovesADerivedFrontendAlong() {
        FLNetClientDeployment client = client();
        client.setImageTag("1.4.0");
        client.setFrontendImage("ghcr.io/fedlearnnet/frontends/local-fl-net:1.4.0");
        client.useImageTag("1.5.0");
        assertEquals("1.5.0", client.getImageTag());
        assertEquals("ghcr.io/fedlearnnet/frontends/local-fl-net:1.5.0", client.getFrontendImage());

        // a custom frontend keeps its own tag
        client.setFrontendImage("registry.hospital.org/frontend:custom");
        client.useImageTag("1.6.0");
        assertEquals("registry.hospital.org/frontend:custom", client.getFrontendImage());
    }

    @Test
    void envTellsTheUpdaterWhereAndWhatTheDeploymentIs() {
        FLNetClientDeployment client = client();
        Map<String, String> env = asStrings(client.toEnv());
        assertEquals("client", env.get(CommonEnv.FLNET_DEPLOYMENT_KIND.key()));
        assertEquals(client.getDirectory().toString(), env.get(CommonEnv.FLNET_DEPLOYMENT_DIR.key()));
    }

    @Test
    void deploymentKindExposesItsBundleFolderAndDisplayName() {
        assertEquals("client", DeploymentKind.CLIENT.bundle());
        assertEquals("clients", DeploymentKind.CLIENT.folder());
        assertEquals("FL-Net Client", DeploymentKind.CLIENT.displayName());
        assertEquals("platform", DeploymentKind.PLATFORM.bundle());
        assertEquals("platforms", DeploymentKind.PLATFORM.folder());
        assertEquals("FL-Net Platform", DeploymentKind.PLATFORM.displayName());

        FLNetClientDeployment client = new FLNetClientDeployment();
        assertEquals(DeploymentKind.CLIENT, client.getKind());
        assertEquals("client", client.getTypeLabel());

        FLNetPlatformDeployment platform = new FLNetPlatformDeployment();
        assertEquals(DeploymentKind.PLATFORM, platform.getKind());
        assertEquals("platform", platform.getTypeLabel());
    }

    @Test
    void theNameFollowsTheNamePattern() {
        for (String invalid : new String[]{null, "", "Site_A", "-site-a", "a".repeat(33)}) {
            assertFalse(VALIDATOR.validateValue(FLNetClientDeployment.class, "name", invalid).isEmpty(), String.valueOf(invalid));
        }
        assertTrue(VALIDATOR.validateValue(FLNetClientDeployment.class, "name", "site-a").isEmpty());
        assertTrue(VALIDATOR.validateValue(FLNetClientDeployment.class, "name", "a").isEmpty());
    }

    @Test
    void onlyAnInitializedDeploymentPasses() {
        FLNetClientDeployment client = new FLNetClientDeployment();
        assertFalse(client.isInitialized());
        CliException error = assertThrows(CliException.class, client::requireInitialized);
        assertTrue(error.getMessage().contains("flnet client init"), error.getMessage());

        client.setInitialized(true);
        client.requireInitialized();
    }

    @Test
    void requireInitializedNamesTheKindAndDirectory(@TempDir Path dir) {
        FLNetPlatformDeployment platform = new FLNetPlatformDeployment();
        platform.setDirectory(dir);
        CliException error = assertThrows(CliException.class, platform::requireInitialized);
        assertEquals(CliException.ENVIRONMENT, error.exitCode());
        assertTrue(error.getMessage().contains("FL-Net Platform"), error.getMessage());
        assertTrue(error.getMessage().contains(dir.toString()), error.getMessage());
        assertTrue(error.getMessage().contains("flnet platform init"), error.getMessage());
    }

    @Test
    void startProblemsListOnlyAbsentSslFiles(@TempDir Path dir) throws IOException {
        FLNetClientDeployment client = new FLNetClientDeployment();
        assertTrue(client.listStartProblems(Files::isRegularFile).isEmpty(), "SSL disabled: nothing is missing");

        Path certificate = dir.resolve("fullchain.pem");
        Path privateKey = dir.resolve("privkey.pem");
        client.setSslEnabled(true);
        client.setSslCertificate(certificate);
        client.setSslPrivateKey(privateKey);
        assertEquals(List.of("SSL is enabled but " + certificate + ", " + privateKey + " does not exist. Generate self-signed "
                + "certificates with 'flnet client certs' or fix the path in .env."), client.listStartProblems(Files::isRegularFile));

        Files.writeString(certificate, "cert");
        assertTrue(client.listStartProblems(Files::isRegularFile).getFirst().startsWith("SSL is enabled but " + privateKey + " does not"));

        Files.writeString(privateKey, "key");
        assertTrue(client.listStartProblems(Files::isRegularFile).isEmpty());
    }

    @Test
    void sslFilesMustBothBeSetWhenSslIsEnabled() {
        FLNetPlatformDeployment platform = platform();
        platform.setSslCertificate(Path.of("/etc/ssl/fullchain.pem"));
        platform.setSslPrivateKey(null);
        assertTrue(platform.problems(VALIDATOR).stream()
                .anyMatch(e -> e.contains("certificate or private key is not set")), platform.problems(VALIDATOR).toString());

        platform.setSslPrivateKey(Path.of("/etc/ssl/privkey.pem"));
        assertTrue(platform.problems(VALIDATOR).stream()
                .noneMatch(e -> e.contains("certificate or private key is not set")), platform.problems(VALIDATOR).toString());
    }

    @Test
    void certificateIsRequiredForThePlatformRelay() {
        FLNetPlatformDeployment platform = platform();
        platform.setSslCertificate(null);
        platform.setSslPrivateKey(null);
        assertTrue(platform.problems(VALIDATOR).stream()
                .anyMatch(e -> e.contains("CA-signed certificate")), platform.problems(VALIDATOR).toString());
    }

    @Test
    void sapbertIsOffByDefaultAndMountsTheEmptyBundleFolder() {
        FLNetPlatformDeployment platform = platform();
        Map<String, String> env = asStrings(platform.toEnv());
        assertEquals("false", env.get("EMBEDDING_ENABLED"));
        assertEquals(FLNetPlatformDeployment.BUNDLE_SAPBERT_DIR, env.get("SAPBERT_DIR"));

        FLNetPlatformDeployment loaded = platform();
        loaded.fromEnv(env);
        assertFalse(loaded.isSapbertEnabled());
        assertNull(loaded.getSapbertDir());
        assertTrue(sapbertProblems(loaded).isEmpty());
    }

    @Test
    void sapbertRoundTripsAndRequiresItsFiles(@TempDir Path dir) throws IOException {
        FLNetPlatformDeployment platform = platform();
        platform.setSapbertEnabled(true);
        assertTrue(platform.problems(VALIDATOR).stream()
                .anyMatch(e -> e.contains("SapBERT is enabled")), platform.problems(VALIDATOR).toString());

        platform.setSapbertDir(dir);
        assertTrue(platform.problems(VALIDATOR).isEmpty(), platform.problems(VALIDATOR).toString());
        assertEquals(List.of("SapBERT is enabled but " + dir.resolve("sapbert.onnx") + ", " + dir.resolve("tokenizer.json")
                + " does not exist. Provide the files, or run 'flnet platform init --no-sapbert'."), sapbertProblems(platform));
        Files.writeString(dir.resolve("sapbert.onnx"), "");
        Files.writeString(dir.resolve("tokenizer.json"), "");
        assertTrue(sapbertProblems(platform).isEmpty());

        FLNetPlatformDeployment loaded = platform();
        loaded.fromEnv(asStrings(platform.toEnv()));
        assertTrue(loaded.isSapbertEnabled());
        assertEquals(dir, loaded.getSapbertDir());
        assertEquals(platform.toEnv().toString(), loaded.toEnv().toString());
    }

    @Test
    void secretFileNamesMatchTheWrittenFiles() {
        FLNetClientDeployment client = client();
        assertEquals(client.toSecretFiles().keySet(), client.getSecretFileNames());
        assertEquals(Set.of(BaseFLNetDeployableInstance.ORCH_SECRETS, FLNetClientDeployment.LEARNING_SECRETS,
                BaseFLNetDeployableInstance.KEYCLOAK_SECRETS), client.getSecretFileNames());

        FLNetPlatformDeployment platform = platform();
        assertEquals(platform.toSecretFiles().keySet(), platform.getSecretFileNames());
        assertEquals(Set.of(FLNetPlatformDeployment.DATAMODELER_SECRETS, FLNetPlatformDeployment.GLOBAL_LEARNING_SECRETS,
                BaseFLNetDeployableInstance.ORCH_SECRETS, FLNetPlatformDeployment.REGISTRY_SECRETS,
                BaseFLNetDeployableInstance.KEYCLOAK_SECRETS), platform.getSecretFileNames());
    }

    @Test
    void loadReadsBackWhatWasWrittenToDisk(@TempDir Path dir) {
        FLNetClientDeployment client = client();
        client.setDirectory(dir);

        FILE_BO.writeEnv(client.getEnvFile(), client.toEnv(), client.envComments());
        client.toSecretFiles().forEach((file, variables) -> FILE_BO.writeEnv(client.getSecretsDirectory().resolve(file), variables));

        FLNetClientDeployment loaded = new FLNetClientDeployment();
        loaded.setDirectory(dir);
        // keycloakRealmPath is a bundle-level default applied by the BO's create() before load(),
        // not part of the persisted .env, so the caller must set it before loading, same as production.
        loaded.setKeycloakRealmPath("/auth/realms/FLNet-Platform");
        loaded.fromEnv(FILE_BO.readEnv(loaded.getEnvFile()));
        Map<String, Map<String, String>> secrets = new LinkedHashMap<>();
        loaded.getSecretFileNames().forEach(file -> secrets.put(file, FILE_BO.readEnv(loaded.getSecretsDirectory().resolve(file))));
        loaded.fromSecretFiles(secrets);

        assertEquals(client.getName(), loaded.getName());
        assertEquals(client.getPlatformUsername(), loaded.getPlatformUsername());
        assertEquals(client.toEnv().toString(), loaded.toEnv().toString());
        assertEquals(client.toSecretFiles(), loaded.toSecretFiles());
    }

    @Test
    void smtpIsOffByDefaultAndWritesNoVariables() {
        FLNetPlatformDeployment platform = platform();
        assertFalse(platform.getSmtp().isEnabled());
        assertTrue(platform.toSecretFiles().get(BaseFLNetDeployableInstance.KEYCLOAK_SECRETS).keySet().stream()
                .noneMatch(key -> key.startsWith("SMTP_")));
        assertTrue(platform.problems(VALIDATOR).isEmpty(), platform.problems(VALIDATOR).toString());
    }

    @Test
    void smtpRoundTripsThroughTheKeycloakSecrets() {
        for (BaseFLNetDeployableInstance instance : List.of(platform(), client())) {
            SmtpConfig smtp = instance.getSmtp();
            smtp.setHost("smtp.example.org");
            smtp.setTls(SmtpTls.SSL);
            smtp.setPort(465);
            smtp.setFrom("noreply@example.org");
            smtp.setUser("mailer");
            smtp.setPassword("mail-secret");
            assertTrue(instance.problems(VALIDATOR).isEmpty(), instance.problems(VALIDATOR).toString());

            Map<String, String> keycloak = instance.toSecretFiles().get(BaseFLNetDeployableInstance.KEYCLOAK_SECRETS);
            assertEquals("smtp.example.org", keycloak.get("SMTP_HOST"));
            assertEquals("465", keycloak.get("SMTP_PORT"));
            assertEquals("true", keycloak.get("SMTP_SSL"));
            assertEquals("false", keycloak.get("SMTP_STARTTLS"));
            assertEquals("true", keycloak.get("SMTP_AUTH"));

            FLNetPlatformDeployment loaded = new FLNetPlatformDeployment();
            loaded.fromSecretFiles(instance.toSecretFiles());
            assertEquals(smtp.toEnv(), loaded.getSmtp().toEnv());

            smtp.setUser(null);
            smtp.setPassword(null);
            smtp.setTls(SmtpTls.NONE);
            keycloak = instance.toSecretFiles().get(BaseFLNetDeployableInstance.KEYCLOAK_SECRETS);
            assertEquals("false", keycloak.get("SMTP_AUTH"));
            assertEquals("false", keycloak.get("SMTP_STARTTLS"));
            loaded.fromSecretFiles(instance.toSecretFiles());
            assertEquals(SmtpTls.NONE, loaded.getSmtp().getTls());
            assertFalse(loaded.getSmtp().isAuth());

            smtp.disable();
            loaded.fromSecretFiles(instance.toSecretFiles());
            assertFalse(loaded.getSmtp().isEnabled());
        }
    }

    @Test
    void smtpRequiresSenderAndPasswordAndRejectsDollarSigns() {
        FLNetPlatformDeployment platform = platform();
        platform.getSmtp().setHost("smtp.example.org");
        platform.getSmtp().setUser("mailer");
        List<String> errors = platform.problems(VALIDATOR);
        assertTrue(errors.stream().anyMatch(e -> e.contains("--smtp-from")), errors.toString());
        assertTrue(errors.stream().anyMatch(e -> e.contains("password is required")), errors.toString());

        platform.getSmtp().setFrom("noreply@example.org");
        platform.getSmtp().setPassword("pa$$word");
        errors = platform.problems(VALIDATOR);
        assertEquals(1, errors.size(), errors.toString());
        assertTrue(errors.getFirst().contains("'$'"), errors.toString());
    }

    @Test
    void runtimeIsKeptInTheEnv() {
        FLNetClientDeployment client = client();
        client.setRuntime(DeploymentRuntime.KUBERNETES);
        Map<String, String> env = new HashMap<>();
        client.toEnv().forEach((key, value) -> env.put(key, value == null ? null : value.toString()));

        assertEquals("kubernetes", env.get(CommonEnv.FLNET_RUNTIME.key()));
        FLNetClientDeployment loaded = new FLNetClientDeployment();
        loaded.fromEnv(env);
        assertEquals(DeploymentRuntime.KUBERNETES, loaded.getRuntime());
        // older deployments have none
        env.remove(CommonEnv.FLNET_RUNTIME.key());
        loaded.fromEnv(env);
        assertEquals(DeploymentRuntime.DOCKER, loaded.getRuntime());
    }

    @Test
    void migratedVersionIsKeptInTheEnv() {
        FLNetClientDeployment client = client();
        client.setFlnetVersion("1.3.0");
        Map<String, String> env = new HashMap<>();
        client.toEnv().forEach((key, value) -> env.put(key, value == null ? null : value.toString()));

        assertEquals("1.3.0", env.get(CommonEnv.FLNET_VERSION.key()));
        FLNetClientDeployment loaded = new FLNetClientDeployment();
        loaded.fromEnv(env);
        assertEquals("1.3.0", loaded.getFlnetVersion());
        // deployments from before migrations have none
        env.remove(CommonEnv.FLNET_VERSION.key());
        loaded.fromEnv(env);
        assertNull(loaded.getFlnetVersion());
    }

    private static List<String> sapbertProblems(FLNetPlatformDeployment platform) {
        return platform.listStartProblems(Files::isRegularFile).stream().filter(problem -> problem.startsWith("SapBERT")).toList();
    }

    private static void assertDescribesExactlyItsEnv(BaseFLNetDeployableInstance instance) {
        assertEquals(new java.util.TreeSet<>(instance.toEnv().keySet()),
                new java.util.TreeSet<>(instance.envComments().keySet()));
        assertTrue(instance.envComments().values().stream().noneMatch(String::isBlank));
    }

    private static FLNetClientDeployment client() {
        FLNetClientDeployment client = new FLNetClientDeployment();
        client.setName("site-a");
        client.setDirectory(Path.of("/tmp/flnet/clients/site-a"));
        client.setProjectName("fl-net-client-site-a");
        client.setFrontendImage("ghcr.io/fedlearnnet/frontends/local-fl-net:latest");
        client.setKeycloakAdminUsername("keycloak-admin");
        client.setKeycloakRealmPath("/auth/realms/FLNet-Platform");
        client.setPlatformAddress(WebAddress.parse("https://federated-learning.net"));
        client.setPlatformRelayPort(9152);
        client.setPlatformUsername("alice");
        client.setPlatformPassword("secret");
        client.setPort(8250);
        client.setQueryRetryTime(3);
        client.setQuerySampleThreshold(100);
        client.generateSecrets(64, 16);
        return client;
    }

    private static FLNetPlatformDeployment platform() {
        FLNetPlatformDeployment platform = new FLNetPlatformDeployment();
        platform.setName("default");
        platform.setDirectory(Path.of("/tmp/flnet/platforms/default"));
        platform.setProjectName("fl-net-platform");
        platform.setImageTag("latest");
        platform.setFrontendImage("ghcr.io/fedlearnnet/frontends/global-fl-net:latest");
        platform.setKeycloakAdminUsername("admin");
        platform.setDomain(WebAddress.parse("https://fl.example.org"));
        platform.setBindIp("0.0.0.0");
        platform.setNginxPort(8250);
        platform.setRelayPort(9150);
        platform.setFlowerPort(9300);
        platform.setMinClients(3);
        platform.setSslEnabled(true);
        platform.setSslCertificate(Path.of("/etc/ssl/fullchain.pem"));
        platform.setSslPrivateKey(Path.of("/etc/ssl/privkey.pem"));
        platform.generateSecrets(64, 16);
        return platform;
    }

    private static Map<String, String> asStrings(Map<String, Object> env) {
        Map<String, String> strings = new HashMap<>();
        env.forEach((key, value) -> strings.put(key, value == null ? "" : String.valueOf(value)));
        return strings;
    }
}
